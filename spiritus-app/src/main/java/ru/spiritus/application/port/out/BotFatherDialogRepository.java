package ru.spiritus.application.port.out;

import ru.spiritus.domain.BotFatherDialog;

import java.util.Optional;
import java.util.UUID;

/** #694: состояние диалога с @botfather. */
public interface BotFatherDialogRepository {
    Optional<BotFatherDialog> find(UUID userId);
    void save(BotFatherDialog dialog);
    void clear(UUID userId);
}
