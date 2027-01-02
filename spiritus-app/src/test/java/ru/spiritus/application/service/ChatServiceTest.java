package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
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
    @Mock MessageEventPublisher eventPublisher;
    @Mock ru.spiritus.application.port.out.MessageMentionRepository mentionRepository;
    @Mock ru.spiritus.application.port.out.AttachmentRepository attachmentRepository;
    @Mock ru.spiritus.application.port.out.FileStorage fileStorage;

    @Mock ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository;
    @Mock MessageService messageService;

    ChatService service;
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ChatService(chatRepository, userRepository, messageRepository, eventPublisher, mentionRepository, attachmentRepository, fileStorage,
                chatInviteRepository, messageService);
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
        // #27: в 1-на-1 счётчик упоминаний всегда 0, репозиторий не дёргаем.
        assertEquals(0, view.mentionUnreadCount());
        verify(mentionRepository, never()).countUnreadMentions(any(), any(), any());
        verify(chatRepository, never()).saveChat(any());
        // #48: идемпотентное повторное открытие существующего чата события не шлёт.
        verify(eventPublisher, never()).publishChatEvent(any());
    }

    @Test
    void newGroupChatPublishesChatUpdated() {
        UUID chatId = UUID.randomUUID();
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> {
            Chat c = inv.getArgument(0);
            return new Chat(chatId, c.getType(), c.getTitle(), c.isAllowComments(), c.getCreatedBy(), c.getCreatedAt(), c.getUpdatedAt());
        });
        when(chatRepository.findChatById(chatId))
                .thenReturn(Optional.of(new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "team", false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, alice))
                .thenReturn(Optional.of(new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(
                new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null),
                new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.MEMBER, null, Instant.now(), null)));

        // В группе счётчик упоминаний берётся из репозитория (#25).
        when(mentionRepository.countUnreadMentions(eq(chatId), eq(alice), any())).thenReturn(2L);

        var view = service.createGroupChat(alice, "team", List.of(bob));
        assertEquals(2, view.mentionUnreadCount());

        var captor = org.mockito.ArgumentCaptor.forClass(ChatEvent.class);
        verify(eventPublisher).publishChatEvent(captor.capture());
        assertEquals(ChatEvent.CHAT_UPDATED, captor.getValue().type());
        assertEquals(chatId, captor.getValue().chatId());
        assertEquals(alice, captor.getValue().actorId());
    }

    /** #757: массовое добавление не грузит список участников и не делает запрос на каждого. */
    @Test
    void bulkGroupCreateFindsBotAdminsOnce() {
        UUID chatId = UUID.randomUUID();
        UUID carol = UUID.randomUUID();
        UUID dave = UUID.randomUUID();
        UUID botId = UUID.randomUUID();
        var bots = mock(ru.spiritus.application.port.out.BotRepository.class);
        var publisher = mock(ru.spiritus.application.port.out.BotUpdatePublisher.class);
        service.setBotUpdates(bots, publisher);
        lenient().when(bots.isBot(any())).thenReturn(false);
        lenient().when(bots.isBot(botId)).thenReturn(true);
        when(chatRepository.findAdminUserIds(chatId)).thenReturn(List.of(alice, botId));
        when(userRepository.findById(any())).thenAnswer(inv -> Optional.of(user(inv.getArgument(0))));
        when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> {
            Chat c = inv.getArgument(0);
            return new Chat(chatId, c.getType(), c.getTitle(), c.isAllowComments(), c.getCreatedBy(), c.getCreatedAt(), c.getUpdatedAt());
        });
        when(chatRepository.findChatById(chatId))
                .thenReturn(Optional.of(new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "team", false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, alice))
                .thenReturn(Optional.of(new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of());

        service.createGroupChat(alice, "team", List.of(bob, carol, dave));

        verify(chatRepository, times(1)).findAdminUserIds(chatId);
        // findParticipants — только из getChatView, не из публикации chat_member
        verify(chatRepository, times(1)).findParticipants(chatId);
        verify(publisher, times(3)).publishChatMember(any());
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

    @Test
    void listMyChatsLoadsParticipantsAndCountersInBatch() {
        UUID chatId1 = UUID.randomUUID();
        UUID chatId2 = UUID.randomUUID();
        Chat group = new Chat(chatId1, ru.spiritus.domain.ChatType.GROUP, "team", false, alice, Instant.now(), Instant.now());
        Chat direct = new Chat(chatId2, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatsByUserId(eq(alice), isNull(), isNull(), eq(51))).thenReturn(List.of(group, direct));

        var owner = new ChatParticipant(UUID.randomUUID(), chatId1, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        var member = new ChatParticipant(UUID.randomUUID(), chatId1, bob, ParticipantRole.MEMBER, null, Instant.now(), null);
        var directOwner = new ChatParticipant(UUID.randomUUID(), chatId2, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        when(chatRepository.findParticipantsByChatIds(anyCollection())).thenReturn(List.of(owner, member, directOwner));
        when(messageRepository.findLastByChatIds(anyCollection())).thenReturn(java.util.Map.of());
        when(messageRepository.countUnreadByChatIds(eq(alice), anyCollection())).thenReturn(java.util.Map.of(chatId1, 3L));
        when(mentionRepository.countUnreadMentionsByChatIds(eq(alice), anyCollection())).thenReturn(java.util.Map.of(chatId1, 1L));

        var page = service.listMyChats(alice, null, 50);

        assertEquals(2, page.items().size());
        assertEquals(3, page.items().get(0).unreadCount());
        assertEquals(1, page.items().get(0).mentionUnreadCount());
        assertEquals(0, page.items().get(1).unreadCount());
        // #12: батч-запросы по странице, а не по запросу на каждый чат.
        verify(chatRepository, times(1)).findParticipantsByChatIds(anyCollection());
        verify(messageRepository, times(1)).findLastByChatIds(anyCollection());
        verify(messageRepository, times(1)).countUnreadByChatIds(eq(alice), anyCollection());
        verify(mentionRepository, times(1)).countUnreadMentionsByChatIds(eq(alice), anyCollection());
        verify(chatRepository, never()).findParticipants(any());
        verify(messageRepository, never()).findLastByChatId(any());
        verify(messageRepository, never()).countUnread(any(), any(), any());
        verify(mentionRepository, never()).countUnreadMentions(any(), any(), any());
    }

    @Test
    void pinnedChatsLimit() {
        UUID chatId = UUID.randomUUID();
        Chat chat = existingChat(chatId);
        ChatParticipant me = new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(me));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(me));
        when(chatRepository.saveParticipant(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.findPinnedMessage(chatId)).thenReturn(Optional.empty());

        // #254: закреплено уже 10 — 11-й не закрепить, понятный код ошибки.
        when(chatRepository.countPinnedChats(alice)).thenReturn((long) ChatService.MAX_PINNED_CHATS);
        ApiException limit = assertThrows(ApiException.class, () -> service.setChatPinned(alice, chatId, true));
        assertEquals("err_pin_limit", limit.getCode());
        assertFalse(me.isPinned());

        // 9 закреплено — можно.
        when(chatRepository.countPinnedChats(alice)).thenReturn(9L);
        service.setChatPinned(alice, chatId, true);
        assertTrue(me.isPinned());
        Instant pinnedAt = me.getPinnedAt();

        // Повторное закрепление уже закреплённого — не ошибка даже на лимите, порядок не меняется.
        org.mockito.Mockito.lenient().when(chatRepository.countPinnedChats(alice)).thenReturn(12L);
        service.setChatPinned(alice, chatId, true);
        assertEquals(pinnedAt, me.getPinnedAt());

        // Снять закрепление можно всегда.
        service.setChatPinned(alice, chatId, false);
        assertFalse(me.isPinned());
    }

    @Test
    void chatSettingsPinAndClearHistory() {
        UUID chatId = UUID.randomUUID();
        Chat chat = existingChat(chatId);
        ChatParticipant me = new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(me));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(me));
        when(chatRepository.saveParticipant(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.findPinnedMessage(chatId)).thenReturn(Optional.empty());

        // #85: mute до времени + переключатели.
        var view = service.updateNotificationSettings(alice, chatId, Instant.now().plusSeconds(3600), false, true, false, true);
        assertNotNull(view.mine().getMutedUntil());
        assertFalse(view.mine().isNotifyPreview());
        assertFalse(view.mine().isNotifyVibrate());
        // Прошедшее время mute — ошибка валидации.
        ApiException past = assertThrows(ApiException.class, () -> service.updateNotificationSettings(
                alice, chatId, Instant.now().minusSeconds(60), null, null, null, true));
        assertEquals("err_validation", past.getCode());

        // #7: закрепить чат.
        service.setChatPinned(alice, chatId, true);
        assertTrue(me.isPinned());

        // #7: закрепить сообщение.
        ru.spiritus.domain.Message msg = ru.spiritus.domain.Message.create(chatId, alice, "привет");
        when(messageRepository.findById(msg.getId())).thenReturn(Optional.of(msg));
        assertEquals(msg.getId(), service.pinMessage(alice, chatId, msg.getId()).getId());
        verify(messageRepository).pinMessage(eq(chatId), eq(msg.getId()), eq(alice), any(Instant.class));

        // #7: очистить историю.
        service.clearHistory(alice, chatId);
        verify(messageRepository).softDeleteAllInChat(eq(chatId), any(Instant.class));
        verify(messageRepository).deleteNotificationsByChatId(chatId);
    }

    @Test
    void leaveAndDeleteChatRules() {
        UUID chatId = UUID.randomUUID();
        Chat group = new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "g", false, alice, Instant.now(), Instant.now());
        ChatParticipant owner = new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        ChatParticipant member = new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.MEMBER, null, Instant.now(), null);
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(group));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(owner));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(member));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(owner, member));

        // Единственный владелец не может просто выйти.
        ApiException ownerLeave = assertThrows(ApiException.class, () -> service.leaveChat(alice, chatId));
        assertEquals("err_validation", ownerLeave.getCode());

        service.leaveChat(bob, chatId);
        verify(chatRepository).deleteParticipant(chatId, bob);

        // Удалять чат может только владелец.
        ApiException forbidden = assertThrows(ApiException.class, () -> service.deleteChat(bob, chatId));
        assertEquals("err_forbidden", forbidden.getCode());

        service.deleteChat(alice, chatId);
        // #53: приглашения удаляются раньше чата (FK chat_invites.chat_id)
        var order = inOrder(chatInviteRepository, chatRepository);
        order.verify(chatInviteRepository).deleteByChatId(chatId);
        order.verify(chatRepository).deleteChat(chatId);

        // #605: участников в БД к публикации уже нет — получатели chat.updated передаются явно.
        var captor = org.mockito.ArgumentCaptor.forClass(ChatEvent.class);
        verify(eventPublisher, atLeastOnce()).publishChatEvent(captor.capture());
        var updates = captor.getAllValues().stream().filter(e -> ChatEvent.CHAT_UPDATED.equals(e.type())).toList();
        assertEquals(List.of(bob), updates.get(0).recipientIds());
        assertEquals(List.of(alice, bob), updates.get(updates.size() - 1).recipientIds());
    }

    private Chat channelOwnedByAlice(UUID chatId) {
        Chat ch = new Chat(chatId, ru.spiritus.domain.ChatType.CHANNEL, "news", false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(ch));
        lenient().when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        return ch;
    }

    @Test
    void addParticipantWithPosterRoleIs400() {
        UUID chatId = UUID.randomUUID();
        channelOwnedByAlice(chatId);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.addParticipant(alice, chatId, bob, ParticipantRole.POSTER));
        assertEquals(400, ex.getHttpStatus());
        verify(chatInviteRepository, never()).save(any());
    }

    @Test
    void setRolePosterIs400() {
        UUID chatId = UUID.randomUUID();
        channelOwnedByAlice(chatId);
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.SUBSCRIBER, null, Instant.now(), null)));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.setParticipantRole(alice, chatId, bob, ParticipantRole.POSTER));
        assertEquals(400, ex.getHttpStatus());
    }

    @Test
    void addParticipantExistingMemberIs409() {
        UUID chatId = UUID.randomUUID();
        channelOwnedByAlice(chatId);
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.SUBSCRIBER, null, Instant.now(), null)));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.addParticipant(alice, chatId, bob, null));
        assertEquals(409, ex.getHttpStatus());
    }

    @Test
    void addParticipantCreatesInviteAndSendsDirectMessageWithoutParticipant() {
        UUID chatId = UUID.randomUUID();
        UUID dmId = UUID.randomUUID();
        channelOwnedByAlice(chatId);
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.empty());
        when(chatInviteRepository.findByChatIdAndUserId(chatId, bob)).thenReturn(Optional.empty());
        when(chatRepository.findDirectChatIdByPair(alice, bob)).thenReturn(Optional.of(dmId));
        when(chatRepository.findChatById(dmId)).thenReturn(Optional.of(existingChat(dmId)));
        when(chatRepository.findParticipant(dmId, alice)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), dmId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipants(any())).thenReturn(List.of());
        ru.spiritus.domain.Message card = ru.spiritus.domain.Message.create(dmId, alice, "news");
        when(messageService.sendMessage(eq(alice), eq(dmId), any(), any(), any(), any(), any())).thenReturn(card);

        service.addParticipant(alice, chatId, bob, ParticipantRole.ADMIN);

        // #572: адресная карточка — привязка к сообщению, срок; body — только название, без ссылки
        verify(chatInviteRepository).save(argThat(i -> i.getRole() == ParticipantRole.ADMIN && i.getUserId().equals(bob)
                && card.getId().equals(i.getMessageId()) && i.getExpiresAt() != null));
        verify(chatRepository, never()).saveParticipant(any());
        verify(messageService).sendMessage(eq(alice), eq(dmId), eq("news"), any(), any(), any(), any());
    }

    @Test
    void reinviteMovesCardAndRefreshesOldOne() {
        UUID chatId = UUID.randomUUID();
        UUID dmId = UUID.randomUUID();
        channelOwnedByAlice(chatId);
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.empty());
        ru.spiritus.domain.ChatInvite old = ru.spiritus.domain.ChatInvite.create(chatId, bob, alice, ParticipantRole.SUBSCRIBER);
        UUID oldCard = UUID.randomUUID();
        old.attachMessage(oldCard);
        old.reject();
        when(chatInviteRepository.findByChatIdAndUserId(chatId, bob)).thenReturn(Optional.of(old));
        when(chatRepository.findDirectChatIdByPair(alice, bob)).thenReturn(Optional.of(dmId));
        when(chatRepository.findChatById(dmId)).thenReturn(Optional.of(existingChat(dmId)));
        when(chatRepository.findParticipant(dmId, alice)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), dmId, alice, ParticipantRole.OWNER, null, Instant.now(), null)));
        when(chatRepository.findParticipants(any())).thenReturn(List.of());
        ru.spiritus.domain.Message card = ru.spiritus.domain.Message.create(dmId, alice, "news");
        when(messageService.sendMessage(eq(alice), eq(dmId), any(), any(), any(), any(), any())).thenReturn(card);

        service.addParticipant(alice, chatId, bob, null);

        assertEquals(card.getId(), old.getMessageId());
        assertTrue(old.getStatus().isPending());
        verify(eventPublisher).publishChatEvent(argThat(e -> ChatEvent.MESSAGE_UPDATED.equals(e.type())
                && oldCard.equals(e.messageId())));
    }

    @Test
    void posterIdsInCreateChannelBecomeAdmin() {
        when(userRepository.findById(bob)).thenReturn(Optional.of(user(bob)));
        UUID chatId = UUID.randomUUID();
        when(chatRepository.saveChat(any())).thenReturn(new Chat(chatId, ru.spiritus.domain.ChatType.CHANNEL, "c", true, alice, Instant.now(), Instant.now()));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.empty());
        try { service.createChannel(alice, "c", true, null, List.of(bob), null); } catch (RuntimeException ignored) { }
        verify(chatRepository).saveParticipant(argThat(p -> p.getUserId().equals(bob) && p.getRole() == ParticipantRole.ADMIN));
    }

    // ---- #82: описание и аватарка GROUP/CHANNEL ----

    @Test
    void chatProfileDescriptionAndAvatar() {
        UUID chatId = UUID.randomUUID();
        Chat group = new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "g", false, alice, Instant.now(), Instant.now());
        ChatParticipant owner = new ChatParticipant(UUID.randomUUID(), chatId, alice, ParticipantRole.OWNER, null, Instant.now(), null);
        ChatParticipant member = new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.MEMBER, null, Instant.now(), null);
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(group));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(owner));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(member));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(owner, member));
        when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));

        // Описание ставится и шлёт chat.updated.
        var view = service.updateChatProfile(alice, chatId, "  обсуждаем важное  ");
        assertEquals("обсуждаем важное", view.chat().getDescription());
        var captor = org.mockito.ArgumentCaptor.forClass(ChatEvent.class);
        verify(eventPublisher, atLeastOnce()).publishChatEvent(captor.capture());
        assertEquals(ChatEvent.CHAT_UPDATED, captor.getValue().type());

        // Прочим — 403.
        ApiException forbidden = assertThrows(ApiException.class, () -> service.updateChatProfile(bob, chatId, "нет"));
        assertEquals("err_forbidden", forbidden.getCode());

        // Слишком длинное описание — 400.
        ApiException tooLong = assertThrows(ApiException.class,
                () -> service.updateChatProfile(alice, chatId, "x".repeat(256)));
        assertEquals("err_validation", tooLong.getCode());

        // Аватарка: чужой тип — 400, JPEG сохраняется, старый ключ удаляется.
        ApiException wrongType = assertThrows(ApiException.class,
                () -> service.setChatAvatar(alice, chatId, "application/pdf", 100, new java.io.ByteArrayInputStream(new byte[100])));
        assertEquals("err_validation", wrongType.getCode());
        verify(fileStorage, never()).put(anyString(), any(), anyLong());
        when(fileStorage.get(startsWith("chat-avatars/"))).thenReturn(new java.io.ByteArrayInputStream(new byte[10]));
        var withAvatar = service.setChatAvatar(alice, chatId, "image/jpeg", 100, new java.io.ByteArrayInputStream(new byte[100]));
        assertTrue(withAvatar.chat().getAvatarStorageKey().startsWith("chat-avatars/"));

        // Вторая аватарка — старый файл удаляется после сохранения.
        service.setChatAvatar(alice, chatId, "image/png", 50, new java.io.ByteArrayInputStream(new byte[50]));
        verify(fileStorage, times(2)).put(anyString(), any(), anyLong());
        verify(fileStorage).delete(startsWith("chat-avatars/"));

        // Удаление аватарки.
        var cleared = service.deleteChatAvatar(alice, chatId);
        assertNull(cleared.chat().getAvatarStorageKey());
        // Повторное удаление — no-op.
        service.deleteChatAvatar(alice, chatId);

        // Публичная аватарка: есть ключ — отдаём поток, нет — 404.
        service.setChatAvatar(alice, chatId, "image/webp", 50, new java.io.ByteArrayInputStream(new byte[50]));
        var avatar = service.getPublicChatAvatar(chatId);
        assertEquals("image/webp", avatar.contentType());
        service.deleteChatAvatar(alice, chatId);
        ApiException notFound = assertThrows(ApiException.class, () -> service.getPublicChatAvatar(chatId));
        assertEquals("err_not_found", notFound.getCode());
    }

    @Test
    void chatProfileOnlyForGroupAndChannel() {
        // DIRECT: описание и аватарка недоступны — ошибка валидации.
        UUID directId = UUID.randomUUID();
        Chat direct = existingChat(directId);
        when(chatRepository.findChatById(directId)).thenReturn(Optional.of(direct));
        ApiException invalid = assertThrows(ApiException.class, () -> service.updateChatProfile(alice, directId, "описание"));
        assertEquals("err_validation", invalid.getCode());
        ApiException invalidAvatar = assertThrows(ApiException.class,
                () -> service.setChatAvatar(alice, directId, "image/jpeg", 10, new java.io.ByteArrayInputStream(new byte[10])));
        assertEquals("err_validation", invalidAvatar.getCode());
    }

    private User user(UUID id) {
        return new User(id, "u" + id.toString().substring(0, 6), "Name", "hash", ru.spiritus.domain.SystemRole.USER, null, null, null, Instant.now(), Instant.now());
    }
}
