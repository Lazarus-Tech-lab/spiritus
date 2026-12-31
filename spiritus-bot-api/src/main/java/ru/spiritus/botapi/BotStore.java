package ru.spiritus.botapi;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Доступ к общей БД (таблицы users, bots, chats, bot_updates), схему ведёт spiritus-app (Flyway). Только JdbcTemplate.
 */
@Repository
public class BotStore {
    /** Бот: users.* + bots.*. */
    public record BotInfo(UUID userId, long tgNum, String username, String displayName, boolean canJoinGroups,
                          boolean privacyMode, boolean inlineEnabled, String allowedUpdates) {}

    /** Пользователь для объекта User в Update. */
    public record UserInfo(long tgNum, String username, String displayName, boolean bot) {}

    /** Чат для объекта Chat в Update. */
    public record ChatInfo(long tgNum, String type) {}

    public record StoredUpdate(long updateId, String type, String payload) {}

    private final JdbcTemplate jdbc;

    public BotStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Бот по токену (SHA-256, как BotTokenService в app); отозванный — empty. */
    public Optional<BotInfo> authenticate(String token) {
        if (token == null || token.isBlank()) return Optional.empty();
        List<BotInfo> r = jdbc.query("""
                SELECT u.id, u.tg_num, u.username, u.display_name, b.can_join_groups, b.privacy_mode,
                       b.inline_enabled, b.allowed_updates
                FROM bots b JOIN users u ON u.id = b.user_id
                WHERE b.token_hash = ? AND b.revoked_at IS NULL""",
                (rs, i) -> new BotInfo(rs.getObject("id", UUID.class), rs.getLong("tg_num"), rs.getString("username"),
                        rs.getString("display_name"), rs.getBoolean("can_join_groups"), rs.getBoolean("privacy_mode"),
                        rs.getBoolean("inline_enabled"), rs.getString("allowed_updates")),
                hash(token.trim()));
        return r.stream().findFirst();
    }

    public Optional<UserInfo> user(UUID id) {
        if (id == null) return Optional.empty();
        return jdbc.query("SELECT tg_num, username, display_name, kind FROM users WHERE id = ?",
                (rs, i) -> new UserInfo(rs.getLong("tg_num"), rs.getString("username"), rs.getString("display_name"),
                        "BOT".equalsIgnoreCase(rs.getString("kind"))), id).stream().findFirst();
    }

    public Optional<ChatInfo> chat(UUID id) {
        if (id == null) return Optional.empty();
        return jdbc.query("SELECT tg_num, type FROM chats WHERE id = ?",
                (rs, i) -> new ChatInfo(rs.getLong("tg_num"), rs.getString("type")), id).stream().findFirst();
    }

    /** Атомарно выдаёт следующий update_id (UPDATE берёт блокировку строки бота) и пишет обновление. */
    @Transactional
    public long append(UUID botUserId, String type, java.util.function.LongFunction<String> payload, Instant now) {
        jdbc.update("UPDATE bots SET last_update_id = last_update_id + 1 WHERE user_id = ?", botUserId);
        Long id = jdbc.queryForObject("SELECT last_update_id FROM bots WHERE user_id = ?", Long.class, botUserId);
        if (id == null) throw new IllegalStateException("bot not found: " + botUserId);
        jdbc.update("INSERT INTO bot_updates (bot_user_id, update_id, type, payload, created_at) VALUES (?, ?, ?, ?, ?)",
                botUserId, id, type, payload.apply(id), Timestamp.from(now));
        return id;
    }

    @Transactional
    public void acknowledge(UUID botUserId, long offset) {
        jdbc.update("DELETE FROM bot_updates WHERE bot_user_id = ? AND update_id < ?", botUserId, offset);
    }

    /** Обновления с update_id >= from (по возрастанию); allowed — фильтр по типам, null/пусто — все. */
    public List<StoredUpdate> fetch(UUID botUserId, long from, int limit, List<String> allowed) {
        StringBuilder sql = new StringBuilder(
                "SELECT update_id, type, payload FROM bot_updates WHERE bot_user_id = ? AND update_id >= ?");
        List<Object> args = new ArrayList<>(List.of(botUserId, from));
        if (allowed != null && !allowed.isEmpty()) {
            sql.append(" AND type IN (").append(String.join(",", allowed.stream().map(a -> "?").toList())).append(")");
            args.addAll(allowed);
        }
        sql.append(" ORDER BY update_id LIMIT ?");
        args.add(limit);
        return jdbc.query(sql.toString(),
                (rs, i) -> new StoredUpdate(rs.getLong("update_id"), rs.getString("type"), rs.getString("payload")),
                args.toArray());
    }

    public void saveAllowedUpdates(UUID botUserId, String json) {
        jdbc.update("UPDATE bots SET allowed_updates = ? WHERE user_id = ?", json, botUserId);
    }

    public int deleteOlderThan(Instant cutoff) {
        return jdbc.update("DELETE FROM bot_updates WHERE created_at < ?", Timestamp.from(cutoff));
    }
}
