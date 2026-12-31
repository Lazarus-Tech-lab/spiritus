package ru.spiritus.application.port.out;

import java.util.Optional;

/** #691: офлайн-определение места по IP. Нет базы / приватный адрес / не найден — пусто. */
public interface GeoIpPort {
    record Place(String city, String country) {}

    Optional<Place> lookup(String ip);
}
