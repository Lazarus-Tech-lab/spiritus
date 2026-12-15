package ru.spiritus.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Отдельный процесс: NotificationWorker + NotificationService + EventStreamService (SSE). */
@SpringBootApplication
@EnableScheduling
public class SpiritusNotificationApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpiritusNotificationApplication.class, args);
    }
}
