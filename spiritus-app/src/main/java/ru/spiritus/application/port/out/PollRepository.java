package ru.spiritus.application.port.out;

import ru.spiritus.domain.Poll;
import ru.spiritus.domain.PollOption;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** #327: опросы, варианты и голоса. Методы по коллекциям — для батча на страницу ленты. */
public interface PollRepository {
    Poll save(Poll poll);
    void saveOptions(List<PollOption> options);
    PollOption saveOption(PollOption option);
    Optional<Poll> findByMessageId(UUID messageId);
    List<Poll> findByMessageIds(Collection<UUID> messageIds);
    List<PollOption> options(Collection<UUID> pollIds);
    /** Голоса по варианту. */
    Map<UUID, Long> voteCounts(Collection<UUID> pollIds);
    /** Число проголосовавших по опросу. */
    Map<UUID, Long> voterCounts(Collection<UUID> pollIds);
    /** Мои голоса (id вариантов). */
    Set<UUID> myVotes(Collection<UUID> pollIds, UUID userId);
    void replaceVotes(UUID pollId, UUID userId, Collection<UUID> optionIds);
    /** Пары (вариант, пользователь) — для открытых опросов. */
    List<UUID[]> votes(UUID pollId);
}
