package ru.spiritus.media.port.out;

import java.io.InputStream;
import java.nio.file.Path;

public interface FileStoragePort {
    void put(String storageKey, InputStream input, long sizeBytes);
    InputStream get(String storageKey);
    /** #313: путь к файлу в хранилище — чтобы ffmpeg читал оригинал на месте, без копирования в память. */
    Path path(String storageKey);
    void delete(String storageKey);
}
