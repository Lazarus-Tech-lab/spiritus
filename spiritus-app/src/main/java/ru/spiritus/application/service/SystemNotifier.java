package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import ru.spiritus.application.event.AllSessionsRevoked;
import ru.spiritus.application.event.NewSessionCreated;
import ru.spiritus.application.event.PasswordChanged;
import ru.spiritus.application.event.UserWroteToSystem;
import ru.spiritus.application.port.out.GeoIpPort;
import ru.spiritus.application.port.out.SystemHelpReplyRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.SystemAccount;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * #691: сообщения от системного аккаунта @spiritus. Чат создаётся лениво при первой отправке;
 * дальше всё идёт обычным {@link MessageService} (push, SSE, счётчики). Ошибка уведомления на основной сценарий не влияет.
 */
@Service
public class SystemNotifier {
    private static final Logger log = LoggerFactory.getLogger(SystemNotifier.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    static final String HELP_TEXT = "Я служебный аккаунт Spiritus: сообщаю о новых входах в ваш аккаунт и важных "
            + "новостях сервиса. Отвечать мне не нужно.";

    private final ChatService chatService;
    private final MessageService messageService;
    private final GeoIpPort geoIp;
    private final SystemHelpReplyRepository helpReplies;
    private final ZoneId zone;
    private final boolean loginNoticeEnabled;

    public SystemNotifier(ChatService chatService, MessageService messageService, GeoIpPort geoIp,
                          SystemHelpReplyRepository helpReplies,
                          @Value("${spiritus.system.zone:Europe/Moscow}") String zone,
                          @Value("${spiritus.system.login-notice.enabled:true}") boolean loginNoticeEnabled) {
        this.chatService = chatService;
        this.messageService = messageService;
        this.geoIp = geoIp;
        this.helpReplies = helpReplies;
        this.zone = ZoneId.of(zone);
        this.loginNoticeEnabled = loginNoticeEnabled;
    }

    /** Отправить пользователю сообщение от @spiritus (replyMarkup — JSON inline-клавиатуры или null). */
    @Transactional
    public Message send(UUID userId, String text, String replyMarkup) {
        UUID chatId = chatService.createDirectChat(SystemAccount.ID, userId).chat().getId();
        return messageService.sendSystemMessage(chatId, text, replyMarkup);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onNewSession(NewSessionCreated e) {
        if (!loginNoticeEnabled) return;
        try {
            send(e.userId(), loginText(e), loginMarkup(e.sessionId()));
        } catch (RuntimeException ex) {
            log.warn("не удалось отправить уведомление о входе user={}: {}", e.userId(), ex.toString());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onAllSessionsRevoked(AllSessionsRevoked e) {
        try {
            send(e.userId(), "Выполнен выход на всех устройствах.", null);
        } catch (RuntimeException ex) {
            log.warn("не удалось отправить уведомление о выходе user={}: {}", e.userId(), ex.toString());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPasswordChanged(PasswordChanged e) {
        passwordChanged(e.userId());
    }

    /** Уведомление о смене пароля (#691 п. 4, #704). */
    public void passwordChanged(UUID userId) {
        try {
            send(userId, "Пароль вашего аккаунта был изменён. Если это были не вы, завершите все сеансы.", null);
        } catch (RuntimeException ex) {
            log.warn("не удалось отправить уведомление о смене пароля user={}: {}", userId, ex.toString());
        }
    }

    /** Пользователь написал в чат с @spiritus: справка, не чаще раза в сутки. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onUserWrote(UserWroteToSystem e) {
        if (!SystemAccount.ID.equals(e.systemUserId())) return; // #694: чат с @botfather ведёт BotFatherService
        try {
            Instant now = Instant.now();
            if (helpReplies.tryAcquire(e.userId(), now, now.minus(Duration.ofDays(1)))) {
                messageService.sendSystemMessage(e.chatId(), HELP_TEXT, null);
            }
        } catch (RuntimeException ex) {
            log.warn("не удалось отправить справку user={}: {}", e.userId(), ex.toString());
        }
    }

    String loginText(NewSessionCreated e) {
        String device = firstNonBlank(e.deviceName(), e.userAgent(), "неизвестное устройство");
        StringBuilder sb = new StringBuilder("Новый вход в аккаунт\nУстройство: ").append(device);
        if (e.ipAddress() != null && !e.ipAddress().isBlank()) sb.append("\nIP: ").append(e.ipAddress());
        geoIp.lookup(e.ipAddress()).ifPresent(p -> {
            String place = p.city() == null ? p.country() : p.country() == null ? p.city() : p.city() + ", " + p.country();
            sb.append("\nМесто: ").append(place);
        });
        sb.append("\nВремя: ").append(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(e.at().atZone(zone)))
                .append(" (").append(zone.getId()).append(")");
        sb.append("\n\nЕсли это были не вы, завершите этот сеанс.");
        return sb.toString();
    }

    static String loginMarkup(UUID sessionId) {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode row = root.putArray("inline_keyboard").addArray();
        row.addObject().put("text", "Это я").put("callback_data", "ok:" + sessionId);
        row.addObject().put("text", "Завершить этот сеанс").put("callback_data", "revoke:" + sessionId);
        return root.toString();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return "";
    }
}
