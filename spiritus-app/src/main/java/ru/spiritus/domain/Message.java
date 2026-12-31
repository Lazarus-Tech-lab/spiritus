package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: Message. body может быть пустым (null), только если есть вложения — это проверяет сервис. Без Spring/JPA. */
public class Message {
    private UUID id;
    private UUID chatId;
    private UUID senderId;
    private String body;
    private UUID parentMessageId;
    private UUID forwardedFromMessageId;
    private UUID forwardedFromUserId;
    private String forwardedFromNickname;
    private String nonce;
    private Instant expiresAt;
    private Instant createdAt;
    private Instant editedAt;
    private Instant deletedAt;
    /** Ответ на сообщение того же чата (#8); не путать с parentMessageId — комментарием к посту. */
    private UUID replyToMessageId;
    /** #160: процитированный фрагмент чужого сообщения (над пузырём) и его смещение в plain-тексте оригинала. */
    private String quoteText;
    private Integer quoteOffset;
    /** #424: тема форума; null — «General» (и все сообщения обычных чатов). */
    private UUID topicId;
    /** #586: сообщение-контакт — чей профиль отправили (null — обычное сообщение). */
    private UUID contactUserId;
    /** #690: сквозной номер в чате (null — ещё не сохранено; выдаёт репозиторий при первом insert). */
    private Long chatSeq;
    /** #690: reply_markup как JSON-текст (ставит только серверный код BOT/SYSTEM). */
    private String replyMarkup;
    /** #700: бот, через чей inline-результат человек отправил сообщение («via @bot»); null — обычное. */
    private UUID viaBotId;

    public Message(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                   UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                   String nonce, Instant expiresAt,
                   Instant createdAt, Instant editedAt, Instant deletedAt) {
        this(id, chatId, senderId, body, parentMessageId, forwardedFromMessageId, forwardedFromUserId,
                forwardedFromNickname, nonce, expiresAt, createdAt, editedAt, deletedAt, null);
    }

    public Message(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                   UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                   String nonce, Instant expiresAt,
                   Instant createdAt, Instant editedAt, Instant deletedAt, UUID replyToMessageId) {
        this(id, chatId, senderId, body, parentMessageId, forwardedFromMessageId, forwardedFromUserId,
                forwardedFromNickname, nonce, expiresAt, createdAt, editedAt, deletedAt, replyToMessageId, null, null);
    }

    public Message(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                   UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                   String nonce, Instant expiresAt,
                   Instant createdAt, Instant editedAt, Instant deletedAt, UUID replyToMessageId,
                   String quoteText, Integer quoteOffset) {
        this(id, chatId, senderId, body, parentMessageId, forwardedFromMessageId, forwardedFromUserId,
                forwardedFromNickname, nonce, expiresAt, createdAt, editedAt, deletedAt, replyToMessageId,
                quoteText, quoteOffset, null);
    }

    public Message(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                   UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                   String nonce, Instant expiresAt,
                   Instant createdAt, Instant editedAt, Instant deletedAt, UUID replyToMessageId,
                   String quoteText, Integer quoteOffset, UUID topicId) {
        this(id, chatId, senderId, body, parentMessageId, forwardedFromMessageId, forwardedFromUserId,
                forwardedFromNickname, nonce, expiresAt, createdAt, editedAt, deletedAt, replyToMessageId,
                quoteText, quoteOffset, topicId, null);
    }

