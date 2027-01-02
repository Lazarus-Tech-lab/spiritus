package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * События spiritus-app (очередь bot-updates) -> Telegram {@code Update}. Тип события — из ключа маршрутизации
 * {@code bot.update.<type>}. Обязательные поля Telegram-объектов заполняются всегда: aiogram/PTB падают без них.
 * chat.id — {@code chats.tg_num}, message_id — {@code messages.chat_seq}, user.id — {@code users.tg_num}.
 */
@Component
public class UpdateMapper {
    public static final String MESSAGE = "message";
    public static final String CHANNEL_POST = "channel_post";
    public static final String MY_CHAT_MEMBER = "my_chat_member";
    public static final String CALLBACK_QUERY = "callback_query";
    public static final String INLINE_QUERY = "inline_query";
    public static final String CHOSEN_INLINE_RESULT = "chosen_inline_result";
    public static final String MESSAGE_REACTION = "message_reaction";
    public static final String EDITED_MESSAGE = "edited_message";
    public static final String EDITED_CHANNEL_POST = "edited_channel_post";
    public static final String CHAT_MEMBER = "chat_member";

    /** Типы, которые Telegram не присылает без явного allowed_updates (#749). */
    public static final java.util.List<String> EXCLUDED_BY_DEFAULT = java.util.List.of(MESSAGE_REACTION, CHAT_MEMBER);

    /** Готовое к сохранению обновление: тип, бот-получатель и функция «update_id -> JSON Update». */
    public record Mapped(UUID botUserId, String type, java.util.function.LongFunction<String> payload) {}

    private final BotStore store;
    private final ObjectMapper json;

    public UpdateMapper(BotStore store, ObjectMapper json) {
        this.store = store;
        this.json = json;
    }

    /** null — событие неизвестного типа или с неполными данными (пропускаем). */
    public Mapped map(String type, JsonNode e) {
        if (type == null || e == null || !e.isObject()) return null;
        UUID bot = uuid(e, "botUserId");
        if (bot == null) return null;
        ObjectNode body = switch (type) {
            case MESSAGE -> message(e, bot, false);
            case CHANNEL_POST -> message(e, bot, true);
            case EDITED_MESSAGE -> edited(message(e, bot, false), e);
            case EDITED_CHANNEL_POST -> edited(message(e, bot, true), e);
            case MY_CHAT_MEMBER -> myChatMember(e, bot);
            case CHAT_MEMBER -> chatMemberUpdate(e);
            case CALLBACK_QUERY -> callback(e, bot);
            case INLINE_QUERY -> inline(e);
            case CHOSEN_INLINE_RESULT -> chosen(e);
            case MESSAGE_REACTION -> reaction(e);
            default -> null;
        };
        if (body == null) return null;
        return new Mapped(bot, type, id -> {
            ObjectNode update = json.createObjectNode();
            update.put("update_id", id);
            update.set(type, body);
            return update.toString();
        });
    }

    /** #748: правка — то же сообщение + edit_date (секунды). */
    private ObjectNode edited(ObjectNode m, JsonNode e) {
        if (m == null) return null;
        m.put("edit_date", e.hasNonNull("editedAt") ? epochSeconds(e.get("editedAt")) : m.get("date").asLong());
        return m;
    }

    /** #748: изменение членства НЕ-бота (chat_member): userId — чей статус изменился, fromUserId — кто изменил. */
    private ObjectNode chatMemberUpdate(JsonNode e) {
        Optional<BotStore.UserInfo> target = store.user(uuid(e, "userId"));
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        Optional<BotStore.ChatInfo> chat = store.chat(uuid(e, "chatId"));
        if (target.isEmpty() || chat.isEmpty() || !e.path("newStatus").isTextual() || !e.path("oldStatus").isTextual()) return null;
        BotStore.UserInfo actor = from.orElse(target.get());
        ObjectNode n = json.createObjectNode();
        n.set("chat", chat(chat.get(), actor));
        n.set("from", user(actor));
        n.put("date", epochSeconds(e.get("createdAt")));
        boolean channel = "channel".equals(chatType(chat.get().type()));
        n.set("old_chat_member", chatMember(target.get(), e.get("oldStatus").asText(), channel));
        n.set("new_chat_member", chatMember(target.get(), e.get("newStatus").asText(), channel, perms(e.get("restrictions"))));
        return n;
    }

