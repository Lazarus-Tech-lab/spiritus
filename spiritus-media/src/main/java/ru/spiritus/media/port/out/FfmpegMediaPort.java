package ru.spiritus.media.port.out;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Порт FFmpeg медиа-воркера: пережимка картинки/аудио/видео в оптимизированные варианты.
 * #313: вход и выход — файлы на диске (без byte[] в памяти); результат нужно закрыть (удаляет временный файл).
 */
public interface FfmpegMediaPort {
    /** Результат пережимки: временный файл на диске. {@link #close()} удаляет файл и его временный каталог. */
    record Processed(Path file, long sizeBytes, String contentType, String extension) implements AutoCloseable {
        @Override
        public void close() {
            try {
                Files.deleteIfExists(file);
                Path dir = file.getParent();
                if (dir != null) Files.deleteIfExists(dir);
            } catch (IOException ignored) {
                // временный файл — best effort
            }
        }
    }

    Processed processImage(Path input);
    /** #84: миниатюра изображения (~320 px) для превью в ленте. */
    Processed processImageThumb(Path input);
    Processed processAudio(Path input);
    Processed processVideo(Path input);
}
