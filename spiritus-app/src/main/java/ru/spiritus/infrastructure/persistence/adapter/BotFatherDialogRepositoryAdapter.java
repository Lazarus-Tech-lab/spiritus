package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.BotFatherDialogRepository;
import ru.spiritus.domain.BotFatherDialog;
import ru.spiritus.infrastructure.persistence.JpaBotFatherDialogRepository;
import ru.spiritus.infrastructure.persistence.entity.BotFatherDialogJpaEntity;

import java.util.Optional;
import java.util.UUID;

@Repository
public class BotFatherDialogRepositoryAdapter implements BotFatherDialogRepository {
    private final JpaBotFatherDialogRepository jpa;

    public BotFatherDialogRepositoryAdapter(JpaBotFatherDialogRepository jpa) { this.jpa = jpa; }

    @Override public Optional<BotFatherDialog> find(UUID userId) {
        return jpa.findById(userId).map(e -> new BotFatherDialog(e.getUserId(), e.getState(), e.getBotUserId(),
                e.getData(), e.getUpdatedAt()));
    }
    @Override public void save(BotFatherDialog d) {
        jpa.save(new BotFatherDialogJpaEntity(d.getUserId(), d.getState(), d.getBotUserId(), d.getData(), d.getUpdatedAt()));
    }
    @Override public void clear(UUID userId) {
        if (jpa.existsById(userId)) jpa.deleteById(userId);
    }
}
