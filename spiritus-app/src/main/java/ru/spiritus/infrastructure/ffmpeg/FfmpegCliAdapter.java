package ru.spiritus.infrastructure.ffmpeg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FfmpegPort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** CLI-адаптер FFmpeg: PNG -> WebM VP9 512x512 (ресайз/паддинг), таймаут на вызов. */
@Component
public class FfmpegCliAdapter implements FfmpegPort {
    private final long timeoutSeconds;

    public FfmpegCliAdapter(@Value("${spiritus.ffmpeg.timeout-seconds:30}") long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public Converted pngToWebm(byte[] pngData) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("spiritus-sticker-");
            Path input = dir.resolve("in.png");
            Path output = dir.resolve("out.webm");
            Files.write(input, pngData);
            Process process = new ProcessBuilder(
                    "ffmpeg", "-y", "-i", input.toString(),
                    "-vf", "scale=512:512:force_original_aspect_ratio=decrease,pad=512:512:(ow-iw)/2:(oh-ih)/2:color=0x00000000",
                    "-c:v", "libvpx-vp9", "-pix_fmt", "yuva420p", "-b:v", "0", "-crf", "30", "-an",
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
            return new Converted(Files.readAllBytes(output), "video/webm");
        } catch (IOException e) {
            throw new UncheckedIOException("ffmpeg sticker conversion failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ffmpeg sticker conversion interrupted", e);
        } finally {
            deleteQuietly(dir);
        }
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
