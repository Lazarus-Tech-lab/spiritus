package ru.spiritus;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SpiritusApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpiritusApplication.class, args);
    }
}
