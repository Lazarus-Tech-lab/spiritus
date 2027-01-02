package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #690: доставка обновлений боту (RabbitMQ, ключ {@code bot.update.<type>}); сбой брокера не должен ронять запрос. */
public interface BotUpdatePublisher {
    /** Нажатие inline-кнопки. chatSeq — номер сообщения в чате (для Bot API message_id). */
    record CallbackQuery(UUID callbackId, UUID botUserId, UUID fromUserId, UUID chatId, UUID messageId,
                         long chatSeq, String data, Instant createdAt) {}

    void publishCallbackQuery(CallbackQuery update);

    /** #695: новое сообщение человека в личном чате с ботом (bot.update.message). replyMarkup — JSON или null. */
    record MessageUpdate(UUID messageId, UUID chatId, long chatSeq, UUID botUserId, UUID fromUserId, String text,
                         String replyMarkup, Long replyToSeq, Instant createdAt, List<FileInfo> attachments,
                         String chatType, UUID replyToSenderId, Long threadNum, Instant editedAt) {
        /** #748: editedAt — время правки (только для edited_message / edited_channel_post), иначе null. */
        public MessageUpdate(UUID messageId, UUID chatId, long chatSeq, UUID botUserId, UUID fromUserId, String text,
                             String replyMarkup, Long replyToSeq, Instant createdAt, List<FileInfo> attachments,
                             String chatType, UUID replyToSenderId, Long threadNum) {
            this(messageId, chatId, chatSeq, botUserId, fromUserId, text, replyMarkup, replyToSeq, createdAt,
                    attachments, chatType, replyToSenderId, threadNum, null);
        }

        public MessageUpdate withEditedAt(Instant at) {
            return new MessageUpdate(messageId, chatId, chatSeq, botUserId, fromUserId, text, replyMarkup, replyToSeq,
                    createdAt, attachments, chatType, replyToSenderId, threadNum, at);
        }

        /** #750: threadNum — номер темы форума (message_thread_id); null — не тема (General или не форум). */
        public MessageUpdate(UUID messageId, UUID chatId, long chatSeq, UUID botUserId, UUID fromUserId, String text,
                             String replyMarkup, Long replyToSeq, Instant createdAt, List<FileInfo> attachments,
                             String chatType, UUID replyToSenderId) {
            this(messageId, chatId, chatSeq, botUserId, fromUserId, text, replyMarkup, replyToSeq, createdAt,
                    attachments, chatType, replyToSenderId, null);
        }

        /** #698: chatType (DIRECT/GROUP/CHANNEL, null = DIRECT) и replyToSenderId (автор сообщения, на которое ответили). */
        public MessageUpdate(UUID messageId, UUID chatId, long chatSeq, UUID botUserId, UUID fromUserId, String text,
                             String replyMarkup, Long replyToSeq, Instant createdAt, List<FileInfo> attachments) {
            this(messageId, chatId, chatSeq, botUserId, fromUserId, text, replyMarkup, replyToSeq, createdAt,
                    attachments, null, null, null);
        }

        public MessageUpdate(UUID messageId, UUID chatId, long chatSeq, UUID botUserId, UUID fromUserId, String text,
                             String replyMarkup, Long replyToSeq, Instant createdAt) {
            this(messageId, chatId, chatSeq, botUserId, fromUserId, text, replyMarkup, replyToSeq, createdAt, List.of());
        }
    }

    /** #735: вложение сообщения для бота; fileId = id вложения (file_id Bot API), kind — AttachmentKind. */
    record FileInfo(UUID fileId, String kind, String fileName, String contentType, long sizeBytes, Integer durationSec) {}

    void publishMessage(MessageUpdate update);

    /** #698: пост канала боту-участнику (bot.update.channel_post). По умолчанию ничего не делает. */
    default void publishChannelPost(MessageUpdate update) {}

    /** #698: изменение членства бота (bot.update.my_chat_member); статусы: creator/administrator/member/left/kicked. */
    record ChatMemberUpdate(UUID chatId, UUID botUserId, UUID fromUserId, String oldStatus, String newStatus,
                            Instant createdAt, UUID userId, Permissions restrictions) {
        /** chat_member без ограничений (#748). */
        public ChatMemberUpdate(UUID chatId, UUID botUserId, UUID fromUserId, String oldStatus, String newStatus,
                                Instant createdAt, UUID userId) {
            this(chatId, botUserId, fromUserId, oldStatus, newStatus, createdAt, userId, null);
        }

        /** my_chat_member: статус меняется у самого бота (userId == botUserId). */
        public ChatMemberUpdate(UUID chatId, UUID botUserId, UUID fromUserId, String oldStatus, String newStatus,
                                Instant createdAt) {
            this(chatId, botUserId, fromUserId, oldStatus, newStatus, createdAt, botUserId, null);
        }
    }

    /** #752: права ограниченного участника (статус restricted); untilDate null — навсегда. */
    record Permissions(boolean canSendMessages, boolean canSendMedia, boolean canSendPolls, boolean canSendOther,
                       Instant untilDate) {}

    default void publishMyChatMember(ChatMemberUpdate update) {}

    /** #748: изменение членства НЕ-бота — ботам-админам чата (bot.update.chat_member); userId — чей статус изменился. */
    default void publishChatMember(ChatMemberUpdate update) {}

    /** #748: правка сообщения человеком (bot.update.edited_message / edited_channel_post); update.editedAt() задан. */
    default void publishEditedMessage(MessageUpdate update) {}

    default void publishEditedChannelPost(MessageUpdate update) {}

    /** #700: inline-запрос «@bot запрос»; chatId/chatType — null, если запрос не из чата. */
    record InlineQuery(UUID queryId, UUID botUserId, UUID fromUserId, String query, String offset,
                       UUID chatId, String chatType, Instant createdAt) {}

    /** #700: пользователь выбрал результат inline-запроса и отправил сообщение. */
    record ChosenInlineResult(UUID queryId, String resultId, UUID botUserId, UUID fromUserId, String query,
                              UUID chatId, UUID messageId, long chatSeq, Instant createdAt) {}

    /** #749: человек поставил/сменил/снял реакцию (bot.update.message_reaction); oldEmoji/newEmoji — null, если не было/снята. */
    record ReactionUpdate(UUID botUserId, UUID chatId, String chatType, UUID messageId, long chatSeq, UUID userId,
                          String oldEmoji, String newEmoji, Instant createdAt) {}

    default void publishMessageReaction(ReactionUpdate update) {}

    void publishInlineQuery(InlineQuery update);

    void publishChosenInlineResult(ChosenInlineResult update);
}
