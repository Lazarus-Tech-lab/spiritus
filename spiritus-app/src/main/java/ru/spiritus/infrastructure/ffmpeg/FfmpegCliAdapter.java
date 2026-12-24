package ru.spiritus.infrastructure.ffmpeg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FfmpegPort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * CLI-адаптер FFmpeg: PNG/WebP/GIF -> WebP 512x512 с прозрачностью (ресайз/паддинг), таймаут на вызов (#13).
 * Анимированный вход (GIF, animated WebP) даёт анимированный WebP: все кадры, бесконечный
 * цикл (`-loop 0`), длительность и fps ограничены — конвертация синхронная, длинный клип
 * не должен упереться в таймаут.
 */
@Component
public class FfmpegCliAdapter implements FfmpegPort {
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP = {'W', 'E', 'B', 'P'}; // в RIFF-контейнере смещение 8
    private static final byte[] EBML = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};
    private static final byte[] GIF87 = {'G', 'I', 'F', '8', '7', 'a'};
    private static final byte[] GIF89 = {'G', 'I', 'F', '8', '9', 'a'};
    private static final byte[] VP8X = {'V', 'P', '8', 'X'};
    private static String scalePad(int size) {
        return "scale=" + size + ":" + size + ":force_original_aspect_ratio=decrease,pad=" + size + ":" + size
                + ":(ow-iw)/2:(oh-ih)/2:color=0x00000000";
    }
    /** Потолки анимации: 6 с и 15 fps — при таймауте 30 с запас по времени конвертации есть. */
    private static final int MAX_ANIM_SECONDS = 6;
    private static final int MAX_ANIM_FPS = 15;

    private final long timeoutSeconds;

    public FfmpegCliAdapter(@Value("${spiritus.ffmpeg.timeout-seconds:30}") long timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    @Override
    public Converted imageToWebp(byte[] imageData, int size) {
        final String scalePad = scalePad(size);
        Path dir = null;
        try {
            dir = Files.createTempDirectory("spiritus-sticker-");
            // Имя файла — по сигнатуре: ffmpeg выбирает demuxer по содержимому, но подсказка
            // расширением убирает неоднозначность (#13 принимает WebP, GIF).
            boolean webp = isWebp(imageData);
            boolean gif = isGif(imageData);
            boolean webm = isWebm(imageData);
            boolean animated = gif || webm || (webp && isAnimatedWebp(imageData));
            Path input = dir.resolve(webp ? "in.webp" : gif ? "in.gif" : webm ? "in.webm" : "in.png");
            Path output = dir.resolve("out.webp");
            Files.write(input, imageData);
            if (webm) {
                // Видеостикеры (Telegram и др.) — VP9 с альфой: штатный декодер ffmpeg альфу теряет,
                // нужен libvpx-vp9. VP8 этим декодером не читается — повтор со штатным.
                int exit = runSticker(buildStickerCommand(input, output, scalePad, true, "libvpx-vp9"));
                if (exit != 0 || !Files.exists(output)) {
                    Files.deleteIfExists(output);
                    exit = runSticker(buildStickerCommand(input, output, scalePad, true, null));
                }
                if (exit != 0 || !Files.exists(output)) {
                    throw new IllegalStateException("ffmpeg webm sticker conversion failed with exit code " + exit);
                }
                return new Converted(Files.readAllBytes(output), "image/webp");
            }
            List<String> cmd = new ArrayList<>();
            cmd.add("ffmpeg");
            cmd.add("-y");
            cmd.add("-i");
            cmd.add(input.toString());
            cmd.add("-vf");
            cmd.add(scalePad);
            // WebP с альфой вместо WebM VP9: плеер Android не рисует альфу VP9,
            // прозрачный фон стикера отображался чёрным. Качество альфы — дефолт
            // libwebp (100): явный -alpha_q есть не во всех сборках ffmpeg.
            cmd.add("-c:v");
            cmd.add("libwebp");
            cmd.add("-lossless");
            cmd.add("0");
            cmd.add("-q:v");
            cmd.add("90");
            if (animated) {
                cmd.add("-loop");
                cmd.add("0"); // бесконечное повторение (0 в ANIM-чанке WebP)
                cmd.add("-t");
                cmd.add(String.valueOf(MAX_ANIM_SECONDS));
                cmd.add("-r");
                cmd.add(String.valueOf(MAX_ANIM_FPS));
            } else {
                cmd.add("-frames:v");
                cmd.add("1");
            }
            cmd.add("-an");
            cmd.add(output.toString());
            Process process = new ProcessBuilder(cmd)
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

    /** Команда конвертации анимированного стикера в WebP; [decoder] — явный декодер входа или null. */
    private List<String> buildStickerCommand(Path input, Path output, String scalePad, boolean animated, String decoder) {
        List<String> cmd = new ArrayList<>(List.of("ffmpeg", "-y"));
        if (decoder != null) {
            cmd.add("-c:v");
            cmd.add(decoder);
        }
        cmd.addAll(List.of("-i", input.toString(), "-vf", scalePad,
                "-c:v", "libwebp", "-lossless", "0", "-q:v", "90"));
        if (animated) {
            cmd.addAll(List.of("-loop", "0", "-t", String.valueOf(MAX_ANIM_SECONDS), "-r", String.valueOf(MAX_ANIM_FPS)));
        } else {
            cmd.addAll(List.of("-frames:v", "1"));
        }
        cmd.add("-an");
        cmd.add(output.toString());
        return cmd;
    }

    /** Запуск ffmpeg с таймаутом; код выхода. */
    private int runSticker(List<String> cmd) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("ffmpeg sticker conversion timed out");
        }
        return process.exitValue();
    }

    /** WebM/Matroska: сигнатура EBML 1A 45 DF A3. */
    static boolean isWebm(byte[] data) {
        return data != null && data.length >= 4 && matches(data, 0, EBML);
    }

    /** RIFF....WEBP: полная сигнатура WebP (достаточно первых 12 байт). */
    static boolean isWebp(byte[] data) {
        return data != null && data.length >= 12 && matches(data, 0, RIFF) && matches(data, 8, WEBP);
    }

    /** GIF87a / GIF89a. */
    static boolean isGif(byte[] data) {
        return data != null && (matches(data, 0, GIF87) || matches(data, 0, GIF89));
    }

    /**
     * Анимированный WebP: расширенный формат VP8X, флаг Animation (бит 1) в байте флагов
     * (payload чанка VP8X начинается со смещения 20 от начала файла).
     */
    static boolean isAnimatedWebp(byte[] data) {
        if (!isWebp(data) || data.length < 21) return false;
        if (!matches(data, 12, VP8X)) return false;
        return (data[20] & 0x02) != 0;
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
