package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import ru.spiritus.application.event.UserWroteToSystem;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.BotFatherDialogRepository;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.BotFather;
import ru.spiritus.domain.BotFatherDialog;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * #694: @botfather — машина состояний диалога (команды и ответы), создание/настройка ботов и обработка кнопок
 * {@code bf:<action>:<botNum>}. Отправка — {@link MessageService#sendSystemMessage(UUID, UUID, String, String)}
 * от имени {@link BotFather#ID}; входящие сообщения приходят событием {@link UserWroteToSystem}.
 */
@Service
public class BotFatherService {
    private static final Logger log = LoggerFactory.getLogger(BotFatherService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    static final Pattern USERNAME = Pattern.compile("^[a-z][a-z0-9_]{2,28}bot$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMMAND_LINE = Pattern.compile("^/?([a-z0-9_]{1,32})\\s*[-—–]\\s*(.{1,256})$");
    private static final int MAX_COMMANDS = 100;
    static final String CB = "bf:";

    static final String HELP = "Я BotFather — помогу создать и настроить ботов.\n\n"
            + "/newbot — создать бота\n/mybots — мои боты\n/token — начало токена бота\n/revoke — перевыпустить токен\n"
            + "/setdescription — описание\n/setabouttext — короткое «О боте»\n/setcommands — команды бота\n"
            + "/setuserpic — аватар бота\n/setinline — inline-режим (@бот запрос)\n/setprivacy — режим приватности\n/setjoingroups — добавление в группы\n"
            + "/deletebot — удалить бота\n/cancel — отменить текущее действие";

    private final BotFatherDialogRepository dialogs;
    private final BotRepository bots;
    private final UserRepository users;
    private final BotTokenService tokens;
    private final MessageService messages;
    private final AdminSettingsService settings;
    private final ServerCertService cert;
    private final AttachmentRepository attachments;
    private final FileStorage storage;
    private final UserService userService;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    public BotFatherService(BotFatherDialogRepository dialogs, BotRepository bots, UserRepository users,
                            BotTokenService tokens, MessageService messages, AdminSettingsService settings,
                            ServerCertService cert, AttachmentRepository attachments, FileStorage storage,
                            UserService userService,
                            org.springframework.transaction.PlatformTransactionManager txManager) {
        this.tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.dialogs = dialogs;
        this.bots = bots;
        this.users = users;
        this.tokens = tokens;
        this.messages = messages;
        this.settings = settings;
        this.cert = cert;
        this.attachments = attachments;
        this.storage = storage;
        this.userService = userService;
    }

    // ---------------------------------------------------------------- входящие сообщения

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserWrote(UserWroteToSystem e) {
        if (!BotFather.ID.equals(e.systemUserId())) return;
        // Основная работа и ответ об ошибке — в разных транзакциях: после сбоя первая помечена rollback-only.
        try {
            tx.executeWithoutResult(st -> handleMessage(e.userId(), e.chatId(), e.messageId()));
        } catch (RuntimeException ex) {
            String text = ex instanceof ApiException
                    ? "Не получилось: " + ex.getMessage()
                    : "Что-то пошло не так, попробуйте ещё раз позже.";
            if (!(ex instanceof ApiException)) {
                log.warn("botfather: ошибка обработки сообщения user={}: {}", e.userId(), ex.toString());
            }
            try {
                tx.executeWithoutResult(st -> reply(e.chatId(), text, null));
            } catch (RuntimeException ex2) {
                log.warn("botfather: не удалось отправить ответ об ошибке user={}: {}", e.userId(), ex2.toString());
            }
        }
    }

    void handleMessage(UUID userId, UUID chatId, UUID messageId) {
        Message msg = messages.getMessage(userId, chatId, messageId);
        String text = msg.getBody() == null ? "" : msg.getBody().trim();
        if (text.startsWith("/")) {
            String[] parts = text.split("\\s+", 2);
            String cmd = parts[0].substring(1).toLowerCase(Locale.ROOT);
            int at = cmd.indexOf('@');
            if (at >= 0) cmd = cmd.substring(0, at);
            command(userId, chatId, cmd);
            return;
        }
        BotFatherDialog d = dialogs.find(userId).orElse(null);
        if (d == null) {
            reply(chatId, "Не понял. Список команд — /help", null);
            return;
        }
        switch (d.getState()) {
            case BotFatherDialog.NEWBOT_NAME -> newBotName(userId, chatId, text);
            case BotFatherDialog.NEWBOT_USERNAME -> newBotUsername(userId, chatId, d, text);
            case BotFatherDialog.SET_DESCRIPTION -> {
                Bot bot = ownedBot(userId, d.getBotUserId());
                if (text.length() > Bot.MAX_DESCRIPTION) {
                    reply(chatId, "Слишком длинно: максимум " + Bot.MAX_DESCRIPTION + " символов. Попробуйте ещё раз или /cancel.", null);
                    return;
                }
                bot.updateProfile(text, null);
                bots.save(bot);
                dialogs.clear(userId);
                reply(chatId, "Описание обновлено.", null);
            }
            case BotFatherDialog.SET_ABOUT -> {
                Bot bot = ownedBot(userId, d.getBotUserId());
                if (text.length() > Bot.MAX_ABOUT) {
                    reply(chatId, "Слишком длинно: максимум " + Bot.MAX_ABOUT + " символов. Попробуйте ещё раз или /cancel.", null);
                    return;
                }
                bot.updateProfile(null, text);
                bots.save(bot);
                dialogs.clear(userId);
                reply(chatId, "Текст «О боте» обновлён.", null);
            }
            case BotFatherDialog.SET_COMMANDS -> setCommands(userId, chatId, d, text);
            case BotFatherDialog.SET_USERPIC -> setUserpic(userId, chatId, d, messageId);
            case BotFatherDialog.SET_INLINE -> {
                Bot bot = ownedBot(userId, d.getBotUserId());
                boolean off = "-".equals(text);
                if (!off && (text.isEmpty() || text.length() > Bot.MAX_INLINE_PLACEHOLDER)) {
                    reply(chatId, "Подсказка — от 1 до " + Bot.MAX_INLINE_PLACEHOLDER + " символов. Попробуйте ещё раз или /cancel.", null);
                    return;
                }
                bot.configureInline(!off, off ? null : text);
                bots.save(bot);
                dialogs.clear(userId);
                reply(chatId, off ? "Inline-режим выключен." : "Inline-режим включён: «@бот запрос» в любом чате.", null);
            }
            default -> {
                dialogs.clear(userId);
                reply(chatId, "Не понял. Список команд — /help", null);
            }
        }
    }

    private void command(UUID userId, UUID chatId, String cmd) {
        if (!cmd.equals("cancel")) dialogs.clear(userId);
        switch (cmd) {
            case "start", "help" -> reply(chatId, HELP, null);
            case "cancel" -> {
                dialogs.clear(userId);
                reply(chatId, "Отменено.", null);
            }
            case "newbot" -> {
                checkCanCreate(userId);
                saveDialog(userId, BotFatherDialog.NEWBOT_NAME, null, null);
                reply(chatId, "Как назвать бота? Это имя увидят в чатах. /cancel — отмена.", null);
            }
            case "mybots" -> {
                List<Row> rows = ownedRows(userId);
                if (rows.isEmpty()) reply(chatId, "У вас пока нет ботов. Создайте первого: /newbot", null);
                else reply(chatId, "Ваши боты:", botList(rows, "card"));
            }
            case "token" -> pickBot(userId, chatId, "token");
            case "revoke" -> pickBot(userId, chatId, "revoke");
            case "setdescription" -> pickBot(userId, chatId, "desc");
            case "setabouttext" -> pickBot(userId, chatId, "about");
            case "setcommands" -> pickBot(userId, chatId, "cmds");
            case "setuserpic" -> pickBot(userId, chatId, "pic");
            case "setinline" -> pickBot(userId, chatId, "inline");
            case "setprivacy" -> pickBot(userId, chatId, "priv");
            case "setjoingroups" -> pickBot(userId, chatId, "groups");
            case "deletebot" -> pickBot(userId, chatId, "del");
            default -> reply(chatId, "Неизвестная команда. Список — /help", null);
        }
    }

    private void pickBot(UUID userId, UUID chatId, String action) {
        List<Row> rows = ownedRows(userId);
        if (rows.isEmpty()) reply(chatId, "У вас пока нет ботов. Создайте первого: /newbot", null);
        else reply(chatId, "Выберите бота:", botList(rows, action));
    }

    private void checkCanCreate(UUID userId) {
        if (!settings.getSettings().isBotsCreationEnabled()) {
            throw ApiException.forbidden("создание ботов отключено администратором");
        }
        if (bots.countByOwner(userId) >= BotFather.MAX_BOTS_PER_OWNER) {
            throw ApiException.validation("достигнут лимит: " + BotFather.MAX_BOTS_PER_OWNER + " ботов на пользователя");
        }
    }

    private void newBotName(UUID userId, UUID chatId, String name) {
        if (name.isEmpty() || name.length() > 64) {
            reply(chatId, "Имя должно быть от 1 до 64 символов. Попробуйте ещё раз или /cancel.", null);
            return;
        }
        saveDialog(userId, BotFatherDialog.NEWBOT_USERNAME, null, name);
        reply(chatId, "Теперь выберите username бота. Он должен оканчиваться на «bot», например TetrisBot или tetris_bot "
                + "(латиница, цифры, подчёркивание).", null);
    }

    private void newBotUsername(UUID userId, UUID chatId, BotFatherDialog d, String input) {
        String username = input.startsWith("@") ? input.substring(1) : input;
        if (!User.endsWithBotSuffix(username)) {
            reply(chatId, "Username должен оканчиваться на «bot». Попробуйте ещё раз или /cancel.", null);
            return;
        }
        if (!USERNAME.matcher(username).matches()) {
            reply(chatId, "Неверный username: латиница, цифры и «_», начинается с буквы, 6–32 символа, оканчивается на «bot». "
                    + "Попробуйте ещё раз или /cancel.", null);
            return;
        }
        if (username.toLowerCase(Locale.ROOT).startsWith("deleted")) {
            reply(chatId, "Username не может начинаться с «deleted». Попробуйте другой или /cancel.", null);
            return;
        }
        if (BotFather.isReservedUsername(username) || users.findByUsernameIgnoreCase(username).isPresent()) {
            reply(chatId, "Этот username уже занят. Попробуйте другой или /cancel.", null);
            return;
        }
        checkCanCreate(userId);
        String name = d.getData() == null || d.getData().isBlank() ? username : d.getData();
        User botUser = users.save(User.createOfKind(UserKind.BOT, username, name, BotFather.PASSWORD_HASH));
        Bot bot = bots.save(Bot.create(botUser, userId, null, null));
        String token = tokens.issue(bot, botUser.getTgNum());
        dialogs.clear(userId);
        reply(chatId, tokenText("Готово! Бот @" + username + " создан.", token), copyMarkup(token));
    }

    private String tokenText(String head, String token) {
        return head + "\n\nТокен для доступа к API:\n`" + token + "`\n\nХраните токен в секрете: он даёт полный доступ к боту. "
                + "Если токен утёк — перевыпустите его: /revoke." + cert.messageBlock();
    }

    private static String copyMarkup(String token) {
        ObjectNode root = JSON.createObjectNode();
        ObjectNode b = root.putArray("inline_keyboard").addArray().addObject();
        b.put("text", "Скопировать");
        b.putObject("copy_text").put("text", token);
        return root.toString();
    }

    private void setCommands(UUID userId, UUID chatId, BotFatherDialog d, String text) {
        Bot bot = ownedBot(userId, d.getBotUserId());
        List<BotCommand> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : "-".equals(text) ? new String[0] : text.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            var m = COMMAND_LINE.matcher(line);
            if (!m.matches()) {
                reply(chatId, "Не разобрал строку: «" + line + "». Формат: команда - описание. Попробуйте ещё раз или /cancel.", null);
                return;
            }
            String command = m.group(1);
            if (!seen.add(command)) {
                reply(chatId, "Команда /" + command + " повторяется. Попробуйте ещё раз или /cancel.", null);
                return;
            }
            list.add(new BotCommand(UUID.randomUUID(), bot.getUserId(), BotCommand.Scope.DEFAULT, null, null,
                    command, m.group(2).trim()));
        }
        if (list.size() > MAX_COMMANDS) {
            reply(chatId, "Слишком много команд: максимум " + MAX_COMMANDS + ".", null);
            return;
        }
        bots.replaceCommands(bot.getUserId(), list);
        dialogs.clear(userId);
        reply(chatId, list.isEmpty() ? "Команды бота очищены." : "Команды бота обновлены: " + list.size() + ".", null);
    }

    private void setUserpic(UUID userId, UUID chatId, BotFatherDialog d, UUID messageId) {
        Bot bot = ownedBot(userId, d.getBotUserId());
        Attachment photo = attachments.findByMessageId(messageId).stream()
                .filter(a -> a.getContentType() != null && a.getContentType().toLowerCase(Locale.ROOT).startsWith("image/"))
                .findFirst().orElse(null);
        if (photo == null) {
            reply(chatId, "Пришлите фото одним сообщением (JPEG, PNG, GIF или WebP) или /cancel.", null);
            return;
        }
        String key;
        try (InputStream in = storage.get(photo.getStorageKey())) {
            key = userService.storeFile(photo.getContentType(), photo.getSizeBytes(), in);
        } catch (java.io.IOException ex) {
            throw ApiException.validation("не удалось прочитать фото");
        }
        User botUser = users.findById(bot.getUserId()).orElseThrow(() -> ApiException.notFound("bot"));
        botUser.setAvatarStorageKey(key);
        users.save(botUser);
        userService.publishUserUpdated(botUser.getId());
        dialogs.clear(userId);
        reply(chatId, "Аватар бота обновлён.", null);
    }

    // ---------------------------------------------------------------- кнопки

    /** Нажатие кнопки {@code bf:<action>:<botNum>} в сообщении @botfather. */
    @Transactional
    public BotCallbackService.Answer onCallback(UUID userId, Message message, String data) {
        String[] p = data.split(":");
        if (p.length != 3 || !"bf".equals(p[0])) return BotCallbackService.Answer.EMPTY;
        String action = p[1];
        long num;
        try {
            num = Long.parseLong(p[2]);
        } catch (NumberFormatException e) {
            return BotCallbackService.Answer.EMPTY;
        }
        UUID chatId = message.getChatId();
        if ("list".equals(action)) {
            List<Row> rows = ownedRows(userId);
            edit(message, rows.isEmpty() ? "У вас пока нет ботов. Создайте первого: /newbot" : "Ваши боты:",
                    rows.isEmpty() ? null : botList(rows, "card"));
            return BotCallbackService.Answer.EMPTY;
        }
        Row row = ownedRow(userId, num);
        Bot bot = row.bot();
        String username = row.user().getUsername();
        switch (action) {
            case "card" -> edit(message, cardText(row), cardMarkup(row));
            case "token" -> {
                reply(chatId, bot.getTokenPrefix() == null
                        ? "У @" + username + " сейчас нет действующего токена. Выпустите новый: /revoke"
                        : "Токен @" + username + " начинается с `" + bot.getTokenPrefix() + "`.\nПолный токен не хранится на сервере "
                        + "и повторно не показывается. Если он потерян — перевыпустите: /revoke", null);
            }
            case "revoke" -> {
                String token = tokens.issue(bot, num);
                reply(chatId, tokenText("Новый токен для @" + username + ". Старый больше не работает.", token), copyMarkup(token));
                return new BotCallbackService.Answer("Токен перевыпущен", false, null);
            }
            case "desc" -> {
                saveDialog(userId, BotFatherDialog.SET_DESCRIPTION, bot.getUserId(), null);
                reply(chatId, "Пришлите новое описание для @" + username + " (до " + Bot.MAX_DESCRIPTION + " символов). /cancel — отмена.", null);
            }
            case "about" -> {
                saveDialog(userId, BotFatherDialog.SET_ABOUT, bot.getUserId(), null);
                reply(chatId, "Пришлите короткий текст «О боте» для @" + username + " (до " + Bot.MAX_ABOUT + " символов). /cancel — отмена.", null);
            }
            case "cmds" -> {
                saveDialog(userId, BotFatherDialog.SET_COMMANDS, bot.getUserId(), null);
                reply(chatId, "Пришлите список команд для @" + username + ", по одной в строке:\ncommand1 - описание\ncommand2 - описание\n"
                        + "Чтобы очистить список, отправьте «-». /cancel — отмена.", null);
            }
            case "pic" -> {
                saveDialog(userId, BotFatherDialog.SET_USERPIC, bot.getUserId(), null);
                reply(chatId, "Пришлите фото для аватара @" + username + ". /cancel — отмена.", null);
            }
            case "inline" -> {
                saveDialog(userId, BotFatherDialog.SET_INLINE, bot.getUserId(), null);
                reply(chatId, "Inline-режим @" + username + " сейчас " + (bot.isInlineEnabled() ? "включён" : "выключен")
                        + ". Пришлите подсказку для поля ввода (до " + Bot.MAX_INLINE_PLACEHOLDER
                        + " символов, например «Поиск…») — режим включится. «-» — выключить. /cancel — отмена.", null);
            }
            case "priv" -> {
                bot.setPrivacyMode(!bot.isPrivacyMode());
                bots.save(bot);
                edit(message, cardText(new Row(bot, row.user())), cardMarkup(new Row(bot, row.user())));
                return new BotCallbackService.Answer("Приватность: " + (bot.isPrivacyMode() ? "включена" : "выключена"), false, null);
            }
            case "groups" -> {
                bot.setCanJoinGroups(!bot.isCanJoinGroups());
                bots.save(bot);
                edit(message, cardText(new Row(bot, row.user())), cardMarkup(new Row(bot, row.user())));
                return new BotCallbackService.Answer("Группы: " + (bot.isCanJoinGroups() ? "разрешены" : "запрещены"), false, null);
            }
            case "del" -> edit(message, "Удалить бота @" + username + "? Это действие необратимо.",
                    keyboard(List.of(List.of(button("Да, удалить", CB + "delyes:" + num), button("Отмена", CB + "card:" + num)))));
            case "delyes" -> {
                deleteBot(bot, row.user());
                edit(message, "Бот @" + username + " удалён.", null);
                return new BotCallbackService.Answer("Бот удалён", false, null);
            }
            default -> { }
        }
        return BotCallbackService.Answer.EMPTY;
    }

    private void deleteBot(Bot bot, User user) {
        bots.delete(bot);
        user.anonymizeDeletedBot();
        users.save(user);
        userService.publishUserUpdated(user.getId());
    }

    // ---------------------------------------------------------------- вспомогательное

    record Row(Bot bot, User user) {}

    private List<Row> ownedRows(UUID ownerId) {
        List<Bot> list = bots.findByOwner(ownerId);
        if (list.isEmpty()) return List.of();
        Map<UUID, User> byId = new java.util.HashMap<>();
        for (User u : users.findAllById(list.stream().map(Bot::getUserId).toList())) byId.put(u.getId(), u);
        List<Row> out = new ArrayList<>();
        for (Bot b : list) if (byId.containsKey(b.getUserId())) out.add(new Row(b, byId.get(b.getUserId())));
        return out;
    }

    private Row ownedRow(UUID ownerId, long num) {
        return ownedRows(ownerId).stream().filter(r -> r.user().getTgNum() != null && r.user().getTgNum() == num)
                .findFirst().orElseThrow(() -> ApiException.notFound("bot"));
    }

    private Bot ownedBot(UUID ownerId, UUID botUserId) {
        Bot bot = botUserId == null ? null : bots.findByUserId(botUserId).orElse(null);
        if (bot == null || !ownerId.equals(bot.getOwnerId())) throw ApiException.notFound("bot");
        return bot;
    }

    private void saveDialog(UUID userId, String state, UUID botUserId, String data) {
        dialogs.save(new BotFatherDialog(userId, state, botUserId, data, Instant.now()));
    }

    private String cardText(Row r) {
        Bot b = r.bot();
        StringBuilder sb = new StringBuilder("@").append(r.user().getUsername()).append("\nИмя: ").append(r.user().getDisplayName());
        sb.append("\nОписание: ").append(b.getDescription() == null ? "—" : b.getDescription());
        sb.append("\nО боте: ").append(b.getAbout() == null ? "—" : b.getAbout());
        sb.append("\nПриватность: ").append(b.isPrivacyMode() ? "включена" : "выключена");
        sb.append("\nInline-режим: ").append(b.isInlineEnabled() ? "включён" : "выключен");
        sb.append("\nДобавление в группы: ").append(b.isCanJoinGroups() ? "разрешено" : "запрещено");
        sb.append("\nТокен: ").append(b.getTokenPrefix() == null ? "нет действующего" : b.getTokenPrefix() + "…");
        return sb.toString();
    }

    private String cardMarkup(Row r) {
        long n = r.user().getTgNum();
        return keyboard(List.of(
                List.of(button("Токен", CB + "token:" + n), button("Перевыпустить", CB + "revoke:" + n)),
                List.of(button("Описание", CB + "desc:" + n), button("О боте", CB + "about:" + n)),
                List.of(button("Команды", CB + "cmds:" + n), button("Аватар", CB + "pic:" + n)),
                List.of(button("Приватность", CB + "priv:" + n), button("Группы", CB + "groups:" + n)),
                java.util.Collections.singletonList(button("Inline", CB + "inline:" + n)),
                List.of(button("Удалить", CB + "del:" + n), button("« Назад", CB + "list:0"))));
    }

    private String botList(List<Row> rows, String action) {
        List<List<String[]>> kb = new ArrayList<>();
        for (Row r : rows) kb.add(java.util.Collections.singletonList(button("@" + r.user().getUsername(), CB + action + ":" + r.user().getTgNum())));
        return keyboard(kb);
    }

    private static String[] button(String text, String data) { return new String[]{text, data}; }

    private static String keyboard(List<List<String[]>> rows) {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode kb = root.putArray("inline_keyboard");
        for (List<String[]> row : rows) {
            ArrayNode r = kb.addArray();
            for (String[] b : row) r.addObject().put("text", b[0]).put("callback_data", b[1]);
        }
        return root.toString();
    }

    private void reply(UUID chatId, String text, String markup) {
        messages.sendSystemMessage(BotFather.ID, chatId, text, markup);
    }

    private void edit(Message message, String text, String markup) {
        messages.editSystemMessage(BotFather.ID, message.getChatId(), message.getId(), text, markup);
    }
}
