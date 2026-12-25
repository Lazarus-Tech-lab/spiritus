package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.InviteLinkRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.InviteLink;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** #30: права, превью, вступление и 410 для ссылок-приглашений. */
@ExtendWith(MockitoExtension.class)
class InviteLinkServiceTest {
    @Mock ChatRepository chatRepository;
    @Mock InviteLinkRepository linkRepository;
    @Mock MessageEventPublisher publisher;
    @Mock ChatService chatService;
    @Mock ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository;

    InviteLinkService service;
    UUID owner = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new InviteLinkService(chatRepository, linkRepository, publisher, chatService, chatInviteRepository);
    }

    private Chat chat(ChatType type) {
        return new Chat(chatId, type, "t", false, owner, Instant.now(), Instant.now());
    }

    private void participant(UUID userId, ParticipantRole role) {
        when(chatRepository.findParticipant(chatId, userId)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, userId, role, null, Instant.now(), null)));
    }

    @Test
    void createRequiresOwner() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.GROUP)));
        participant(user, ParticipantRole.MEMBER);
        ApiException e = assertThrows(ApiException.class, () -> service.create(user, chatId, null, null));
        assertEquals(403, e.getHttpStatus());
    }

    @Test
    void createRejectsDirect() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.DIRECT)));
        ApiException e = assertThrows(ApiException.class, () -> service.create(owner, chatId, null, null));
        assertEquals(400, e.getHttpStatus());
    }

    @Test
    void createByOwnerSaves() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.CHANNEL)));
        participant(owner, ParticipantRole.OWNER);
        when(linkRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        InviteLink l = service.create(owner, chatId, null, 5);
        assertEquals(5, l.getUsageLimit());
        assertEquals(chatId, l.getChatId());
    }

    @Test
    void createRejectsBadLimit() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.GROUP)));
        participant(owner, ParticipantRole.OWNER);
        assertEquals(400, assertThrows(ApiException.class, () -> service.create(owner, chatId, null, 0)).getHttpStatus());
    }

    @Test
    void previewUnknownTokenIs404() {
        when(linkRepository.findByToken("x")).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ApiException.class, () -> service.preview(user, "x")).getHttpStatus());
    }

    @Test
    void previewShowsCountAndMembership() {
        InviteLink l = InviteLink.create(chatId, owner, null, null, Instant.now());
        when(linkRepository.findByToken(l.getToken())).thenReturn(Optional.of(l));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.GROUP)));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(
                new ChatParticipant(UUID.randomUUID(), chatId, owner, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipant(chatId, user)).thenReturn(Optional.empty());
        var p = service.preview(user, l.getToken());
        assertEquals(1, p.participantsCount());
        assertFalse(p.alreadyMember());
    }

    @Test
    void joinAddsSubscriberToChannel() {
        InviteLink l = InviteLink.create(chatId, owner, null, null, Instant.now());
        when(linkRepository.findByToken(l.getToken())).thenReturn(Optional.of(l));
        when(chatRepository.findParticipant(chatId, user)).thenReturn(Optional.empty());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.CHANNEL)));
        when(linkRepository.tryConsume(eq(l.getId()), any())).thenReturn(true);
        service.join(user, l.getToken());
        verify(chatRepository).saveParticipant(argThat(p -> p.getRole() == ParticipantRole.SUBSCRIBER && p.getUserId().equals(user)));
        verify(publisher).publishChatEvent(any());
    }

    @Test
    void joinTakesRoleFromPendingInviteAndAcceptsIt() {
        InviteLink l = InviteLink.create(chatId, owner, null, 1, Instant.now());
        when(linkRepository.findByToken(l.getToken())).thenReturn(Optional.of(l));
        when(chatRepository.findParticipant(chatId, user)).thenReturn(Optional.empty());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.CHANNEL)));
        when(linkRepository.tryConsume(eq(l.getId()), any())).thenReturn(true);
        var invite = ru.spiritus.domain.ChatInvite.create(chatId, user, owner, ParticipantRole.ADMIN);
        when(chatInviteRepository.findByChatIdAndUserId(chatId, user)).thenReturn(Optional.of(invite));
        service.join(user, l.getToken());
        verify(chatRepository).saveParticipant(argThat(p -> p.getRole() == ParticipantRole.ADMIN));
        verify(chatInviteRepository).save(argThat(i -> i.getStatus() == ru.spiritus.domain.InviteStatus.ACCEPTED));
    }

    @Test
    void joinWhenConsumeFailsIs410() {
        InviteLink l = InviteLink.create(chatId, owner, null, 1, Instant.now());
        when(linkRepository.findByToken(l.getToken())).thenReturn(Optional.of(l));
        when(chatRepository.findParticipant(chatId, user)).thenReturn(Optional.empty());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ChatType.GROUP)));
        when(linkRepository.tryConsume(eq(l.getId()), any())).thenReturn(false);
        assertEquals(410, assertThrows(ApiException.class, () -> service.join(user, l.getToken())).getHttpStatus());
        verify(chatRepository, never()).saveParticipant(any());
    }

    @Test
    void joinRevokedIs410AndExistingMemberIsIdempotent() {
        InviteLink revoked = new InviteLink(UUID.randomUUID(), chatId, "tok", owner, null, null, 0,
                Instant.now(), Instant.now().minusSeconds(10));
        when(linkRepository.findByToken("tok")).thenReturn(Optional.of(revoked));
        when(chatRepository.findParticipant(chatId, user)).thenReturn(Optional.empty());
        assertEquals(410, assertThrows(ApiException.class, () -> service.join(user, "tok")).getHttpStatus());

        participant(owner, ParticipantRole.OWNER);
        service.join(owner, "tok");
        verify(linkRepository, never()).tryConsume(any(), any());
        verify(chatService).getChat(owner, chatId);
    }
}
