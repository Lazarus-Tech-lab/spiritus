package ru.spiritus.media.infrastructure.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.media.port.out.FileStoragePort;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@Component
public class LocalFileStorage implements FileStoragePort {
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
            if (!Files.exists(target)) throw new IllegalStateException("stored file is missing");
            return Files.newInputStream(target);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read file", e);
        }
    }

    @Override
    public Path path(String storageKey) {
        Path target = resolveSafe(storageKey);
        if (!Files.exists(target)) throw new IllegalStateException("stored file is missing");
        return target;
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
        if (!resolved.startsWith(baseDir)) throw new IllegalArgumentException("invalid storage key");
        return resolved;
    }
}
