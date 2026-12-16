package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageReactionRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.MessageReaction;
import ru.spiritus.domain.ParticipantRole;
import ru.spiritus.domain.User;
import ru.spiritus.application.exception.ApiException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** #9: реакции — одна на пользователя, замена, снятие, события, сводка. */
@ExtendWith(MockitoExtension.class)
class ReactionServiceTest {
    @Mock MessageRepository messageRepository;
    @Mock ChatRepository chatRepository;
    @Mock MessageReactionRepository reactionRepository;
    @Mock UserRepository userRepository;
    @Mock MessageEventPublisher publisher;

    ReactionService service;
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();
    Message message;

    @BeforeEach
    void setUp() {
        service = new ReactionService(messageRepository, chatRepository, reactionRepository, userRepository, publisher);
        message = Message.create(chatId, bob, "привет");
    }

    private void aliceInChat() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.MEMBER, null, Instant.now(), null)));
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
    }

    @Test
    void reactSavesAndPublishes() {
        aliceInChat();
        when(reactionRepository.find(message.getId(), alice)).thenReturn(Optional.empty());

        service.react(alice, chatId, message.getId(), " 👍 ");

        ArgumentCaptor<MessageReaction> saved = ArgumentCaptor.forClass(MessageReaction.class);
        verify(reactionRepository).save(saved.capture());
        assertEquals("👍", saved.getValue().getEmoji());
        ArgumentCaptor<ChatEvent> ev = ArgumentCaptor.forClass(ChatEvent.class);
        verify(publisher).publishChatEvent(ev.capture());
        assertEquals(ChatEvent.MESSAGE_REACTIONS, ev.getValue().type());
        assertEquals(message.getId(), ev.getValue().messageId());
    }

    @Test
    void sameReactionAgainIsNoOp() {
        aliceInChat();
        when(reactionRepository.find(message.getId(), alice))
                .thenReturn(Optional.of(MessageReaction.create(message.getId(), alice, "👍")));

        service.react(alice, chatId, message.getId(), "👍");

        verify(reactionRepository, never()).save(any());
        verify(publisher, never()).publishChatEvent(any());
    }

    @Test
    void unreactRemovesOwnReaction() {
        aliceInChat();
        when(reactionRepository.find(message.getId(), alice))
                .thenReturn(Optional.of(MessageReaction.create(message.getId(), alice, "🔥")));

        service.unreact(alice, chatId, message.getId());

        verify(reactionRepository).delete(message.getId(), alice);
        verify(publisher).publishChatEvent(any());
    }

    @Test
    void textInsteadOfEmojiIsRejected() {
        aliceInChat();
        ApiException ex = assertThrows(ApiException.class, () -> service.react(alice, chatId, message.getId(), "lol"));
        assertEquals(400, ex.getHttpStatus());
    }

    @Test
    void deletedMessageCannotBeReacted() {
        aliceInChat();
        message.softDelete(Instant.now());
        ApiException ex = assertThrows(ApiException.class, () -> service.react(alice, chatId, message.getId(), "👍"));
        assertEquals(400, ex.getHttpStatus());
    }

    @Test
    void nonParticipantIsForbidden() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> service.react(alice, chatId, message.getId(), "👍"));
        assertEquals(403, ex.getHttpStatus());
    }

    @Test
    void summaryCountsAndMarksMine() {
        UUID m = message.getId();
        UUID carol = UUID.randomUUID();
        Instant t = Instant.parse("2026-12-15T10:00:00Z");
        var list = List.of(
                new MessageReaction(UUID.randomUUID(), m, bob, "❤️", t),
                new MessageReaction(UUID.randomUUID(), m, alice, "👍", t.plusSeconds(1)),
                new MessageReaction(UUID.randomUUID(), m, carol, "👍", t.plusSeconds(2)));
        var out = ReactionService.summarize(list, alice);
        assertEquals(2, out.size());
        assertEquals(new ReactionService.ReactionSummary("👍", 2, true), out.get(0));
        assertEquals(new ReactionService.ReactionSummary("❤️", 1, false), out.get(1));
    }

    @Test
    void reactedUsersReturnsBothWithEmoji() {
        aliceInChat();
        Instant t = Instant.parse("2026-12-15T10:00:00Z");
        User bobUser = new User(bob, "bob", "Боб", "hash", ru.spiritus.domain.SystemRole.USER, null, null, null, t, t);
        User aliceUser = new User(alice, "alice", "Алиса", "hash", ru.spiritus.domain.SystemRole.USER, "key-" + alice, null, null, t, t);
        when(reactionRepository.findByMessageId(message.getId())).thenReturn(List.of(
                new MessageReaction(UUID.randomUUID(), message.getId(), bob, "❤️", t),
                new MessageReaction(UUID.randomUUID(), message.getId(), alice, "👍", t.plusSeconds(5))));
        when(userRepository.findAllById(any())).thenReturn(List.of(bobUser, aliceUser));

        var out = service.reactedUsers(alice, chatId, message.getId());

        assertEquals(2, out.size());
        // свежие сверху: 👍 (позже) — первым
        assertEquals(alice, out.get(0).userId());
        assertEquals("👍", out.get(0).emoji());
        assertEquals("/api/public/avatars/" + alice, out.get(0).avatarUrl());
        assertEquals(bob, out.get(1).userId());
        assertEquals("❤️", out.get(1).emoji());
    }

    @Test
    void reactedUsersSkipsDeletedUser() {
        aliceInChat();
        Instant t = Instant.parse("2026-12-15T10:00:00Z");
        User aliceUser = new User(alice, "alice", "Алиса", "hash", ru.spiritus.domain.SystemRole.USER, null, null, null, t, t);
        when(reactionRepository.findByMessageId(message.getId())).thenReturn(List.of(
                new MessageReaction(UUID.randomUUID(), message.getId(), bob, "❤️", t),
                new MessageReaction(UUID.randomUUID(), message.getId(), alice, "👍", t.plusSeconds(5))));
        when(userRepository.findAllById(any())).thenReturn(List.of(aliceUser)); // bob удалён

        var out = service.reactedUsers(alice, chatId, message.getId());

        assertEquals(1, out.size());
        assertEquals(alice, out.get(0).userId());
    }

    @Test
    void reactedUsersOfDeletedMessageIsEmpty() {
        aliceInChat();
        message.softDelete(Instant.now());

        var out = service.reactedUsers(alice, chatId, message.getId());

        assertEquals(0, out.size());
        verify(reactionRepository, never()).findByMessageId(any());
    }

    @Test
    void reactedUsersNonParticipantIsForbidden() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class,
                () -> service.reactedUsers(alice, chatId, message.getId()));
        assertEquals(403, ex.getHttpStatus());
    }

    @Test
    void reactedUsersForeignMessageIsNotFound() {
        aliceInChat();
        Message foreign = Message.create(UUID.randomUUID(), bob, "из другого чата");
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(foreign));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.reactedUsers(alice, chatId, message.getId()));
        assertEquals(404, ex.getHttpStatus());
    }

    @Test
    void emojiValidation() {
        assertEquals("1️⃣", MessageReaction.normalizeEmoji("1️⃣"));
        assertEquals("🇷🇺", MessageReaction.normalizeEmoji("🇷🇺"));
        assertThrows(IllegalArgumentException.class, () -> MessageReaction.normalizeEmoji(""));
        assertThrows(IllegalArgumentException.class, () -> MessageReaction.normalizeEmoji("a"));
        assertThrows(IllegalArgumentException.class, () -> MessageReaction.normalizeEmoji("#"));
        assertThrows(IllegalArgumentException.class, () -> MessageReaction.normalizeEmoji("👍👍👍👍👍👍👍👍👍"));
    }
}
