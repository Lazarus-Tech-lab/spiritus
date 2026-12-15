package ru.spiritus.media;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Опциональный медиа-воркер (ffmpeg): пережимка IMAGE/AUDIO/VIDEO по приоритетам и нагрузке CPU. */
@SpringBootApplication
public class SpiritusMediaApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpiritusMediaApplication.class, args);
    }
}
