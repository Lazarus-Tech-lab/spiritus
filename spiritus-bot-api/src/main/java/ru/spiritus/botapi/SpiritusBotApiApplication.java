package ru.spiritus.botapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** #695: Telegram-совместимый Bot API (getUpdates, answerCallbackQuery, ...) поверх общей БД и RabbitMQ. */
@SpringBootApplication
@EnableScheduling
public class SpiritusBotApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpiritusBotApiApplication.class, args);
    }
}
