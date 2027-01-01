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
                          boolean privacyMode, boolean inlineEnabled, String allowedUpdates, String webhookUrl) {}

    /** Пользователь для объекта User в Update. */
    public record UserInfo(long tgNum, String username, String displayName, boolean bot) {}

    /** Чат для объекта Chat в Update. */
    public record ChatInfo(long tgNum, String type, String title, boolean forum) {
        public ChatInfo(long tgNum, String type, String title) { this(tgNum, type, title, false); }
        public ChatInfo(long tgNum, String type) { this(tgNum, type, null, false); }
    }

    public record StoredUpdate(long updateId, String type, String payload) {}

    /** Настройки webhook бота (секрет и сертификат наружу не отдаются, в лог не пишутся). */
    public record Webhook(UUID botUserId, String url, String secret, String certificate, int maxConnections,
                          String allowedUpdates, Instant lastErrorAt, String lastErrorMessage) {}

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
                       b.inline_enabled, b.allowed_updates, b.webhook_url
                FROM bots b JOIN users u ON u.id = b.user_id
                WHERE b.token_hash = ? AND b.revoked_at IS NULL""",
                (rs, i) -> new BotInfo(rs.getObject("id", UUID.class), rs.getLong("tg_num"), rs.getString("username"),
                        rs.getString("display_name"), rs.getBoolean("can_join_groups"), rs.getBoolean("privacy_mode"),
                        rs.getBoolean("inline_enabled"), rs.getString("allowed_updates"), rs.getString("webhook_url")),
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
        return jdbc.query("SELECT tg_num, type, title, is_forum FROM chats WHERE id = ?",
                (rs, i) -> new ChatInfo(rs.getLong("tg_num"), rs.getString("type"), rs.getString("title"),
                        rs.getBoolean("is_forum")), id).stream().findFirst();
    }

    /** #698: пользователь по user_id Bot API (= users.tg_num). */
    public Optional<UUID> userIdByTgNum(long tgNum) {
        return jdbc.query("SELECT id FROM users WHERE tg_num = ?", (rs, i) -> rs.getObject(1, UUID.class), tgNum)
                .stream().findFirst();
    }

    public Optional<UserInfo> userByTgNum(long tgNum) {
        return userIdByTgNum(tgNum).flatMap(this::user);
    }

    /** Чат для Bot API по chat_id (= chats.tg_num): внутренний UUID и тип. */
    public record ChatRef(UUID id, long tgNum, String type) {}

    public Optional<ChatRef> chatByTgId(long tgNum) {
        return jdbc.query("SELECT id, tg_num, type FROM chats WHERE tg_num = ?",
                (rs, i) -> new ChatRef(rs.getObject("id", UUID.class), rs.getLong("tg_num"), rs.getString("type")),
                tgNum).stream().findFirst();
    }

    /** UUID сообщения по message_id Bot API (= messages.chat_seq) в чате. */
    public Optional<UUID> messageIdBySeq(UUID chatId, long seq) {
        return jdbc.query("SELECT id FROM messages WHERE chat_id = ? AND chat_seq = ?",
                (rs, i) -> rs.getObject(1, UUID.class), chatId, seq).stream().findFirst();
    }

    /** #750: тема форума по message_thread_id (= chat_topics.thread_num, General = 1); удалённая тема — empty. */
    public Optional<UUID> topicIdByNum(UUID chatId, long threadNum) {
        return jdbc.query("SELECT id FROM chat_topics WHERE chat_id = ? AND thread_num = ? AND deleted_at IS NULL",
                (rs, i) -> rs.getObject(1, UUID.class), chatId, threadNum).stream().findFirst();
    }

    /** #750: message_thread_id сообщения; null — сообщение вне темы (General или чат без форума). */
    public Long threadNumOfMessage(UUID messageId) {
        if (messageId == null) return null;
        return jdbc.query("SELECT t.thread_num FROM messages m JOIN chat_topics t ON t.id = m.topic_id "
                + "WHERE m.id = ? AND t.is_general = FALSE",
                (rs, i) -> rs.getLong(1), messageId).stream().findFirst().orElse(null);
    }

    /** Чат для getChat: тип, название, (для личного чата) собеседник бота и признак форума (#750). */
    public record ChatView(UUID id, long tgNum, String type, String title, UserInfo peer, boolean forum) {
        public ChatView(UUID id, long tgNum, String type, String title, UserInfo peer) {
            this(id, tgNum, type, title, peer, false);
        }
    }

    /** Чат по chat_id Bot API, только если бот — участник; иначе empty. */
    public Optional<ChatView> chatForBot(long tgNum, UUID botUserId) {
        Optional<ChatRef> ref = chatByTgId(tgNum);
        if (ref.isEmpty() || "SECRET".equalsIgnoreCase(ref.get().type())) return Optional.empty();
        Integer member = jdbc.queryForObject("SELECT COUNT(*) FROM chat_participants WHERE chat_id = ? AND user_id = ?",
                Integer.class, ref.get().id(), botUserId);
        if (member == null || member == 0) return Optional.empty();
        String title = jdbc.queryForObject("SELECT title FROM chats WHERE id = ?", String.class, ref.get().id());
        Boolean forum = jdbc.queryForObject("SELECT is_forum FROM chats WHERE id = ?", Boolean.class, ref.get().id());
        UserInfo peer = null;
        String type = UpdateMapper.chatType(ref.get().type());
        if ("private".equals(type)) {
            peer = jdbc.query("""
                    SELECT u.tg_num, u.username, u.display_name, u.kind FROM chat_participants p
                    JOIN users u ON u.id = p.user_id WHERE p.chat_id = ? AND p.user_id <> ?""",
                    (rs, i) -> new UserInfo(rs.getLong("tg_num"), rs.getString("username"), rs.getString("display_name"),
                            "BOT".equalsIgnoreCase(rs.getString("kind"))), ref.get().id(), botUserId)
                    .stream().findFirst().orElse(null);
        }
        return Optional.of(new ChatView(ref.get().id(), ref.get().tgNum(), ref.get().type(), title, peer, Boolean.TRUE.equals(forum)));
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

    /** Обновления с update_id >= from (по возрастанию); allowed — фильтр по типам, null/пусто — все, кроме {@link UpdateMapper#EXCLUDED_BY_DEFAULT}. */
    public List<StoredUpdate> fetch(UUID botUserId, long from, int limit, List<String> allowed) {
        return fetch(botUserId, from, limit, allowed, true);
    }

    private List<StoredUpdate> fetch(UUID botUserId, long from, int limit, List<String> allowed, boolean defaultFilter) {
        StringBuilder sql = new StringBuilder(
                "SELECT update_id, type, payload FROM bot_updates WHERE bot_user_id = ? AND update_id >= ?");
        List<Object> args = new ArrayList<>(List.of(botUserId, from));
        if (allowed != null && !allowed.isEmpty()) {
            sql.append(" AND type IN (").append(String.join(",", allowed.stream().map(a -> "?").toList())).append(")");
            args.addAll(allowed);
        } else if (defaultFilter) {
            // как в Telegram: без явного allowed_updates message_reaction и chat_member не приходят (#749)
            sql.append(" AND type NOT IN ('" + String.join("','", UpdateMapper.EXCLUDED_BY_DEFAULT) + "')");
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

    // ---- webhook (#713) ----

    private static final String WEBHOOK_COLS = "user_id, webhook_url, webhook_secret, webhook_certificate, "
            + "webhook_max_connections, webhook_allowed_updates, webhook_last_error_at, webhook_last_error_message";

    private static Webhook webhookRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        Timestamp err = rs.getTimestamp("webhook_last_error_at");
        return new Webhook(rs.getObject("user_id", UUID.class), rs.getString("webhook_url"),
                rs.getString("webhook_secret"), rs.getString("webhook_certificate"),
                rs.getInt("webhook_max_connections"), rs.getString("webhook_allowed_updates"),
                err == null ? null : err.toInstant(), rs.getString("webhook_last_error_message"));
    }

    /** Webhook бота (url может быть null — не задан). Отозванный бот — empty. */
    public Optional<Webhook> webhook(UUID botUserId) {
        return jdbc.query("SELECT " + WEBHOOK_COLS + " FROM bots WHERE user_id = ? AND revoked_at IS NULL",
                BotStore::webhookRow, botUserId).stream().findFirst();
    }

    /** Боты с активным webhook и непустой очередью (для периодического обхода). */
    public List<UUID> botsWithPendingWebhook() {
        return jdbc.query("""
                SELECT b.user_id FROM bots b
                WHERE b.webhook_url IS NOT NULL AND b.webhook_url <> '' AND b.revoked_at IS NULL
                  AND EXISTS (SELECT 1 FROM bot_updates u WHERE u.bot_user_id = b.user_id)""",
                (rs, i) -> rs.getObject(1, UUID.class));
    }

    public void saveWebhook(UUID botUserId, String url, String secret, String certificate, int maxConnections,
                            String allowedUpdates) {
        jdbc.update("""
                UPDATE bots SET webhook_url = ?, webhook_secret = ?, webhook_certificate = ?,
                    webhook_max_connections = ?, webhook_allowed_updates = ?,
                    webhook_last_error_at = NULL, webhook_last_error_message = NULL, webhook_locked_until = NULL
                WHERE user_id = ?""", url, secret, certificate, maxConnections, allowedUpdates, botUserId);
    }

    public void clearWebhook(UUID botUserId) {
        jdbc.update("""
                UPDATE bots SET webhook_url = NULL, webhook_secret = NULL, webhook_certificate = NULL,
                    webhook_max_connections = 40, webhook_allowed_updates = NULL,
                    webhook_last_error_at = NULL, webhook_last_error_message = NULL, webhook_locked_until = NULL
                WHERE user_id = ?""", botUserId);
    }

    public int pendingCount(UUID botUserId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM bot_updates WHERE bot_user_id = ?", Integer.class, botUserId);
        return n == null ? 0 : n;
    }

    public void deleteAllUpdates(UUID botUserId) {
        jdbc.update("DELETE FROM bot_updates WHERE bot_user_id = ?", botUserId);
    }

    public void deleteUpdate(UUID botUserId, long updateId) {
        jdbc.update("DELETE FROM bot_updates WHERE bot_user_id = ? AND update_id = ?", botUserId, updateId);
    }

    /** Первое обновление очереди (по update_id) или empty. */
    public Optional<StoredUpdate> firstUpdate(UUID botUserId) {
        return fetch(botUserId, 0, 1, null, false).stream().findFirst();
    }

    /** Захват бота на lease (защита от двух инстансов): true — захвачен. */
    public boolean claimWebhook(UUID botUserId, Instant now, Instant until) {
        return jdbc.update("""
                UPDATE bots SET webhook_locked_until = ?
                WHERE user_id = ? AND (webhook_locked_until IS NULL OR webhook_locked_until < ?)""",
                Timestamp.from(until), botUserId, Timestamp.from(now)) == 1;
    }

    /** Продлевает lease захваченного бота. */
    public void extendWebhook(UUID botUserId, Instant until) {
        jdbc.update("UPDATE bots SET webhook_locked_until = ? WHERE user_id = ?", Timestamp.from(until), botUserId);
    }

    public void releaseWebhook(UUID botUserId) {
        jdbc.update("UPDATE bots SET webhook_locked_until = NULL WHERE user_id = ?", botUserId);
    }

    public void recordWebhookError(UUID botUserId, Instant at, String message) {
        jdbc.update("UPDATE bots SET webhook_last_error_at = ?, webhook_last_error_message = ? WHERE user_id = ?",
                Timestamp.from(at), message, botUserId);
    }
}
