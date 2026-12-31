package ru.spiritus.infrastructure.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import ru.spiritus.application.service.InlineService;

import java.util.List;
import java.util.UUID;

/** #700: ответы ботов на inline-запросы (очередь bot-inline-answers) завершают ожидание в {@link InlineService}. */
@Component
public class BotInlineAnswerListener {
    /**
     * Тело сообщения очереди: {@code {queryId, results, cacheTime, isPersonal, nextOffset, switchPm}}.
     * results — внутренний формат (медиа как attachmentId/thumbAttachmentId бота, sticker — stickerId).
     */
    public record AnswerMessage(UUID queryId, List<JsonNode> results, Integer cacheTime, Boolean isPersonal,
                                String nextOffset, JsonNode switchPm) {}

    private final InlineService inline;

    public BotInlineAnswerListener(InlineService inline) { this.inline = inline; }

    @RabbitListener(queues = RabbitConfig.BOT_INLINE_ANSWERS_QUEUE)
    public void onAnswer(AnswerMessage m) {
        inline.complete(m.queryId(), new InlineService.RawAnswer(m.results(), m.cacheTime(),
                Boolean.TRUE.equals(m.isPersonal()), m.nextOffset(), m.switchPm()));
    }
}
