package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatCachePort;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ParticipantRole;
import ru.spiritus.domain.User;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {
    @Mock ChatRepository chatRepository;
    @Mock UserRepository userRepository;
    @Mock MessageRepository messageRepository;
    @Mock ChatCachePort chatCachePort;

    ChatService service;
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ChatService(chatRepository, userRepository, messageRepository, chatCachePort);
        lenient().when(messageRepository.findLastByChatId(any())).thenReturn(Optional.empty());
        lenient().when(messageRepository.countUnread(any(), any(), any())).thenReturn(0L);
    }

    private Chat existingChat(UUID id) {
        return new Chat(id, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
    }

    @Test
    void directChatIsIdempotentByPair() {
        UUID chatId = UUID.randomUUID();
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        when(chatRepository.findDirectChatIdByPair(alice, bob)).thenReturn(Optional.of(chatId));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(existingChat(chatId)));
        when(chatRepository.findParticipant(chatId, alice))
                .thenReturn(Optional.of(new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(
                new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null),
                new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.MEMBER, null, Instant.now(), null)));

        var view = service.createDirectChat(alice, bob);
        assertEquals(chatId, view.chat().getId());
        verify(chatRepository, never()).saveChat(any());
    }

    @Test
    void directChatWithSelfIsValidationError() {
        ApiException ex = assertThrows(ApiException.class, () -> service.createDirectChat(alice, alice));
        assertEquals("err_validation", ex.getCode());
    }

    @Test
    void groupChatRequiresTitleAndExistingUsers() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.createGroupChat(alice, " ", List.of(bob)));
        assertEquals("err_validation", ex.getCode());

        when(userRepository.findById(bob)).thenReturn(Optional.empty());
        ApiException ex2 = assertThrows(ApiException.class,
                () -> service.createGroupChat(alice, "team", List.of(bob)));
        assertEquals("err_not_found", ex2.getCode());
    }

    @Test
    void onlyOwnerCanAddParticipant() {
        UUID chatId = UUID.randomUUID();
        Chat group = new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "team", false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(group));
        when(chatRepository.findParticipant(chatId, bob))
                .thenReturn(Optional.of(new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.MEMBER, null, Instant.now(), null)));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.addParticipant(bob, chatId, UUID.randomUUID(), null));
        assertEquals("err_forbidden", ex.getCode());
    }

    private User user(UUID id) {
        return new User(id, "u" + id.toString().substring(0, 6), "Name", "hash", ru.spiritus.domain.SystemRole.USER, null, null, null, Instant.now(), Instant.now());
    }
}
