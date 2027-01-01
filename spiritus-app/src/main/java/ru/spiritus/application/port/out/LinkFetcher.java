package ru.spiritus.application.port.out;

import java.io.IOException;
import java.net.URI;

/**
 * Порт: безопасная загрузка внешней страницы/картинки для превью ссылок (#19).
 * Реализация обязана сама проверять схему (только http/https) и адрес (без приватных сетей), не следовать редиректам.
 */
public interface LinkFetcher {
    /** status; location — заголовок Location (для 3xx); body ограничен maxBytes, truncated — тело было длиннее. */
    record Response(int status, String location, String contentType, byte[] body, boolean truncated) {}

    Response fetch(URI uri, long maxBytes) throws IOException;

    /** #735: то же с общим таймаутом на весь запрос (загрузка файлов ботов по URL); по умолчанию — обычный fetch. */
    default Response fetch(URI uri, long maxBytes, long totalTimeoutMs) throws IOException {
        return fetch(uri, maxBytes);
    }
}