    public Message(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                   UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                   String nonce, Instant expiresAt,
                   Instant createdAt, Instant editedAt, Instant deletedAt, UUID replyToMessageId,
                   String quoteText, Integer quoteOffset, UUID topicId, UUID contactUserId) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.senderId = Objects.requireNonNull(senderId, "senderId");
        this.body = normalizeBody(body);
        this.parentMessageId = parentMessageId;
        this.forwardedFromMessageId = forwardedFromMessageId;
        this.forwardedFromUserId = forwardedFromUserId;
        this.forwardedFromNickname = forwardedFromNickname;
        this.nonce = nonce;
        this.expiresAt = expiresAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.editedAt = editedAt;
        this.deletedAt = deletedAt;
        this.replyToMessageId = replyToMessageId;
        this.quoteText = quoteText;
        this.quoteOffset = quoteText == null ? null : quoteOffset;
        this.topicId = topicId;
        this.contactUserId = contactUserId;
    }

    /** #690: загрузка из хранилища / установка разметки (не меняет editedAt). */
    public Message withBotFields(Long chatSeq, String replyMarkup) {
        this.chatSeq = chatSeq;
        this.replyMarkup = replyMarkup;
        return this;
    }

    public Message withReplyMarkup(String replyMarkup) {
        this.replyMarkup = replyMarkup;
        return this;
    }

    /** #700: пометка «via @bot» (до сохранения или при загрузке из хранилища). */
    public Message withViaBotId(UUID viaBotId) {
        this.viaBotId = viaBotId;
        return this;
    }

    public UUID getViaBotId() { return viaBotId; }
    public Long getChatSeq() { return chatSeq; }
    public String getReplyMarkup() { return replyMarkup; }

    /** #424: положить сообщение в тему (до сохранения); null — «General». */
    public void assignTopic(UUID topicId) {
        this.topicId = topicId;
    }

    public static Message create(UUID chatId, UUID senderId, String body) {
        return create(chatId, senderId, body, null);
    }

    public static Message create(UUID chatId, UUID senderId, String body, UUID parentMessageId) {
        return new Message(UUID.randomUUID(), chatId, senderId, body, parentMessageId,
                null, null, null, null, null, Instant.now(), null, null);
    }

    public static Message createForward(UUID chatId, UUID senderId, String body,
                                        UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname) {
        return createForward(chatId, senderId, body, forwardedFromMessageId, forwardedFromUserId, forwardedFromNickname, null);
    }

    /** #586: пересылка с сохранением contactUserId исходного сообщения-контакта. */
    public static Message createForward(UUID chatId, UUID senderId, String body,
                                        UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                                        UUID contactUserId) {
        return new Message(UUID.randomUUID(), chatId, senderId, body, null,
                forwardedFromMessageId, forwardedFromUserId, forwardedFromNickname,
                null, null, Instant.now(), null, null, null, null, null, null, contactUserId);
    }

    /** #586: сообщение-контакт; body — запасной текст «@ник». */
    public static Message createContact(UUID chatId, UUID senderId, String body, UUID contactUserId) {
        return new Message(UUID.randomUUID(), chatId, senderId, body, null,
                null, null, null, null, null, Instant.now(), null, null, null, null, null, null, contactUserId);
    }

    /** Обычное сообщение или комментарий, отвечающее на replyToMessageId (может быть null). */
    public static Message create(UUID chatId, UUID senderId, String body, UUID parentMessageId, UUID replyToMessageId) {
        return new Message(UUID.randomUUID(), chatId, senderId, body, parentMessageId,
                null, null, null, null, null, Instant.now(), null, null, replyToMessageId);
    }

    /** #160: ответ с цитатой фрагмента (quoteText/quoteOffset уже провалидированы сервисом). */
    public static Message create(UUID chatId, UUID senderId, String body, UUID parentMessageId, UUID replyToMessageId,
                                 String quoteText, Integer quoteOffset) {
        return new Message(UUID.randomUUID(), chatId, senderId, body, parentMessageId,
                null, null, null, null, null, Instant.now(), null, null, replyToMessageId, quoteText, quoteOffset);
    }

    /** Секретное сообщение: шифротекст + nonce, серверный срок жизни 24 часа. */
    public static Message createSecret(UUID chatId, UUID senderId, String ciphertext, String nonce) {
        return createSecret(chatId, senderId, ciphertext, nonce, null);
    }

    public static Message createSecret(UUID chatId, UUID senderId, String ciphertext, String nonce, UUID replyToMessageId) {
        Instant now = Instant.now();
        return new Message(UUID.randomUUID(), chatId, senderId, ciphertext, null,
                null, null, null, nonce, now.plusSeconds(24 * 3600), now, null, null, replyToMessageId);
    }

    public boolean isExpired(Instant now) {
        return expiresAt != null && !expiresAt.isAfter(now);
    }

    public void edit(String newBody, Instant now) {
        if (deletedAt != null) {
            throw new IllegalArgumentException("message is deleted");
        }
        this.body = normalizeBody(newBody);
        this.editedAt = Objects.requireNonNull(now, "now");
    }

    public void softDelete(Instant now) {
        if (deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(now, "now");
        }
    }

    public boolean isDeleted() { return deletedAt != null; }
    public boolean isComment() { return parentMessageId != null; }

    static String normalizeBody(String body) {
        if (body == null) return null;
        String trimmed = body.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public UUID getSenderId() { return senderId; }
    public String getBody() { return body; }
    public UUID getParentMessageId() { return parentMessageId; }
    public UUID getForwardedFromMessageId() { return forwardedFromMessageId; }
    public UUID getForwardedFromUserId() { return forwardedFromUserId; }
    public String getForwardedFromNickname() { return forwardedFromNickname; }
    public String getNonce() { return nonce; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getEditedAt() { return editedAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public UUID getReplyToMessageId() { return replyToMessageId; }
    public String getQuoteText() { return quoteText; }
    public Integer getQuoteOffset() { return quoteOffset; }
    public UUID getTopicId() { return topicId; }
    public UUID getContactUserId() { return contactUserId; }
}
