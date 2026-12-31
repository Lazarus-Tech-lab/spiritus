package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "messages")
public class MessageJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "sender_id", nullable = false)
    private UUID senderId;

    @Column(columnDefinition = "TEXT")
    private String body;

    @Column(name = "parent_message_id")
    private UUID parentMessageId;

    @Column(name = "forwarded_from_message_id")
    private UUID forwardedFromMessageId;

    @Column(name = "forwarded_from_user_id")
    private UUID forwardedFromUserId;

    @Column(name = "forwarded_from_nickname", length = 64)
    private String forwardedFromNickname;

    @Column(columnDefinition = "TEXT")
    private String nonce;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "edited_at")
    private Instant editedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "reply_to_message_id")
    private UUID replyToMessageId;

    @Column(name = "quote_text", columnDefinition = "TEXT")
    private String quoteText;

    @Column(name = "quote_offset")
    private Integer quoteOffset;

    @Column(name = "topic_id")
    private UUID topicId;

    @Column(name = "contact_user_id")
    private UUID contactUserId;

    /** #690: номер в чате; выдаётся при первом insert и не меняется (nullable на уровне JPA — тесты на H2 вставляют строки SQL-ом). */
    @Column(name = "chat_seq", updatable = false)
    private Long chatSeq;

    /** #690: JSON разметки кнопок бота/системы, как есть. */
    @Column(name = "reply_markup", columnDefinition = "TEXT")
    private String replyMarkup;

    /** #700: бот, через чей inline-результат отправлено сообщение. */
    @Column(name = "via_bot_id")
    private UUID viaBotId;

    protected MessageJpaEntity() {}

    public MessageJpaEntity(UUID id, UUID chatId, UUID senderId, String body, UUID parentMessageId,
                            UUID forwardedFromMessageId, UUID forwardedFromUserId, String forwardedFromNickname,
                            String nonce, Instant expiresAt,
                            Instant createdAt, Instant editedAt, Instant deletedAt, UUID replyToMessageId,
                            String quoteText, Integer quoteOffset, UUID topicId, UUID contactUserId) {
        this.id = id; this.chatId = chatId; this.senderId = senderId; this.body = body;
        this.parentMessageId = parentMessageId;
        this.forwardedFromMessageId = forwardedFromMessageId;
        this.forwardedFromUserId = forwardedFromUserId;
        this.forwardedFromNickname = forwardedFromNickname;
        this.nonce = nonce;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt; this.editedAt = editedAt; this.deletedAt = deletedAt;
        this.replyToMessageId = replyToMessageId;
        this.quoteText = quoteText; this.quoteOffset = quoteOffset;
        this.topicId = topicId;
        this.contactUserId = contactUserId;
    }
    public UUID getViaBotId() { return viaBotId; }
    public MessageJpaEntity withViaBotId(UUID viaBotId) {
        this.viaBotId = viaBotId;
        return this;
    }
    public Long getChatSeq() { return chatSeq; }
    public String getReplyMarkup() { return replyMarkup; }
    public MessageJpaEntity withBotFields(Long chatSeq, String replyMarkup) {
        this.chatSeq = chatSeq;
        this.replyMarkup = replyMarkup;
        return this;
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
    public UUID getReplyToMessageId() { return replyToMessageId; }
    public String getQuoteText() { return quoteText; }
    public Integer getQuoteOffset() { return quoteOffset; }
    public UUID getTopicId() { return topicId; }
    public UUID getContactUserId() { return contactUserId; }
    public Instant getDeletedAt() { return deletedAt; }
}
