package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import org.mockito.ArgumentCaptor;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MessageServiceTest {
    @Mock MessageRepository messageRepository;
    @Mock ChatRepository chatRepository;
    @Mock AttachmentService attachmentService;
    @Mock MessageEventPublisher publisher;
    @Mock AttachmentRepository attachmentRepository;
    @Mock UserRepository userRepository;
    @Mock StickerPackService stickerPackService;
    @Mock FileStorage fileStorage;
    @Mock ru.spiritus.application.port.out.MessageMentionRepository mentionRepository;
    @Mock ru.spiritus.application.port.out.PostCommentReadRepository postCommentReadRepository;

    MessageService service;
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new MessageService(messageRepository, chatRepository, attachmentService, attachmentRepository, publisher, userRepository, stickerPackService, fileStorage, mentionRepository, postCommentReadRepository);
        // #313: пакетный поиск по никам — через одиночные заглушки ниже
        org.mockito.Mockito.lenient().when(userRepository.findByUsernamesIgnoreCase(any())).thenCallRealMethod();
    }

    private ChatParticipant participant(UUID userId) {
        return new ChatParticipant(UUID.randomUUID(), chatId, userId, ParticipantRole.MEMBER, null, Instant.now(), null);
    }

    @Test
    void nonParticipantGetsForbidden() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(bob, chatId, "hi", List.of(), null, null, null));
        assertEquals("err_forbidden", ex.getCode());
        assertEquals(403, ex.getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void replyTargetsAreLoadedInOneQueryAndFilteredByChat() {
        UUID otherChat = UUID.randomUUID();
        Message sameChatTarget = Message.create(chatId, bob, "target");
        Message foreignTarget = Message.create(otherChat, bob, "foreign");
        Message r1 = Message.create(chatId, alice, "r1", null, sameChatTarget.getId());
        Message r2 = Message.create(chatId, alice, "r2", null, foreignTarget.getId());
        when(messageRepository.findAllById(any())).thenReturn(List.of(sameChatTarget, foreignTarget));

        var targets = service.findReplyTargets(List.of(r1, r2));

        assertEquals(java.util.Set.of(sameChatTarget.getId()), targets.keySet());
        verify(messageRepository, times(1)).findAllById(any());
        verify(messageRepository, never()).findById(any());
    }

    @Test
    void tooLongBodyIsRejected() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        String tooLong = "a".repeat(MessageService.MAX_BODY_LENGTH + 1);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(alice, chatId, tooLong, List.of(), null, null, null));
        assertEquals("err_validation", ex.getCode());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void sendSavesClaimsAndPublishesAfterCommitHook() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice), participant(bob)));
        UUID attachmentId = UUID.randomUUID();

        Message sent = service.sendMessage(alice, chatId, "  hello  ", List.of(attachmentId), null, null, null);
        assertEquals("hello", sent.getBody());
        verify(attachmentService).claimForMessage(eq(alice), eq(sent.getId()), eq(List.of(attachmentId)));
        verify(publisher).publishMessageCreated(sent);
        // #48: дополнительно — message.created по chat-events для других устройств автора.
        ChatEvent e = publishedEvent();
        assertEquals(ChatEvent.MESSAGE_CREATED, e.type());
        assertEquals(chatId, e.chatId());
        assertEquals(alice, e.actorId());
        assertEquals(sent.getId(), e.messageId());
        assertEquals(sent.getCreatedAt(), e.at());
    }

    // --- #25: упоминания ---

    private ru.spiritus.domain.User userById(UUID id, String username) {
        return new ru.spiritus.domain.User(id, username, username, "hash", ru.spiritus.domain.SystemRole.USER,
                null, null, null, Instant.now(), Instant.now());
    }

    @Test
    void sendResolvesMentionsToParticipantsExceptSender() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.GROUP, "team", false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice), participant(bob)));
        when(userRepository.findByUsernameIgnoreCase("bob")).thenReturn(Optional.of(userById(bob, "bob")));
        when(userRepository.findByUsernameIgnoreCase("alice")).thenReturn(Optional.of(userById(alice, "alice")));
        when(userRepository.findByUsernameIgnoreCase("stranger")).thenReturn(Optional.of(userById(UUID.randomUUID(), "stranger")));

        Message sent = service.sendMessage(alice, chatId, "привет @Bob, ты и @alice, и @stranger, и @bob ещё раз",
                List.of(), null, null, null);

        var captor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(mentionRepository).replaceForMessage(eq(sent.getId()), captor.capture(), any());
        assertEquals(java.util.Set.of(bob), new java.util.HashSet<>(captor.getValue()));
    }

    @Test
    void directSendDoesNotRecordMentions() {
        // #27: в 1-на-1 «@ник» — обычный текст: упоминания не записываются, пользователи не резолвятся.
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice), participant(bob)));

        Message sent = service.sendMessage(alice, chatId, "привет @bob", List.of(), null, null, null);

        var captor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(mentionRepository).replaceForMessage(eq(sent.getId()), captor.capture(), any());
        assertTrue(captor.getValue().isEmpty());
        verify(userRepository, never()).findByUsernameIgnoreCase(any());
    }

    @Test
    void secretSendDoesNotParseMentions() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.SECRET, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));

        service.sendMessage(alice, chatId, "@bob ciphertext", List.of(), null, null, "nonce1");

        verify(mentionRepository, never()).replaceForMessage(any(), any(), any());
    }

    @Test
    void secretSendDoesNotScheduleLinkPreview() {
        LinkPreviewService previews = mock(LinkPreviewService.class);
        service.setLinkPreviews(previews);
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.SECRET, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));

        service.sendMessage(alice, chatId, "https://example.com", List.of(), null, null, "nonce1");

        verify(previews, never()).submit(any(), any(), any(), any());
    }

    @Test
    void plainSendSchedulesLinkPreviewWithoutBlocking() {
        LinkPreviewService previews = mock(LinkPreviewService.class);
        service.setLinkPreviews(previews);
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));

        Message sent = service.sendMessage(alice, chatId, "see https://example.com/a", List.of(), null, null, null);

        verify(previews).submit(eq(chatId), eq(sent.getId()), eq(alice), eq("see https://example.com/a"));
        // #575: ленивый touch вместо saveChat на каждое сообщение
        verify(chatRepository).touchChatIfStale(eq(chatId), any());
        verify(chatRepository, never()).saveChat(any());
    }

    @Test
    void editResyncsMentions() {
        Message message = new Message(UUID.randomUUID(), chatId, alice, "было без упоминаний", null, null, null, null, null, null, Instant.now(), null, null);
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.GROUP)));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice), participant(bob)));
        when(userRepository.findByUsernameIgnoreCase("bob")).thenReturn(Optional.of(userById(bob, "bob")));

        service.editOwn(alice, chatId, message.getId(), "теперь @bob");

        var captor = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(mentionRepository).replaceForMessage(eq(message.getId()), captor.capture(), any());
        assertEquals(java.util.Set.of(bob), new java.util.HashSet<>(captor.getValue()));
    }

    @Test
    void editOthersMessageIsForbidden() {
        Message message = new Message(UUID.randomUUID(), chatId, alice, "hi", null, null, null, null, null, null, Instant.now(), null, null);
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.editOwn(bob, chatId, message.getId(), "changed"));
        assertEquals("err_forbidden", ex.getCode());
    }

    @Test
    void secretMessageCannotBeEdited() {
        Message message = new Message(UUID.randomUUID(), chatId, alice, "cipher", null, null, null, null, "nonce", null, Instant.now(), null, null);
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ru.spiritus.domain.ChatType.SECRET, null, false, alice, Instant.now(), Instant.now())));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.editOwn(alice, chatId, message.getId(), "changed"));
        assertEquals("err_validation", ex.getCode());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void markReadAlsoMarksChatNotificationsRead() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(
                new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now())));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(participant(bob)));
        Instant upTo = Instant.now().minusSeconds(5);

        service.markRead(bob, chatId, upTo);

        verify(messageRepository).markNotificationsRead(bob, chatId, upTo);
    }

    // --- #83: отметки прочтения треда комментариев под постом ---

    @Test
    void markCommentsReadSavesMarkerForParticipant() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.CHANNEL)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(participant(bob)));
        Message post = new Message(UUID.randomUUID(), chatId, alice, "post", null, null, null, null, null, null, Instant.now(), null, null);
        when(messageRepository.findById(post.getId())).thenReturn(Optional.of(post));
        Instant at = Instant.now();

        service.markCommentsRead(bob, chatId, post.getId(), at);

        verify(postCommentReadRepository).saveReadAt(bob, post.getId(), at);
    }

    @Test
    void markCommentsReadRejectsNonParticipant() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.CHANNEL)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class,
                () -> service.markCommentsRead(bob, chatId, UUID.randomUUID(), Instant.now()));
        assertEquals("err_forbidden", ex.getCode());
        verify(postCommentReadRepository, never()).saveReadAt(any(), any(), any());
    }

    @Test
    void unreadCommentsByPostIdsMergesMarkedAndUnmarkedPosts() {
        UUID postWithout = UUID.randomUUID();
        UUID postWith = UUID.randomUUID();
        Instant readAt = Instant.now().minusSeconds(60);
        when(postCommentReadRepository.findReadAtBatch(alice, List.of(postWithout, postWith)))
                .thenReturn(java.util.Map.of(postWith, readAt));
        // пост без маркера: непрочитаны все; пост с маркером: только после read_at.
        when(messageRepository.countUnreadCommentsAll(alice, List.of(postWithout)))
                .thenReturn(java.util.Map.of(postWithout, 3L));
        when(messageRepository.countUnreadCommentsAfterRead(alice, List.of(postWith)))
                .thenReturn(java.util.Map.of(postWith, 1L));

        java.util.Map<UUID, Long> result = service.unreadCommentsByPostIds(alice, List.of(postWithout, postWith));

        assertEquals(java.util.Map.of(postWithout, 3L, postWith, 1L), result);
    }

    // --- #4: события чата для реалтайма ---

    private Chat chat(ru.spiritus.domain.ChatType type) {
        // У группы и канала название обязательно (инвариант Chat).
        String title = type == ru.spiritus.domain.ChatType.GROUP || type == ru.spiritus.domain.ChatType.CHANNEL ? "Test" : null;
        return new Chat(chatId, type, title, false, alice, Instant.now(), Instant.now());
    }

    private ChatEvent publishedEvent() {
        ArgumentCaptor<ChatEvent> captor = ArgumentCaptor.forClass(ChatEvent.class);
        verify(publisher).publishChatEvent(captor.capture());
        return captor.getValue();
    }

    private void contactChat(ru.spiritus.domain.ChatType type) {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(type)));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
    }

    /** #586: сообщение-контакт — body перезаписывается на «@ник», contactUserId сохраняется. */
    @Test
    void contactMessageStoresUserIdAndOverwritesBody() {
        contactChat(ru.spiritus.domain.ChatType.DIRECT);
        var carol = ru.spiritus.domain.User.create("carol", "Carol", "x");
        when(userRepository.findById(carol.getId())).thenReturn(Optional.of(carol));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

        Message m = service.sendMessage(alice, chatId, "игнорируется", null, null, null, null, null, null, null, null,
                null, carol.getId());

        assertEquals("@carol", m.getBody());
        assertEquals(carol.getId(), m.getContactUserId());
    }

    @Test
    void contactInSecretChatIsForbidden() {
        contactChat(ru.spiritus.domain.ChatType.SECRET);
        ApiException ex = assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, null, null, null,
                null, "n", null, null, null, null, null, UUID.randomUUID()));
        assertEquals(403, ex.getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void contactWithStickerAttachmentsOrQuoteIsRejected() {
        contactChat(ru.spiritus.domain.ChatType.DIRECT);
        UUID target = UUID.randomUUID();
        assertEquals(400, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, null, null, null,
                UUID.randomUUID(), null, null, null, null, null, null, target)).getHttpStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, null,
                List.of(UUID.randomUUID()), null, null, null, null, null, null, null, null, target)).getHttpStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, null, null, null,
                null, null, null, null, "цитата", 0, null, target)).getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void contactOfUnknownUserIsNotFound() {
        contactChat(ru.spiritus.domain.ChatType.DIRECT);
        UUID ghost = UUID.randomUUID();
        when(userRepository.findById(ghost)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, null, null, null,
                null, null, null, null, null, null, null, ghost)).getHttpStatus());
    }

    @Test
    void contactMessageCannotBeEdited() {
        Message m = Message.createContact(chatId, alice, "@carol", UUID.randomUUID());
        when(messageRepository.findById(m.getId())).thenReturn(Optional.of(m));
        assertEquals(400, assertThrows(ApiException.class, () -> service.editOwn(alice, chatId, m.getId(), "x")).getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void editPublishesMessageUpdated() {
        Message message = new Message(UUID.randomUUID(), chatId, alice, "hi", null, null, null, null, null, null, Instant.now(), null, null);
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.DIRECT)));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

        service.editOwn(alice, chatId, message.getId(), "changed");

        ChatEvent e = publishedEvent();
        assertEquals(ChatEvent.MESSAGE_UPDATED, e.type());
        assertEquals(chatId, e.chatId());
        assertEquals(alice, e.actorId());
        assertEquals(message.getId(), e.messageId());
    }

    @Test
    void deletePublishesMessageDeleted() {
        Message message = new Message(UUID.randomUUID(), chatId, alice, "hi", null, null, null, null, null, null, Instant.now(), null, null);
        when(messageRepository.findById(message.getId())).thenReturn(Optional.of(message));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));

        service.deleteOwn(alice, chatId, message.getId());

        ChatEvent e = publishedEvent();
        assertEquals(ChatEvent.MESSAGE_DELETED, e.type());
        assertEquals(message.getId(), e.messageId());
    }

    @Test
    void markReadPublishesChatReadWithBoundary() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.DIRECT)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(participant(bob)));
        Instant upTo = Instant.now().minusSeconds(5);

        service.markRead(bob, chatId, upTo);

        ChatEvent e = publishedEvent();
        assertEquals(ChatEvent.CHAT_READ, e.type());
        assertEquals(bob, e.actorId());
        assertEquals(upTo, e.at());
    }

    @Test
    void typingPublishesForMember() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.GROUP)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(participant(bob)));

        service.typing(bob, chatId);

        assertEquals(ChatEvent.CHAT_TYPING, publishedEvent().type());
    }

    @Test
    void typingIsIgnoredForChannelSubscriber() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.CHANNEL)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.of(
                new ChatParticipant(UUID.randomUUID(), chatId, bob, ParticipantRole.SUBSCRIBER, null, Instant.now(), null)));

        service.typing(bob, chatId);

        verify(publisher, never()).publishChatEvent(any());
    }

    @Test
    void getMessageRequiresParticipant() {
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat(ru.spiritus.domain.ChatType.DIRECT)));
        when(chatRepository.findParticipant(chatId, bob)).thenReturn(Optional.empty());

        ApiException ex = assertThrows(ApiException.class, () -> service.getMessage(bob, chatId, UUID.randomUUID()));
        assertEquals("err_forbidden", ex.getCode());
    }

    // ---- #8: ответ на сообщение ----

    private void directChatWithAlice() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.DIRECT, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
    }

    @Test
    void replyKeepsTargetId() {
        directChatWithAlice();
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));
        Message target = Message.create(chatId, bob, "вопрос");
        when(messageRepository.findById(target.getId())).thenReturn(Optional.of(target));

        Message sent = service.sendMessage(alice, chatId, "ответ", List.of(), null, null, null, target.getId());
        assertEquals(target.getId(), sent.getReplyToMessageId());
        assertEquals(Optional.of(target), service.findReplyTarget(sent));
    }

    @Test
    void replyToMessageOfAnotherChatIsNotFound() {
        directChatWithAlice();
        Message foreign = Message.create(UUID.randomUUID(), bob, "чужое");
        when(messageRepository.findById(foreign.getId())).thenReturn(Optional.of(foreign));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(alice, chatId, "ответ", List.of(), null, null, null, foreign.getId()));
        assertEquals(404, ex.getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void replyStoresQuoteFragment() {
        directChatWithAlice();
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));
        Message target = Message.create(chatId, bob, "длинный вопрос");
        when(messageRepository.findById(target.getId())).thenReturn(Optional.of(target));

        Message sent = service.sendMessage(alice, chatId, "ответ", List.of(), null, null, null, target.getId(),
                null, "  вопрос ", 7);
        assertEquals("вопрос", sent.getQuoteText());
        assertEquals(7, sent.getQuoteOffset());
    }

    @Test
    void quoteWithoutReplyIsRejected() {
        directChatWithAlice();
        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(alice, chatId, "текст", List.of(), null, null, null, null, null, "цитата", 0));
        assertEquals(400, ex.getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void quoteTooLongOrNegativeOffsetIsRejected() {
        directChatWithAlice();
        Message target = Message.create(chatId, bob, "вопрос");
        when(messageRepository.findById(target.getId())).thenReturn(Optional.of(target));
        String tooLong = "а".repeat(MessageService.MAX_QUOTE_LENGTH + 1);
        assertEquals(400, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, "о", List.of(),
                null, null, null, target.getId(), null, tooLong, 0)).getHttpStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, "о", List.of(),
                null, null, null, target.getId(), null, "в", -1)).getHttpStatus());
    }

    @Test
    void quoteInSecretChatIsRejected() {
        Chat chat = new Chat(chatId, ru.spiritus.domain.ChatType.SECRET, null, false, alice, Instant.now(), Instant.now());
        when(chatRepository.findChatById(chatId)).thenReturn(Optional.of(chat));
        when(chatRepository.findParticipant(chatId, alice)).thenReturn(Optional.of(participant(alice)));
        Message target = Message.create(chatId, bob, "cipher");
        when(messageRepository.findById(target.getId())).thenReturn(Optional.of(target));

        ApiException ex = assertThrows(ApiException.class, () -> service.sendMessage(alice, chatId, "cipher2",
                List.of(), null, null, "nonce1", target.getId(), null, "фрагмент", 0));
        assertEquals(400, ex.getHttpStatus());
        verify(messageRepository, never()).save(any());
    }

    @Test
    void replyToDeletedMessageIsRejected() {
        directChatWithAlice();
        Message target = Message.create(chatId, bob, "было");
        target.softDelete(Instant.now());
        when(messageRepository.findById(target.getId())).thenReturn(Optional.of(target));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(alice, chatId, "ответ", List.of(), null, null, null, target.getId()));
        assertEquals(400, ex.getHttpStatus());
    }

    @Test
    void replyFromChatToCommentIsRejected() {
        directChatWithAlice();
        Message comment = Message.create(chatId, bob, "коммент", UUID.randomUUID());
        when(messageRepository.findById(comment.getId())).thenReturn(Optional.of(comment));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.sendMessage(alice, chatId, "ответ", List.of(), null, null, null, comment.getId()));
        assertEquals(400, ex.getHttpStatus());
    }

    // ---- #31: идемпотентность очереди исходящих (B8) ----

    @Test
    void sendWithSameClientNonceReturnsExistingMessageWithoutDuplicate() {
        directChatWithAlice();
        String clientNonce = UUID.randomUUID().toString();
        Message existing = Message.create(chatId, alice, "первый вариант");
        when(messageRepository.findByClientNonce(alice, chatId, clientNonce)).thenReturn(Optional.of(existing));

        Message sent = service.sendMessage(alice, chatId, "дубль после таймаута", List.of(),
                null, null, null, null, clientNonce);

        assertEquals(existing.getId(), sent.getId());
        verify(messageRepository, never()).save(any());
        verify(messageRepository, never()).saveClientNonce(any(), any(), any(), any());
        verify(publisher, never()).publishMessageCreated(any());
        verify(chatRepository, never()).saveChat(any());
    }

    @Test
    void sendPersistsClientNonceForRetry() {
        directChatWithAlice();
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));
        when(messageRepository.findByClientNonce(eq(alice), eq(chatId), any())).thenReturn(Optional.empty());
        String clientNonce = UUID.randomUUID().toString();

        Message sent = service.sendMessage(alice, chatId, "в очередь", List.of(),
                null, null, null, null, clientNonce);

        assertEquals("в очередь", sent.getBody());
        verify(messageRepository).saveClientNonce(alice, chatId, clientNonce, sent.getId());
        verify(publisher).publishMessageCreated(sent);
    }

    @Test
    void sendWithoutClientNonceDoesNotTouchDedup() {
        directChatWithAlice();
        lenient().when(chatRepository.saveChat(any(Chat.class))).thenAnswer(inv -> inv.getArgument(0));
        when(messageRepository.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(chatRepository.findParticipants(chatId)).thenReturn(List.of(participant(alice)));

        service.sendMessage(alice, chatId, "обычная отправка", List.of(), null, null, null);

        verify(messageRepository, never()).findByClientNonce(any(), any(), any());
        verify(messageRepository, never()).saveClientNonce(any(), any(), any(), any());
    }
}
