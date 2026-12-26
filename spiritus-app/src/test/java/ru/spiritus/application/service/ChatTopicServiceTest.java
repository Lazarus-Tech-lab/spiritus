package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ChatTopicRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatTopic;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** #424: права и маршрутизация тем форума на моках (интеграция — ForumTopicsIntegrationTest). */
@ExtendWith(MockitoExtension.class)
class ChatTopicServiceTest {
    @Mock ChatTopicRepository topics;
    @Mock ChatRepository chats;
    @Mock MessageEventPublisher publisher;

    ChatTopicService service;
    UUID ownerId = UUID.randomUUID();
    UUID adminId = UUID.randomUUID();
    UUID authorId = UUID.randomUUID();
    UUID otherId = UUID.randomUUID();
    Chat chat;
    UUID chatId;

    @BeforeEach
    void setUp() {
        service = new ChatTopicService(topics, chats, publisher);
        chat = Chat.createGroup("Форум", ownerId);
        chat.setForum(true);
        chatId = chat.getId();
        lenient().when(chats.findChatById(chatId)).thenReturn(Optional.of(chat));
        member(ownerId, ParticipantRole.OWNER);
        member(adminId, ParticipantRole.ADMIN);
        member(authorId, ParticipantRole.MEMBER);
        member(otherId, ParticipantRole.MEMBER);
    }

    private ChatParticipant member(UUID userId, ParticipantRole role) {
        ChatParticipant p = new ChatParticipant(UUID.randomUUID(), chatId, userId, role, null, Instant.now(), null);
        lenient().when(chats.findParticipant(chatId, userId)).thenReturn(Optional.of(p));
        return p;
    }

    private ChatTopic topic() {
        ChatTopic t = ChatTopic.create(chatId, "Идеи", null, null, authorId);
        lenient().when(topics.findById(t.getId())).thenReturn(Optional.of(t));
        lenient().when(topics.save(any())).thenAnswer(i -> i.getArgument(0));
        return t;
    }