    private ObjectNode message(JsonNode e, UUID bot, boolean channelPost) {
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        Optional<BotStore.ChatInfo> chat = store.chat(uuid(e, "chatId"));
        if (from.isEmpty() || chat.isEmpty()) return null;
        ObjectNode m = json.createObjectNode();
        m.put("message_id", e.path("chatSeq").asLong());
        boolean channel = channelPost || "channel".equals(chatType(chat.get().type()));
        if (channel) {
            // пост канала: без from, автор — сам канал (sender_chat)
            m.set("sender_chat", chat(chat.get(), from.get()));
        } else {
            m.set("from", user(from.get()));
        }
        m.set("chat", chat(chat.get(), from.get()));
        m.put("date", epochSeconds(e.get("createdAt")));
        boolean shared = !"private".equals(chatType(chat.get().type()));
        String text = e.path("text").isTextual() ? e.get("text").asText() : null;
        java.util.List<AppClient.File> files = BotMedia.fromEvent(e.get("attachments"));
        if (!files.isEmpty()) {
            // #735: у сообщения с файлом текст — подпись (caption), как в Telegram
            BotMedia.put(m, files, false);
            if (text != null && !text.isBlank()) m.put("caption", text);
        } else if (text != null) {
            m.put("text", text);
            if (text.startsWith("/") && text.length() > 1) {
                int end = 1;
                while (end < text.length() && !Character.isWhitespace(text.charAt(end))) end++;
                ArrayNode entities = m.putArray("entities");
                ObjectNode ent = entities.addObject();
                ent.put("type", "bot_command");
                ent.put("offset", 0);
                ent.put("length", end);
            }
            if (shared) addMentions(m, text);
        }
        JsonNode markup = markup(e.get("replyMarkup"));
        if (markup != null) m.set("reply_markup", markup);
        if (e.path("threadNum").isNumber() && chat.get().forum()) {
            // #750: сообщение из темы форума (у General номера темы в событии нет)
            m.put("message_thread_id", e.get("threadNum").asLong());
            m.put("is_topic_message", true);
        }
        if (e.path("replyToSeq").isNumber()) {
            // минимальный Message: автор и текст исходного сообщения событие не несёт
            ObjectNode reply = m.putObject("reply_to_message");
            reply.put("message_id", e.get("replyToSeq").asLong());
            reply.set("chat", chat(chat.get(), from.get()));
            reply.put("date", m.get("date").asLong());
        }
        return m;
    }

    /** #698: @упоминания в тексте группы/канала -> entities type=mention (смещения в UTF-16, как в Telegram). */
    private void addMentions(ObjectNode m, String text) {
        java.util.regex.Matcher mt = MENTION.matcher(text);
        while (mt.find()) {
            ArrayNode entities = m.has("entities") ? (ArrayNode) m.get("entities") : m.putArray("entities");
            ObjectNode ent = entities.addObject();
            ent.put("type", "mention");
            ent.put("offset", mt.start());
            ent.put("length", mt.end() - mt.start());
        }
    }

    private static final java.util.regex.Pattern MENTION =
            java.util.regex.Pattern.compile("(?<![A-Za-z0-9_@])@[A-Za-z][A-Za-z0-9_]{2,31}");

    /** #698: изменение членства бота в чате (my_chat_member). */
    private ObjectNode myChatMember(JsonNode e, UUID bot) {
        Optional<BotStore.UserInfo> botUser = store.user(bot);
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        Optional<BotStore.ChatInfo> chat = store.chat(uuid(e, "chatId"));
        if (botUser.isEmpty() || chat.isEmpty() || !e.path("newStatus").isTextual() || !e.path("oldStatus").isTextual()) return null;
        BotStore.UserInfo actor = from.orElse(botUser.get());
        ObjectNode n = json.createObjectNode();
        n.set("chat", chat(chat.get(), actor));
        n.set("from", user(actor));
        n.put("date", epochSeconds(e.get("createdAt")));
        boolean channel = "channel".equals(chatType(chat.get().type()));
        n.set("old_chat_member", chatMember(botUser.get(), e.get("oldStatus").asText(), channel));
        n.set("new_chat_member", chatMember(botUser.get(), e.get("newStatus").asText(), channel, perms(e.get("restrictions"))));
        return n;
    }

