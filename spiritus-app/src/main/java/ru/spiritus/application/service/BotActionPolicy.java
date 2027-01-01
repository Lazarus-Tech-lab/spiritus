package ru.spiritus.application.service;

import org.springframework.stereotype.Component;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserBlockPolicy;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;

import java.util.UUID;

/**
 * #696: правила действий бота через Bot API (права не ослабляются). SECRET для бота не существует (404);
 * писать первым в личку нельзя (403); заблокировавшему бота человеку писать нельзя (403).
 */
@Component
public class BotActionPolicy {
    private final ChatRepository chats;
    private final MessageRepository messages;
    private final UserBlockPolicy blocks;

    public BotActionPolicy(ChatRepository chats, MessageRepository messages, UserBlockPolicy blocks) {
        this.chats = chats;
        this.messages = messages;
        this.blocks = blocks;
    }

    /** Любое действие бота в чате: SECRET-чат для бота «не найден». */
    public Chat requireAccessible(UUID chatId) {
        Chat chat = chats.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        if (chat.isSecret()) throw ApiException.notFound("chat");
        return chat;
    }

    /** Новая отправка: доступность + правила личного чата. */
    public void checkSend(UUID botId, UUID chatId) {
        Chat chat = requireAccessible(chatId);
        if (!chat.isDirect()) return;
        var participants = chats.findParticipants(chatId);
        if (participants.stream().noneMatch(p -> p.getUserId().equals(botId))) {
            throw ApiException.forbidden("not a chat participant");
        }
        UUID peer = participants.stream().map(ChatParticipant::getUserId)
                .filter(u -> !u.equals(botId)).findFirst().orElse(null);
        if (peer == null) return;
        if (!messages.existsFromOtherSender(chatId, botId)) {
            throw ApiException.forbidden("bot can't initiate conversation with a user");
        }
        if (blocks.isBlocked(peer, botId)) {
            throw ApiException.forbidden("bot was blocked by the user");
        }
    }

    /** #698: чат доступен и бот в нём участник; иначе 404 (для Bot API - «chat not found»). */
    public java.util.List<ChatParticipant> requireBotMember(UUID botId, UUID chatId) {
        requireAccessible(chatId);
        var participants = chats.findParticipants(chatId);
        if (participants.stream().noneMatch(p -> p.getUserId().equals(botId))) throw ApiException.notFound("chat");
        return participants;
    }
}
