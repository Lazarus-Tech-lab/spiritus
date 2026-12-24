package ru.spiritus.media.infrastructure.ffmpeg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.media.port.out.FfmpegMediaPort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** CLI-адаптер FFmpeg медиа-воркера: пережимка IMAGE (jpeg), AUDIO (opus/webm), VIDEO (mp4 h264 720p). */
@Component
public class FfmpegCliMediaAdapter implements FfmpegMediaPort {
    private final long timeoutSeconds;

    public FfmpegCliMediaAdapter(@Value("${spiritus.ffmpeg.timeout-seconds:300}") long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public Processed processImage(Path input) {
        // #84: preview ограничен 1280 px, оригинал остаётся отдельным файлом.
        return run(input, "jpg", "image/jpeg", List.of("-vf", "scale='min(1280,iw)':-2", "-q:v", "3"));
    }

    @Override
    public Processed processImageThumb(Path input) {
        return run(input, "jpg", "image/jpeg", List.of("-vf", "scale='min(320,iw)':-2", "-q:v", "5"));
    }

    @Override
    public Processed processAudio(Path input) {
        return run(input, "webm", "audio/webm", List.of("-vn", "-c:a", "libopus", "-b:a", "64k"));
    }

    @Override
    public Processed processVideo(Path input) {
        return run(input, "mp4", "video/mp4", List.of(
                "-vf", "scale=-2:720",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "28",
                "-c:a", "aac", "-b:a", "96k", "-movflags", "+faststart"));
    }

    /** Вход читается ffmpeg прямо с диска, результат остаётся файлом во временном каталоге (его удаляет {@link Processed#close()}). */
    private Processed run(Path in, String extension, String contentType, List<String> ffmpegArgs) {
        Path dir = null;
        boolean ok = false;
        try {
            dir = Files.createTempDirectory("spiritus-media-");
            Path out = dir.resolve("output." + extension);
            List<String> command = new ArrayList<>(List.of("ffmpeg", "-y", "-i", in.toString()));
            command.addAll(ffmpegArgs);
            command.add(out.toString());
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    // Вывод сливаем: непрочитанный пайп блокирует ffmpeg до таймаута.
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("ffmpeg timed out");
            }
            if (process.exitValue() != 0 || !Files.exists(out)) {
                throw new IllegalStateException("ffmpeg failed with exit code " + process.exitValue());
            }
            Processed result = new Processed(out, Files.size(out), contentType, extension);
            ok = true;
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException("ffmpeg failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("ffmpeg interrupted", e);
        } finally {
            if (!ok) deleteQuietly(dir);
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