    /** Bot API ChatMember: обязательные поля всех статусов заполнены (aiogram/PTB падают без них). */
    ObjectNode chatMember(BotStore.UserInfo u, String status, boolean channel) {
        return chatMember(u, status, channel, null);
    }

    /** #752: права ограниченного участника, свёрнутые app до четырёх групп; untilEpoch 0 — навсегда. */
    record Perms(boolean messages, boolean media, boolean polls, boolean other, long untilEpoch) {}

    /** Права из поля restrictions события app (null — поля нет). */
    static Perms perms(JsonNode r) {
        if (r == null || r.isNull()) return null;
        JsonNode until = r.get("untilDate");
        return new Perms(r.path("canSendMessages").asBoolean(), r.path("canSendMedia").asBoolean(),
                r.path("canSendPolls").asBoolean(), r.path("canSendOther").asBoolean(),
                until == null || until.isNull() ? 0 : epochSeconds(until));
    }

    ObjectNode chatMember(BotStore.UserInfo u, String status, boolean channel, Perms perms) {
        ObjectNode n = json.createObjectNode();
        n.set("user", user(u));
        n.put("status", status);
        switch (status) {
            case "creator" -> n.put("is_anonymous", false);
            case "administrator" -> {
                n.put("can_be_edited", false);
                n.put("is_anonymous", false);
                for (String right : new String[]{"can_manage_chat", "can_delete_messages", "can_manage_video_chats",
                        "can_restrict_members", "can_promote_members", "can_change_info", "can_invite_users",
                        "can_post_stories", "can_edit_stories", "can_delete_stories"}) {
                    n.put(right, false);
                }
                n.put("can_manage_chat", true);
                if (channel) {
                    n.put("can_post_messages", true);
                    n.put("can_edit_messages", true);
                    n.put("can_delete_messages", true);
                }
            }
            case "member" -> { }
            case "kicked" -> n.put("until_date", 0);
            case "restricted" -> {
                // #752: права неизвестны (старое состояние в событии) — как «всё запрещено»
                Perms p = perms != null ? perms : new Perms(false, false, false, false, 0);
                n.put("is_member", true);
                n.put("can_send_messages", p.messages());
                for (String f : new String[]{"can_send_audios", "can_send_documents", "can_send_photos", "can_send_videos",
                        "can_send_video_notes", "can_send_voice_notes"}) {
                    n.put(f, p.media());
                }
                n.put("can_send_polls", p.polls());
                n.put("can_send_other_messages", p.other());
                n.put("can_add_web_page_previews", p.other() && p.messages());
                n.put("can_change_info", false);
                n.put("can_invite_users", false);
                n.put("can_pin_messages", false);
                n.put("can_manage_topics", false);
                n.put("until_date", p.untilEpoch());
            }
            default -> { }
        }
        return n;
    }

    private ObjectNode callback(JsonNode e, UUID bot) {
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        Optional<BotStore.UserInfo> botUser = store.user(bot);
        Optional<BotStore.ChatInfo> chat = store.chat(uuid(e, "chatId"));
        if (from.isEmpty() || botUser.isEmpty() || chat.isEmpty() || uuid(e, "callbackId") == null) return null;
        ObjectNode c = json.createObjectNode();
        c.put("id", e.get("callbackId").asText());
        c.set("from", user(from.get()));
        ObjectNode msg = c.putObject("message");
        msg.put("message_id", e.path("chatSeq").asLong());
        msg.set("from", user(botUser.get()));
        msg.set("chat", chat(chat.get(), from.get()));
        msg.put("date", epochSeconds(e.get("createdAt")));
        if (chat.get().forum()) {
            Long thread = store.threadNumOfMessage(uuid(e, "messageId"));
            if (thread != null) {
                msg.put("message_thread_id", thread);
                msg.put("is_topic_message", true);
            }
        }
        c.put("chat_instance", Long.toString(chat.get().tgNum()));
        c.put("data", e.path("data").asText(""));
        return c;
    }

