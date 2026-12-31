package ru.spiritus.infrastructure.persistence.adapter;

import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * #690: выдача числовых id из последовательностей {@code users_tg_num_seq}/{@code chats_tg_num_seq}.
 * В Postgres они создаются миграцией (CREATE ... IF NOT EXISTS здесь — no-op); в тестах на H2 без Flyway — создаются тут.
 */
@Component
public class TgNumSequences {
    private final JdbcTemplate jdbc;

    public TgNumSequences(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @PostConstruct
    void ensureSequences() {
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS users_tg_num_seq START WITH 1");
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS chats_tg_num_seq START WITH 1");
    }

    public long nextUserNum() { return next("users_tg_num_seq"); }

    public long nextChatNum() { return next("chats_tg_num_seq"); }

    private long next(String seq) {
        Long v = jdbc.queryForObject("select nextval('" + seq + "')", Long.class);
        return v == null ? 0 : v;
    }
}
