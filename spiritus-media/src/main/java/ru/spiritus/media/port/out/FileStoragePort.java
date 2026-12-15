package ru.spiritus.media.port.out;

import java.io.InputStream;

public interface FileStoragePort {
    void put(String storageKey, InputStream input, long sizeBytes);
    InputStream get(String storageKey);
    void delete(String storageKey);
}