    /** #749: message_reaction — человек поставил/сменил/снял реакцию (old_reaction/new_reaction — ReactionTypeEmoji). */
    private ObjectNode reaction(JsonNode e) {
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "userId"));
        Optional<BotStore.ChatInfo> chat = store.chat(uuid(e, "chatId"));
        if (from.isEmpty() || chat.isEmpty() || !e.path("messageId").isTextual()) return null;
        ObjectNode n = json.createObjectNode();
        n.set("chat", chat(chat.get(), from.get()));
        n.put("message_id", e.path("chatSeq").asLong());
        n.set("user", user(from.get()));
        n.put("date", epochSeconds(e.get("createdAt")));
        for (String[] f : new String[][]{{"oldEmoji", "old_reaction"}, {"newEmoji", "new_reaction"}}) {
            ArrayNode arr = n.putArray(f[1]);
            if (e.path(f[0]).isTextual() && !e.get(f[0]).asText().isBlank()) {
                ObjectNode r = arr.addObject();
                r.put("type", "emoji");
                r.put("emoji", e.get(f[0]).asText());
            }
        }
        return n;
    }

    private ObjectNode inline(JsonNode e) {
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        if (from.isEmpty() || uuid(e, "queryId") == null) return null;
        ObjectNode q = json.createObjectNode();
        q.put("id", e.get("queryId").asText());
        q.set("from", user(from.get()));
        q.put("query", e.path("query").asText(""));
        q.put("offset", e.path("offset").asText(""));
        String chatType = chatType(e.path("chatType").isTextual() ? e.get("chatType").asText() : null);
        if (chatType != null) q.put("chat_type", chatType);
        return q;
    }

    private ObjectNode chosen(JsonNode e) {
        Optional<BotStore.UserInfo> from = store.user(uuid(e, "fromUserId"));
        if (from.isEmpty() || !e.path("resultId").isTextual()) return null;
        ObjectNode r = json.createObjectNode();
        r.put("result_id", e.get("resultId").asText());
        r.set("from", user(from.get()));
        r.put("query", e.path("query").asText(""));
        return r;
    }

    ObjectNode user(BotStore.UserInfo u) {
        ObjectNode n = json.createObjectNode();
        n.put("id", u.tgNum());
        n.put("is_bot", u.bot());
        n.put("first_name", u.displayName());
        if (u.username() != null) n.put("username", u.username());
        return n;
    }

    private ObjectNode chat(BotStore.ChatInfo c, BotStore.UserInfo peer) {
        ObjectNode n = json.createObjectNode();
        n.put("id", c.tgNum());
        String type = chatType(c.type());
        n.put("type", type == null ? "private" : type);
        if ("private".equals(n.get("type").asText())) {
            n.put("first_name", peer.displayName());
            if (peer.username() != null) n.put("username", peer.username());
        } else if (c.title() != null) {
            n.put("title", c.title());
        }
        if (c.forum()) n.put("is_forum", true);
        return n;
    }

    /** DIRECT/SELF/SECRET -> private, GROUP -> group, CHANNEL -> channel; иначе null. */
    static String chatType(String internal) {
        if (internal == null) return null;
        return switch (internal.toUpperCase()) {
            case "DIRECT", "SELF", "SECRET", "PRIVATE" -> "private";
            case "GROUP" -> "group";
            case "SUPERGROUP" -> "supergroup";
            case "CHANNEL" -> "channel";
            case "SENDER" -> "sender";
            default -> null;
        };
    }

    /** replyMarkup приходит строкой JSON или объектом; годится только inline_keyboard. */
    private JsonNode markup(JsonNode n) {
        if (n == null || n.isNull()) return null;
        try {
            JsonNode parsed = n.isTextual() ? json.readTree(n.asText()) : n;
            return parsed != null && parsed.path("inline_keyboard").isArray() ? parsed : null;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return null;
        }
    }

    /** Instant как ISO-строка или как число секунд (в т.ч. дробное). */
    static long epochSeconds(JsonNode n) {
        if (n == null || n.isNull()) return Instant.now().getEpochSecond();
        if (n.isNumber()) return n.asLong();
        try {
            return Instant.parse(n.asText()).getEpochSecond();
        } catch (RuntimeException ex) {
            return Instant.now().getEpochSecond();
        }
    }

    private static UUID uuid(JsonNode e, String field) {
        JsonNode v = e.get(field);
        if (v == null || !v.isTextual()) return null;
        try {
            return UUID.fromString(v.asText());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
