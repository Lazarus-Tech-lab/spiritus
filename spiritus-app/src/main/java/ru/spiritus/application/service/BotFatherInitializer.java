package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.BotFather;
import ru.spiritus.domain.SystemRole;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * #694: при старте гарантирует @botfather (на Postgres его создаёт миграция, в тестах на H2 — этот класс).
 * Если username занят другим пользователем — не молчит: ошибка в лог, @botfather не создаётся.
 */
@Component
public class BotFatherInitializer {
    private static final Logger log = LoggerFactory.getLogger(BotFatherInitializer.class);
    static final Map<String, String> COMMANDS = new LinkedHashMap<>();
    static {
        COMMANDS.put("newbot", "Создать нового бота");
        COMMANDS.put("mybots", "Мои боты");
        COMMANDS.put("token", "Показать начало токена");
        COMMANDS.put("revoke", "Перевыпустить токен");
        COMMANDS.put("setdescription", "Описание бота");
        COMMANDS.put("setabouttext", "Короткое «О боте»");
        COMMANDS.put("setcommands", "Команды бота");
        COMMANDS.put("setuserpic", "Аватар бота");
        COMMANDS.put("setprivacy", "Режим приватности");
        COMMANDS.put("setjoingroups", "Разрешить добавление в группы");
        COMMANDS.put("deletebot", "Удалить бота");
        COMMANDS.put("cancel", "Отменить текущее действие");
        COMMANDS.put("help", "Справка");
    }

    private final UserRepository users;
    private final BotRepository bots;

    public BotFatherInitializer(UserRepository users, BotRepository bots) {
        this.users = users;
        this.bots = bots;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try {
            ensure();
        } catch (RuntimeException e) {
            log.warn("не удалось инициализировать @botfather: {}", e.toString());
        }
    }

    void ensure() {
        User user = users.findById(BotFather.ID).orElse(null);
        if (user == null) {
            if (users.findByUsernameIgnoreCase(BotFather.USERNAME).isPresent()) {
                log.error("username @{} занят обычным пользователем — системный бот @botfather НЕ создан", BotFather.USERNAME);
                return;
            }
            Instant now = Instant.now();
            users.save(new User(BotFather.ID, BotFather.USERNAME, BotFather.DISPLAY_NAME, BotFather.PASSWORD_HASH,
                    SystemRole.USER, null, null, null, now, now).withKind(UserKind.SYSTEM));
        }
        if (bots.findByUserId(BotFather.ID).isEmpty()) {
            Instant now = Instant.now();
            bots.save(new Bot(BotFather.ID, null, null, "Создание и настройка ботов", now, now));
        }
        if (bots.findCommands(List.of(BotFather.ID), UUID.randomUUID()).isEmpty()) {
            List<BotCommand> list = COMMANDS.entrySet().stream().map(e -> new BotCommand(UUID.randomUUID(), BotFather.ID,
                    BotCommand.Scope.DEFAULT, null, null, e.getKey(), e.getValue())).toList();
            bots.replaceCommands(BotFather.ID, list);
        }
    }
}
