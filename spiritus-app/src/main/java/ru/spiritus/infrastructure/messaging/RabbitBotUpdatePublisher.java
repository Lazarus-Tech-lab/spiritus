package ru.spiritus.infrastructure.messaging;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.BotUpdatePublisher;

/** #690: bot.update.callback_query в exchange spiritus.events (привязка очереди bot-updates: bot.update.#). */
@Component
public class RabbitBotUpdatePublisher implements BotUpdatePublisher {
    private final RabbitTemplate rabbitTemplate;

    public RabbitBotUpdatePublisher(RabbitTemplate rabbitTemplate) { this.rabbitTemplate = rabbitTemplate; }

    @Override
    public void publishCallbackQuery(CallbackQuery update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "callback_query", update);
    }

    @Override
    public void publishMessage(MessageUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "message", update);
    }

    @Override
    public void publishChannelPost(MessageUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "channel_post", update);
    }

    @Override
    public void publishMyChatMember(ChatMemberUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "my_chat_member", update);
    }

    @Override
    public void publishChatMember(ChatMemberUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "chat_member", update);
    }

    @Override
    public void publishEditedMessage(MessageUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "edited_message", update);
    }

    @Override
    public void publishEditedChannelPost(MessageUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "edited_channel_post", update);
    }

    @Override
    public void publishMessageReaction(ReactionUpdate update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "message_reaction", update);
    }

    @Override
    public void publishInlineQuery(InlineQuery update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "inline_query", update);
    }

    @Override
    public void publishChosenInlineResult(ChosenInlineResult update) {
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.BOT_UPDATE_PREFIX + "chosen_inline_result", update);
    }
}
