package ru.spiritus.infrastructure.ffmpeg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FfmpegPort;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
            if (webp && animated && convertAnimWebpViaWebpTools(dir, input, output, scalePad)) {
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

    /** Кадр анимированного WebP из {@code webpmux -info}. */
    record WebpFrame(int width, int height, int x, int y, int durationMs, boolean disposeBackground, boolean blend) {}

    /** Описание анимации из {@code webpmux -info}: размер холста и кадры. */
    record WebpAnim(int canvasWidth, int canvasHeight, List<WebpFrame> frames) {}

    private static final int MAX_ANIM_FRAMES = 300;
    private static final int MAX_CANVAS = 2048;
    private static final Pattern CANVAS = Pattern.compile("Canvas size:\\s*(\\d+)\\s*x\\s*(\\d+)");

    /**
     * Анимированный WebP-вход: нативный декодер ffmpeg < 7 анимацию не читает (#499). Утилиты пакета
     * webp: {@code webpmux -info} даёт холст, смещения, длительности, dispose/blend; {@code webpmux -get frame}
     * + {@code dwebp} — сами кадры; холст собирается здесь по правилам WebP, затем ffmpeg кодирует
     * PNG-последовательность (concat). false — утилит нет, вход не разобрался или шаг упал/завис
     * (вызывающий пробует ffmpeg напрямую).
     */
    boolean convertAnimWebpViaWebpTools(Path dir, Path input, Path output, String scalePad)
            throws IOException, InterruptedException {
        Path info = dir.resolve("info.txt");
        if (tryRun(List.of("webpmux", "-info", input.toString()), info) != 0) return false;
        WebpAnim anim = parseWebpmuxInfo(Files.readString(info));
        if (anim == null || anim.frames().isEmpty()
                || anim.canvasWidth() > MAX_CANVAS || anim.canvasHeight() > MAX_CANVAS) {
            return false;
        }
        BufferedImage canvas = new BufferedImage(anim.canvasWidth(), anim.canvasHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        StringBuilder list = new StringBuilder();
        Path lastPng = null;
        try {
            WebpFrame prev = null;
            long totalMs = 0;
            // Общий бюджет на сборку кадров — таймаут одного вызова; не уложились — прямой ffmpeg
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
            for (int i = 0; i < anim.frames().size() && i < MAX_ANIM_FRAMES
                    && totalMs < MAX_ANIM_SECONDS * 1000L; i++) {
                if (System.nanoTime() > deadline) {
                    log.warn("webpmux/dwebp: сборка кадров не уложилась в {} с", timeoutSeconds);
                    return false;
                }
                WebpFrame f = anim.frames().get(i);
                Path fw = dir.resolve(String.format("raw_%04d.webp", i));
                Path fp = dir.resolve(String.format("raw_%04d.png", i));
                if (tryRun(List.of("webpmux", "-get", "frame", String.valueOf(i + 1), input.toString(),
                        "-o", fw.toString()), null) != 0) return false;
                if (tryRun(List.of("dwebp", fw.toString(), "-o", fp.toString()), null) != 0) return false;
                BufferedImage src = ImageIO.read(fp.toFile());
                if (src == null) return false;
                if (prev != null && prev.disposeBackground()) {
                    g.setComposite(AlphaComposite.Clear);
                    g.fillRect(prev.x(), prev.y(), prev.width(), prev.height());
                }
                g.setComposite(f.blend() ? AlphaComposite.SrcOver : AlphaComposite.Src);
                g.drawImage(src, f.x(), f.y(), null);
                Path png = dir.resolve(String.format("f_%04d.png", i));
                ImageIO.write(canvas, "png", png.toFile());
                int ms = f.durationMs() <= 10 ? 100 : f.durationMs(); // как браузеры: 0–10 мс → 100 мс
                totalMs += ms;
                list.append("file '").append(png.toString().replace("'", "'\\''")).append("'\n");
                list.append("duration ").append(ms / 1000.0).append('\n');
                lastPng = png;
                prev = f;
                Files.deleteIfExists(fw);
                Files.deleteIfExists(fp);
            }
        } finally {
            g.dispose();
        }
        if (lastPng == null) return false;
        // concat: последний файл повторяется без duration, иначе его длительность теряется
        list.append("file '").append(lastPng.toString().replace("'", "'\\''")).append("'\n");
        Path listFile = dir.resolve("frames.txt");
        Files.writeString(listFile, list.toString());
        List<String> cmd = new ArrayList<>(buildStickerCommand(listFile, output, scalePad, true, null, true));
        cmd.addAll(cmd.indexOf("-i"), List.of("-f", "concat", "-safe", "0"));
        int exit = tryRun(cmd, null);
        if (exit != 0 || !Files.exists(output)) {
            Files.deleteIfExists(output);
            log.warn("webpmux/dwebp: конвертация кадров не удалась (код {})", exit);
            return false;
        }
        return true;
    }

    /**
     * Разбор {@code webpmux -info}: «Canvas size: W x H» и строки кадров
     * «N: width height alpha x_offset y_offset duration dispose blend image_size compression».
     * null — не анимация или формат не распознан.
     */
    static WebpAnim parseWebpmuxInfo(String out) {
        Matcher m = CANVAS.matcher(out);
        if (!m.find()) return null;
        int cw = Integer.parseInt(m.group(1));
        int ch = Integer.parseInt(m.group(2));
        List<WebpFrame> frames = new ArrayList<>();
        for (String line : out.split("\n")) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 9 || !t[0].matches("\\d+:")) continue;
            try {
                frames.add(new WebpFrame(Integer.parseInt(t[1]), Integer.parseInt(t[2]),
                        Integer.parseInt(t[4]), Integer.parseInt(t[5]), Integer.parseInt(t[6]),
                        t[7].equals("background"), t[8].equals("yes")));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new WebpAnim(cw, ch, frames);
    }

    /**
     * Запуск вспомогательной утилиты: код выхода; -1 — утилиты нет или таймаут (процесс убит).
     * [stdout] — файл для вывода или null (вывод отбрасывается).
     */
    private int tryRun(List<String> cmd, Path stdout) throws InterruptedException {
        try {
            Process process = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .redirectOutput(stdout != null ? ProcessBuilder.Redirect.to(stdout.toFile())
                            : ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                log.warn("{}: таймаут", cmd.get(0));
                return -1;
            }
            return process.exitValue();
        } catch (IOException e) {
            return -1; // утилита не установлена
        }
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
