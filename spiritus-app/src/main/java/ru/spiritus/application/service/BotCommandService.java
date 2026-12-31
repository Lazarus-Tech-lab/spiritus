package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.User;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** #690: команды ботов, которые есть в чате (подсказки «/»). */
@Service
public class BotCommandService {
    public record CommandView(UUID botUserId, String botUsername, String command, String description) {}

    private final BotRepository bots;
    private final ChatRepository chats;
    private final UserRepository users;

    public BotCommandService(BotRepository bots, ChatRepository chats, UserRepository users) {
        this.bots = bots;
        this.chats = chats;
        this.users = users;
    }

    /** acceptLanguage — значение заголовка Accept-Language (может быть null): команды этого языка, иначе без языка. */
    @Transactional(readOnly = true)
    public List<CommandView> listForChat(UUID userId, UUID chatId, String acceptLanguage) {
        chats.findParticipant(chatId, userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        List<UUID> memberIds = chats.findParticipants(chatId).stream().map(ChatParticipant::getUserId).toList();
        Map<UUID, User> botUsers = new LinkedHashMap<>();
        for (User u : users.findAllById(memberIds)) if (u.isBot() || u.isSystem()) botUsers.put(u.getId(), u);
        if (botUsers.isEmpty()) return List.of();
        String lang = primaryLanguage(acceptLanguage);
        // на (бот, команда) — лучший вариант: с совпавшим языком лучше безъязыкового; CHAT-scope перекрывает DEFAULT
        Map<String, BotCommand> best = new LinkedHashMap<>();
        for (BotCommand c : bots.findCommands(botUsers.keySet(), chatId)) {
            if (c.getLanguage() != null && !c.getLanguage().equals(lang)) continue;
            String key = c.getBotUserId() + "/" + c.getCommand();
            BotCommand cur = best.get(key);
            if (cur == null || rank(c) > rank(cur)) best.put(key, c);
        }
        List<CommandView> out = new ArrayList<>();
        for (BotCommand c : best.values()) {
            out.add(new CommandView(c.getBotUserId(), botUsers.get(c.getBotUserId()).getUsername(), c.getCommand(), c.getDescription()));
        }
        out.sort(Comparator.comparing(CommandView::botUsername).thenComparing(CommandView::command));
        return out;
    }

    private static int rank(BotCommand c) {
        return (c.getLanguage() != null ? 2 : 0) + (c.getScope() == BotCommand.Scope.CHAT ? 1 : 0);
    }

    static String primaryLanguage(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) return null;
        String first = acceptLanguage.split(",")[0].split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (first.isEmpty() || first.equals("*")) return null;
        int dash = first.indexOf('-');
        return dash > 0 ? first.substring(0, dash) : first;
    }
}
