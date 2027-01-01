package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ReleaseNoteDeliveryRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.User;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * #697: заметки «Что нового» от @spiritus. Клиент сообщает версию; шлём одним сообщением склейку всех пропущенных
 * версий из каталога (последняя доставленная, текущая], от новой к старой. Без истории — только заметки текущей версии.
 * Отписанным версии учитываются как доставленные, но не шлются. Ошибка отправки основной сценарий не роняет.
 */
@Service
public class ReleaseNotesService {
    private static final Logger log = LoggerFactory.getLogger(ReleaseNotesService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    public static final String OPTOUT_DATA = "rn:optout";
    public static final Set<String> PLATFORMS = Set.of("android", "web");

    private final ReleaseNotesCatalog catalog;
    private final ReleaseNoteDeliveryRepository deliveries;
    private final UserRepository users;
    private final SystemNotifier notifier;

    public ReleaseNotesService(ReleaseNotesCatalog catalog, ReleaseNoteDeliveryRepository deliveries,
                               UserRepository users, SystemNotifier notifier) {
        this.catalog = catalog;
        this.deliveries = deliveries;
        this.users = users;
        this.notifier = notifier;
    }

    /** Версии каталога, которые нужно доставить (по возрастанию). */
    List<String> pending(Set<String> delivered, String current) {
        String last = delivered.stream().max(ReleaseNotesCatalog.ORDER).orElse(null);
        List<String> out = new ArrayList<>();
        for (String v : catalog.versions()) {
            if (delivered.contains(v)) continue;
            if (ReleaseNotesCatalog.compare(v, current) > 0) continue;
            if (last == null ? ReleaseNotesCatalog.compare(v, current) != 0 : ReleaseNotesCatalog.compare(v, last) <= 0) continue;
            out.add(v);
        }
        return out;
    }

    /** Принять отчёт клиента о версии; ничего не бросает, кроме ошибок валидации. */
    public void reportVersion(UUID userId, String platform, String version) {
        if (platform == null || !PLATFORMS.contains(platform)) throw ApiException.validation("platform");
        if (version == null || !ReleaseNotesCatalog.VERSION.matcher(version).matches()) throw ApiException.validation("version");
        try {
            // веб после деплоя всегда свежий: текущей считаем новейшую версию каталога, присланная только валидируется
            String current = "web".equals(platform) ? catalog.latest().orElse(null) : version;
            if (current == null) return;
            // выбор и запись версий — в одной транзакции под блокировкой строки пользователя (без гонки платформ)
            List<String> todo = deliveries.claim(userId, platform, delivered -> pending(delivered, current), Instant.now());
            if (todo.isEmpty()) return;
            User user = users.findById(userId).orElse(null);
            if (user == null || user.isReleaseNotesOptout()) return;
            try {
                notifier.send(userId, compose(todo), optoutMarkup());
            } catch (RuntimeException e) {
                deliveries.deleteAll(userId, platform, todo); // не доставили — повторим при следующем отчёте
                log.warn("не удалось отправить «Что нового» user={}: {}", userId, e.toString());
            }
        } catch (RuntimeException e) {
            if (e instanceof ApiException) throw e;
            log.warn("ошибка обработки версии клиента user={}: {}", userId, e.toString());
        }
    }

    String compose(List<String> ascending) {
        String newest = ascending.get(ascending.size() - 1);
        StringBuilder sb = new StringBuilder("Что нового в ").append(newest);
        boolean several = ascending.size() > 1;
        for (int i = ascending.size() - 1; i >= 0; i--) {
            String v = ascending.get(i);
            sb.append("\n\n");
            if (several) sb.append("Версия ").append(v).append('\n');
            sb.append(catalog.text(v).orElse(""));
        }
        return sb.toString();
    }

    /**
     * #733: заметки для диалога обновления — склейка версий каталога (from, to], от новой к старой.
     * Формат как в сообщении @spiritus, без заголовка. Нет заметок — null.
     */
    public String notesBetween(String from, String to) {
        if (from == null || !ReleaseNotesCatalog.VERSION.matcher(from).matches()) throw ApiException.validation("from");
        if (to == null || !ReleaseNotesCatalog.VERSION.matcher(to).matches()) throw ApiException.validation("to");
        List<String> range = new ArrayList<>();
        for (String v : catalog.versions()) {
            if (ReleaseNotesCatalog.compare(v, from) > 0 && ReleaseNotesCatalog.compare(v, to) <= 0) range.add(v);
        }
        if (range.isEmpty()) return null;
        String text = compose(range);
        return text.substring(text.indexOf("\n\n") + 2);
    }

    static String optoutMarkup() {
        ObjectNode root = JSON.createObjectNode();
        root.putArray("inline_keyboard").addArray().addObject()
                .put("text", "Не присылать «Что нового»").put("callback_data", OPTOUT_DATA);
        return root.toString();
    }

    public boolean isOptOut(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("user")).isReleaseNotesOptout();
    }

    public boolean setOptOut(UUID userId, boolean optOut) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        if (u.isReleaseNotesOptout() != optOut) users.save(u.withReleaseNotesOptout(optOut));
        return optOut;
    }
}
