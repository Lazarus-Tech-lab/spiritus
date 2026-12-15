package ru.spiritus.application.port.out;

import java.io.InputStream;

/** Порт FileStorage (arch_fs): put/get/delete по storageKey. */
public interface FileStorage {
    void put(String storageKey, InputStream input, long sizeBytes);
    InputStream get(String storageKey);
    void delete(String storageKey);
}
