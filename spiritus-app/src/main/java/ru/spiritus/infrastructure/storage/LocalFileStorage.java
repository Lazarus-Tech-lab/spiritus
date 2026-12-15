package ru.spiritus.infrastructure.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FileStorage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.io.UncheckedIOException;

/** Локальная реализация FileStorage (dev: ./data/spiritus-files). S3 в схеме — prod-вариант того же порта. */
@Component
public class LocalFileStorage implements FileStorage {
    private final Path baseDir;

    public LocalFileStorage(@Value("${spiritus.storage.local-dir:./data/spiritus-files}") String baseDir) {
        this.baseDir = Path.of(baseDir).toAbsolutePath().normalize();
    }

    @Override
    public void put(String storageKey, InputStream input, long sizeBytes) {
        try {
            Path target = resolveSafe(storageKey);
            Files.createDirectories(target.getParent());
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to store file", e);
        }
    }

    @Override
    public InputStream get(String storageKey) {
        try {
            Path target = resolveSafe(storageKey);
            if (!Files.exists(target)) {
                throw new IllegalStateException("stored file is missing");
            }
            return Files.newInputStream(target);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read file", e);
        }
    }

    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolveSafe(storageKey));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to delete file", e);
        }
    }

    private Path resolveSafe(String storageKey) {
        Path resolved = baseDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new IllegalArgumentException("invalid storage key");
        }
        return resolved;
    }
}