    @Test
    void onlyOwnerOrAdminTogglesForum() {
        Chat plain = Chat.createGroup("Обычная", ownerId);
        when(chats.findChatById(plain.getId())).thenReturn(Optional.of(plain));
        when(chats.findParticipant(plain.getId(), authorId)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), plain.getId(), authorId, ParticipantRole.MEMBER, null, Instant.now(), null)));
        assertEquals(403, assertThrows(ApiException.class, () -> service.setForum(authorId, plain.getId(), true)).getHttpStatus());
        verify(chats, never()).saveChat(any());
    }

    @Test
    void markReadClosesNotificationsAndPublishesChatRead() {
        ChatTopic t = topic();
        service.markRead(otherId, chatId, t.getId());
        verify(topics).saveReadAt(eq(t.getId()), eq(otherId), any());
        verify(topics).markNotificationsRead(eq(otherId), eq(chatId), eq(t.getId()), eq(false), any());
        verify(publisher).publishChatEvent(argThat(e -> ChatEvent.CHAT_READ.equals(e.type())
                && otherId.equals(e.actorId()) && chatId.equals(e.chatId())));
    }

    @Test
    void forumOnlyForGroups() {
        Chat channel = Chat.createChannel("Канал", ownerId, false);
        when(chats.findChatById(channel.getId())).thenReturn(Optional.of(channel));
        when(chats.findParticipant(channel.getId(), ownerId)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), channel.getId(), ownerId, ParticipantRole.OWNER, null, Instant.now(), null)));
        assertEquals(400, assertThrows(ApiException.class, () -> service.setForum(ownerId, channel.getId(), true)).getHttpStatus());
    }

    @Test
    void enablingCreatesGeneralAndPublishesTopicsEvent() {
        Chat plain = Chat.createGroup("Обычная", ownerId);
        when(chats.findChatById(plain.getId())).thenReturn(Optional.of(plain));
        when(chats.findParticipant(plain.getId(), ownerId)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), plain.getId(), ownerId, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(topics.findGeneral(plain.getId())).thenReturn(Optional.empty());
        service.setForum(ownerId, plain.getId(), true);
        verify(topics).save(argThat(t -> t.isGeneral() && "General".equals(t.getTitle())));
        verify(publisher).publishChatEvent(argThat(e -> ChatEvent.CHAT_TOPICS.equals(e.type())));
        assertTrue(plain.isForum());
    }

    @Test
    void renameCloseDeleteAllowedForAuthorAndModeratorsOnly() {
        ChatTopic t = topic();
        assertDoesNotThrow(() -> service.update(authorId, chatId, t.getId(), "Новое", null, null, null));
        assertDoesNotThrow(() -> service.update(adminId, chatId, t.getId(), null, null, null, true));
        assertDoesNotThrow(() -> service.update(ownerId, chatId, t.getId(), null, null, null, false));
        assertEquals(403, assertThrows(ApiException.class, () -> service.update(otherId, chatId, t.getId(), "x", null, null, null)).getHttpStatus());
        assertEquals(403, assertThrows(ApiException.class, () -> service.delete(otherId, chatId, t.getId())).getHttpStatus());
        service.delete(adminId, chatId, t.getId());
        verify(topics).deleteTopic(eq(t), any());
    }

    @Test
    void generalIsImmutableAndUndeletable() {
        ChatTopic g = ChatTopic.createGeneral(chatId, ownerId);
        when(topics.findById(g.getId())).thenReturn(Optional.of(g));
        assertEquals(400, assertThrows(ApiException.class, () -> service.delete(ownerId, chatId, g.getId())).getHttpStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.update(ownerId, chatId, g.getId(), "x", null, null, null)).getHttpStatus());
        verify(topics, never()).deleteTopic(any(), any());
    }

    @Test
    void routingPutsMessageInTopicAndRejectsForeignOrClosed() {
        ChatTopic t = topic();
        ChatParticipant other = chats.findParticipant(chatId, otherId).orElseThrow();
        Message m = Message.create(chatId, otherId, "привет");
        service.routeMessage(chat, other, t.getId(), m);
        assertEquals(t.getId(), m.getTopicId());

        ChatTopic foreign = ChatTopic.create(UUID.randomUUID(), "Чужая", null, null, authorId);
        when(topics.findById(foreign.getId())).thenReturn(Optional.of(foreign));
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.routeMessage(chat, other, foreign.getId(), Message.create(chatId, otherId, "x"))).getHttpStatus());

        t.close(Instant.now());
        assertEquals(403, assertThrows(ApiException.class,
                () -> service.routeMessage(chat, other, t.getId(), Message.create(chatId, otherId, "x"))).getHttpStatus());
        ChatParticipant author = chats.findParticipant(chatId, authorId).orElseThrow();
        Message fromAuthor = Message.create(chatId, authorId, "ok");
        service.routeMessage(chat, author, t.getId(), fromAuthor);
        assertEquals(t.getId(), fromAuthor.getTopicId());
    }

    @Test
    void withoutTopicIdMessageGoesToGeneralAndPlainGroupRejectsTopicId() {
        ChatTopic g = ChatTopic.createGeneral(chatId, ownerId);
        when(topics.findGeneral(chatId)).thenReturn(Optional.of(g));
        ChatParticipant other = chats.findParticipant(chatId, otherId).orElseThrow();
        Message m = Message.create(chatId, otherId, "общее");
        service.routeMessage(chat, other, null, m);
        assertNull(m.getTopicId());
        verify(topics).touchLastMessage(eq(g.getId()), any());

        Chat plain = Chat.createGroup("Обычная", ownerId);
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.routeMessage(plain, other, UUID.randomUUID(), Message.create(plain.getId(), otherId, "x"))).getHttpStatus());
        Message untouched = Message.create(plain.getId(), otherId, "x");
        service.routeMessage(plain, other, null, untouched);
        assertNull(untouched.getTopicId());
    }

    @Test
    void setMuteAnyParticipantPastDateRejectedNoEvent() {
        // #621: любой участник (не автор) мьютит; прошлая дата - 400; без даты - надолго; unmute = null; событий нет
        ChatTopic t = topic();
        var view = service.setMute(otherId, chatId, t.getId(), true, null);
        assertTrue(view.mutedUntil().isAfter(Instant.now().plusSeconds(86400L * 365)));
        verify(topics).setMute(eq(t.getId()), eq(otherId), eq(view.mutedUntil()));
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.setMute(otherId, chatId, t.getId(), true, Instant.now().minusSeconds(5))).getHttpStatus());
        assertNull(service.setMute(otherId, chatId, t.getId(), false, null).mutedUntil());
        verify(topics).setMute(t.getId(), otherId, null);
        assertEquals(403, assertThrows(ApiException.class,
                () -> service.setMute(UUID.randomUUID(), chatId, t.getId(), true, null)).getHttpStatus());
        verifyNoInteractions(publisher);
    }

    @Test
    void feedScopeResolution() {
        ChatTopic t = topic();
        ChatTopic g = ChatTopic.createGeneral(chatId, ownerId);
        when(topics.findById(g.getId())).thenReturn(Optional.of(g));
        assertEquals(MessageRepository.TopicScope.ALL, service.resolveFeed(chat, null).scope());
        assertEquals(MessageRepository.TopicScope.GENERAL, service.resolveFeed(chat, g.getId()).scope());
        var scoped = service.resolveFeed(chat, t.getId());
        assertEquals(MessageRepository.TopicScope.TOPIC, scoped.scope());
        assertEquals(t.getId(), scoped.topicId());
        assertEquals(400, assertThrows(ApiException.class, () -> service.resolveFeed(chat, UUID.randomUUID())).getHttpStatus());
    }
}
