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
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FfmpegCliAdapter.class);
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
            if (webp && animated && convertAnimWebpViaAnimDump(dir, input, output, scalePad)) {
                return new Converted(Files.readAllBytes(output), "image/webp");
            }
            int exit = runSticker(buildStickerCommand(input, output, scalePad, animated, null, true));
            if (animated && (exit != 0 || !Files.exists(output))) {
                // Запасной путь: в сборке ffmpeg нет libwebp_anim — libwebp (кадры могут «шлейфить»).
                log.warn("ffmpeg: libwebp_anim недоступен или упал (код {}), повтор с libwebp", exit);
                Files.deleteIfExists(output);
                exit = runSticker(buildStickerCommand(input, output, scalePad, true, null, false));
            }
            if (exit != 0 || !Files.exists(output)) {
                throw new IllegalStateException("ffmpeg sticker conversion failed with exit code " + exit);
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

    /**
     * Анимированный WebP-вход: нативный декодер ffmpeg < 7 анимацию не читает (#499), поэтому кадры
     * (с учётом dispose/blend) собирает {@code anim_dump} из пакета webp, длительности — {@code webpmux -info};
     * затем ffmpeg кодирует PNG-последовательность. false — инструмента нет или шаг не удался
     * (вызывающий пробует ffmpeg напрямую).
     */
    private boolean convertAnimWebpViaAnimDump(Path dir, Path input, Path output, String scalePad)
            throws IOException, InterruptedException {
        Path frames = dir.resolve("frames");
        Files.createDirectories(frames);
        try {
            if (runSticker(List.of("anim_dump", "-folder", frames.toString(), "-prefix", "f_", "-png",
                    input.toString())) != 0) {
                return false;
            }
        } catch (IOException e) {
            return false; // anim_dump не установлен
        }
        List<Path> pngs;
        try (var s = Files.list(frames)) {
            pngs = s.filter(p -> p.getFileName().toString().endsWith(".png")).sorted().toList();
        }
        if (pngs.isEmpty()) return false;
        List<Integer> durations = frameDurations(input);
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < pngs.size(); i++) {
            int ms = i < durations.size() ? durations.get(i) : 100;
            list.append("file '").append(pngs.get(i).toString().replace("'", "'\\''")).append("'\n");
            list.append("duration ").append(Math.max(ms, 10) / 1000.0).append('\n');
        }
        // concat: последний файл повторяется без duration, иначе его длительность теряется
        list.append("file '").append(pngs.get(pngs.size() - 1).toString().replace("'", "'\\''")).append("'\n");
        Path listFile = dir.resolve("frames.txt");
        Files.writeString(listFile, list.toString());
        List<String> cmd = new ArrayList<>(buildStickerCommand(listFile, output, scalePad, true, null, true));
        int at = cmd.indexOf("-i");
        cmd.addAll(at, List.of("-f", "concat", "-safe", "0"));
        int exit = runSticker(cmd);
        if (exit != 0 || !Files.exists(output)) {
            Files.deleteIfExists(output);
            log.warn("anim_dump: конвертация кадров не удалась (код {})", exit);
            return false;
        }
        return true;
    }

    /** Длительности кадров (мс) из {@code webpmux -info}; пусто, если утилиты нет. */
    private List<Integer> frameDurations(Path webp) throws InterruptedException {
        List<Integer> result = new ArrayList<>();
        try {
            Process p = new ProcessBuilder("webpmux", "-info", webp.toString())
                    .redirectErrorStream(true).start();
            // Таймаут ставим до чтения вывода: зависший webpmux не должен блокировать поток загрузки.
            Process watched = p;
            Thread guard = new Thread(() -> {
                try {
                    if (!watched.waitFor(timeoutSeconds, TimeUnit.SECONDS)) watched.destroyForcibly();
                } catch (InterruptedException ignored) { }
            });
            guard.setDaemon(true);
            guard.start();
            String out = new String(p.getInputStream().readAllBytes());
            p.waitFor();
            for (String line : out.split("\n")) {
                String[] t = line.trim().split("\\s+");
                // «  1:   64   64   yes   0   0   100   none   no-blend ...»
                if (t.length >= 7 && t[0].matches("\\d+:")) {
                    try { result.add(Integer.parseInt(t[6])); } catch (NumberFormatException ignored) { }
                }
            }
        } catch (IOException e) {
            // webpmux нет — ровные 100 мс
        }
        return result;
    }

    /** Команда конвертации анимированного стикера в WebP; [decoder] — явный декодер входа или null. */
    private List<String> buildStickerCommand(Path input, Path output, String scalePad, boolean animated, String decoder) {
        return buildStickerCommand(input, output, scalePad, animated, decoder, true);
    }

    /**
     * Анимация кодируется libwebp_anim (WebPAnimEncoder ставит blend/dispose; обычный libwebp
     * не стирает прошлый кадр — «шлейф», #499). Статика — libwebp.
     */
    static List<String> buildStickerCommand(Path input, Path output, String scalePad, boolean animated,
                                            String decoder, boolean useAnimEncoder) {
        List<String> cmd = new ArrayList<>(List.of("ffmpeg", "-y"));
        if (decoder != null) {
            cmd.add("-c:v");
            cmd.add(decoder);
        }
        String encoder = animated && useAnimEncoder ? "libwebp_anim" : "libwebp";
        cmd.addAll(List.of("-i", input.toString(), "-vf", scalePad,
                "-c:v", encoder, "-lossless", "0", "-q:v", "90"));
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
