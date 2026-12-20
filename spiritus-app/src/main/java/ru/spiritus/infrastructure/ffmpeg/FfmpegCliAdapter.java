package ru.spiritus.infrastructure.ffmpeg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FfmpegPort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** CLI-адаптер FFmpeg: PNG/WebP -> WebP 512x512 с прозрачностью (ресайз/паддинг), таймаут на вызов (#13). */
@Component
public class FfmpegCliAdapter implements FfmpegPort {
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP = {'W', 'E', 'B', 'P'}; // в RIFF-контейнере смещение 8

    private final long timeoutSeconds;

    public FfmpegCliAdapter(@Value("${spiritus.ffmpeg.timeout-seconds:30}") long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public Converted imageToWebp(byte[] imageData) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("spiritus-sticker-");
            // Имя файла — по сигнатуре: ffmpeg выбирает demuxer по содержимому, но подсказка
            // расширением убирает неоднозначность (#13 принимает WebP).
            Path input = dir.resolve(isWebp(imageData) ? "in.webp" : "in.png");
            Path output = dir.resolve("out.webp");
            Files.write(input, imageData);
            Process process = new ProcessBuilder(
                    "ffmpeg", "-y", "-i", input.toString(),
                    "-vf", "scale=512:512:force_original_aspect_ratio=decrease,pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000",
                    // WebP с альфой вместо WebM VP9: плеер Android не рисует альфу VP9,
                    // прозрачный фон стикера отображался чёрным. Качество альфы — дефолт
                    // libwebp (100): явный -alpha_q есть не во всех сборках ffmpeg.
                    "-c:v", "libwebp", "-lossless", "0", "-q:v", "90",
                    "-frames:v", "1", "-an",
                    output.toString())
                    .redirectErrorStream(true)
                    // Вывод обязательно сливать: непрочитанный пайп (~64 КБ) блокирует ffmpeg до таймаута.
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("ffmpeg sticker conversion timed out");
            }
            if (process.exitValue() != 0 || !Files.exists(output)) {
                throw new IllegalStateException("ffmpeg sticker conversion failed with exit code " + process.exitValue());
            }
            return new Converted(Files.readAllBytes(output), "image/webp");
        } catch (IOException e) {
            throw new UncheckedIOException("ffmpeg sticker conversion failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ffmpeg sticker conversion interrupted", e);
        } finally {
            deleteQuietly(dir);
        }
    }

    /** RIFF....WEBP: полная сигнатура WebP (достаточно первых 12 байт). */
    static boolean isWebp(byte[] data) {
        return data != null && data.length >= 12 && matches(data, 0, RIFF) && matches(data, 8, WEBP);
    }

    private static boolean matches(byte[] data, int offset, byte[] signature) {
        for (int i = 0; i < signature.length; i++) {
            if (data[offset + i] != signature[i]) return false;
        }
        return true;
    }

    private void deleteQuietly(Path dir) {
        if (dir == null) return;
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder())
                    .forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
        } catch (IOException ignored) {}
    }
}
