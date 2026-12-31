package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ответы бота -> существующие очереди spiritus-app (через default exchange, ключ = имя очереди). Формы записей
 * совпадают 1:1 с {@code BotCallbackAnswerListener.AnswerMessage} / {@code BotInlineAnswerListener.AnswerMessage}.
 */
@Component
public class AnswerPublisher {
    /** {callbackId, text, showAlert, url}. */
    public record CallbackAnswer(UUID callbackId, String text, boolean showAlert, String url) {}

    /** {queryId, results, cacheTime, isPersonal, nextOffset, switchPm}. */
    public record InlineAnswer(UUID queryId, List<JsonNode> results, Integer cacheTime, Boolean isPersonal,
                               String nextOffset, JsonNode switchPm) {}

    private final RabbitTemplate rabbit;

    public AnswerPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    public void callback(CallbackAnswer a) {
        send(RabbitConfig.BOT_CALLBACK_ANSWERS_QUEUE, a);
    }

    public void inline(InlineAnswer a) {
        send(RabbitConfig.BOT_INLINE_ANSWERS_QUEUE, a);
    }

    private void send(String queue, Object body) {
        try {
            rabbit.convertAndSend(queue, body);
        } catch (AmqpException e) {
            throw new BotApiException(500, "Internal Server Error: message broker unavailable");
        }
    }

    /**
     * Telegram InlineQueryResult -> внутренний формат app. article: input_message_content.message_text -> message.text,
     * reply_markup -> message.replyMarkup. Остальные типы: snake_case ключи -> camelCase (attachment_id -> attachmentId,
     * sticker_id -> stickerId, thumb_attachment_id, reply_markup -> replyMarkup); внешних URL в Spiritus нет.
     */
    static List<JsonNode> convertResults(JsonNode results) {
        List<JsonNode> out = new ArrayList<>();
        if (results == null || !results.isArray()) return out;
        for (JsonNode r : results) {
            if (r.isObject()) out.add(convertResult((ObjectNode) r));
        }
        return out;
    }

    private static JsonNode convertResult(ObjectNode r) {
        ObjectNode o = r.objectNode();
        boolean article = "article".equals(r.path("type").asText());
        for (Iterator<Map.Entry<String, JsonNode>> it = r.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> f = it.next();
            String key = f.getKey();
            if (article && (key.equals("input_message_content") || key.equals("reply_markup"))) continue;
            o.set(camel(key), f.getValue());
        }
        if (article) {
            ObjectNode msg = o.putObject("message");
            JsonNode content = r.path("input_message_content");
            if (content.path("message_text").isTextual()) msg.put("text", content.get("message_text").asText());
            if (r.path("reply_markup").isObject()) msg.set("replyMarkup", r.get("reply_markup"));
        }
        return o;
    }

    static String camel(String snake) {
        if (snake.indexOf('_') < 0) return snake;
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : snake.toCharArray()) {
            if (c == '_') up = true;
            else {
                sb.append(up ? Character.toUpperCase(c) : c);
                up = false;
            }
        }
        return sb.toString();
    }

    /** switch_pm_text/switch_pm_parameter или button{text,start_parameter} -> {text, startParameter}; иначе null. */
    static JsonNode switchPm(com.fasterxml.jackson.databind.ObjectMapper json, Params p) {
        String text = p.text("switch_pm_text");
        String param = p.text("switch_pm_parameter");
        JsonNode button = p.node("button");
        if (button != null && button.isObject() && button.path("start_parameter").isTextual()) {
            text = button.path("text").asText(null);
            param = button.get("start_parameter").asText();
        }
        if (text == null || param == null) return null;
        ObjectNode n = json.createObjectNode();
        n.put("text", text);
        n.put("startParameter", param);
        return n;
    }
}
