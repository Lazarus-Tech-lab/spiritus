package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** #694: список ботов и отзыв токена администратором. Роль проверяет SecurityConfig (/api/admin/**). */
@Service
public class AdminBotService {
    public record BotView(Bot bot, User user, User owner) {}
    public record Page(List<BotView> items, long total) {}

    private final BotRepository bots;
    private final UserRepository users;

    public AdminBotService(BotRepository bots, UserRepository users) {
        this.bots = bots;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public Page list(int page, int size) {
        List<Bot> list = bots.findAll(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        return new Page(views(list), bots.countAll());
    }

    @Transactional
    public BotView revoke(UUID botUserId) {
        Bot bot = bots.findByUserId(botUserId).filter(b -> b.getOwnerId() != null)
                .orElseThrow(() -> ApiException.notFound("bot"));
        bot.revoke();
        return views(List.of(bots.save(bot))).get(0);
    }

    private List<BotView> views(List<Bot> list) {
        Map<UUID, User> byId = new HashMap<>();
        List<UUID> ids = list.stream().flatMap(b -> java.util.stream.Stream.of(b.getUserId(), b.getOwnerId()))
                .filter(java.util.Objects::nonNull).distinct().toList();
        for (User u : users.findAllById(ids)) byId.put(u.getId(), u);
        return list.stream().map(b -> new BotView(b, byId.get(b.getUserId()), byId.get(b.getOwnerId()))).toList();
    }
}
