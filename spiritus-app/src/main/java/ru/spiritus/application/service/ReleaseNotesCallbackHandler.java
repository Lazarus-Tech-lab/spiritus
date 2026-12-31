package ru.spiritus.application.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.User;

import java.util.UUID;

/** #697: кнопка «Не присылать „Что нового“» (callback_data {@code rn:optout}) под заметками от @spiritus. */
@Component
public class ReleaseNotesCallbackHandler implements SystemCallbackHandler {
    private final ReleaseNotesService releaseNotes;
    private final MessageService messageService;

    public ReleaseNotesCallbackHandler(ReleaseNotesService releaseNotes, MessageService messageService) {
        this.releaseNotes = releaseNotes;
        this.messageService = messageService;
    }

    @Override
    public boolean supports(User systemUser, Message message) {
        String m = message.getReplyMarkup();
        return SystemAccount.ID.equals(systemUser.getId()) && m != null && m.contains("\"" + ReleaseNotesService.OPTOUT_DATA + "\"");
    }

    @Override
    @Transactional
    public BotCallbackService.Answer handle(UUID fromUserId, User systemUser, Message message, String data,
                                            UUID currentSessionId) {
        if (!ReleaseNotesService.OPTOUT_DATA.equals(data)) return BotCallbackService.Answer.EMPTY;
        releaseNotes.setOptOut(fromUserId, true);
        messageService.editSystemMessage(message.getChatId(), message.getId(),
                message.getBody() == null ? "" : message.getBody(), null);
        return new BotCallbackService.Answer("Больше не пришлю", false, null);
    }
}
