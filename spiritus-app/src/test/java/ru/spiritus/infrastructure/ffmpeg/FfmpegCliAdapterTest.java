package ru.spiritus.infrastructure.ffmpeg;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Анимированный WebP не должен «шлейфить» (#499): кодирование через libwebp_anim. */
class FfmpegCliAdapterTest {

    @Test
    void animatedCommandUsesAnimEncoderAndKeepsLimits() {
        List<String> cmd = FfmpegCliAdapter.buildStickerCommand(
                Path.of("in.webp"), Path.of("out.webp"), "scale=512:512", true, null, true);
        assertTrue(cmd.contains("libwebp_anim"));
        assertEquals("0", cmd.get(cmd.indexOf("-loop") + 1));
        assertEquals("6", cmd.get(cmd.indexOf("-t") + 1));
        assertEquals("15", cmd.get(cmd.indexOf("-r") + 1));
    }

    @Test
    void staticCommandUsesPlainLibwebp() {
        List<String> cmd = FfmpegCliAdapter.buildStickerCommand(
                Path.of("in.png"), Path.of("out.webp"), "scale=512:512", false, null, true);
        assertTrue(cmd.contains("libwebp"));
        assertFalse(cmd.contains("libwebp_anim"));
        assertTrue(cmd.contains("-frames:v"));
    }

    @Test
    void parsesWebpmuxInfo() {
        String out = """
                Canvas size: 64 x 48
                Features present: animation transparency
                Background color : 0xFFFFFFFF  Loop Count : 0
                Number of frames: 2
                No.: width height alpha x_offset y_offset duration   dispose blend image_size  compression
                  1:    64    48    yes        0        0      100       none   yes        420    lossless
                  2:     8     8    yes       40       20       50 background    no         60       lossy
                """;
        FfmpegCliAdapter.WebpAnim anim = FfmpegCliAdapter.parseWebpmuxInfo(out);
        assertEquals(64, anim.canvasWidth());
        assertEquals(48, anim.canvasHeight());
        assertEquals(2, anim.frames().size());
        assertEquals(new FfmpegCliAdapter.WebpFrame(64, 48, 0, 0, 100, false, true), anim.frames().get(0));
        assertEquals(new FfmpegCliAdapter.WebpFrame(8, 8, 40, 20, 50, true, false), anim.frames().get(1));
        assertEquals(null, FfmpegCliAdapter.parseWebpmuxInfo("Failed to create mux object"));
    }

    /** Путь через webpmux+dwebp проверяется явно — даже там, где ffmpeg сам читает анимированный WebP. */
    @Test
    void webpToolsPathProducesAnimationWithoutTrail() throws Exception {
        assumeTrue(run(List.of("ffmpeg", "-hide_banner", "-h", "encoder=libwebp_anim"), null).length > 100);
        assumeTrue(run(List.of("webpmux", "-version"), null).length > 0
                && run(List.of("dwebp", "-version"), null).length > 0, "нет пакета webp");
        Path dir = Files.createTempDirectory("spiritus-webptools-test-");
        try {
            Path src = dir.resolve("src.webp");
            run(List.of("ffmpeg", "-y", "-f", "lavfi", "-i",
                    "color=c=black@0.0:s=64x64:r=10:d=1,format=rgba[bg];color=c=red:s=8x8:r=10:d=1[fg];"
                            + "[bg][fg]overlay=x=t*40:y=20:format=auto", "-c:v", "libwebp_anim", "-loop", "0",
                    src.toString()), null);
            assumeTrue(Files.exists(src));
            Path work = Files.createDirectory(dir.resolve("work"));
            Path out = work.resolve("out.webp");
            assertTrue(new FfmpegCliAdapter(30).convertAnimWebpViaWebpTools(work, src, out,
                    "scale=64:64:force_original_aspect_ratio=decrease,pad=64:64:(ow-iw)/2:(oh-ih)/2:color=0x00000000"),
                    "путь webpmux+dwebp не сработал");
            byte[] raw = run(List.of("ffmpeg", "-v", "error", "-i", out.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-"), null);
            int frameSize = 64 * 64 * 4;
            int frames = raw.length / frameSize;
            // Собранные на Java кадры (dispose/blend) проверяются напрямую — работает и на ffmpeg < 7
            List<Path> composed;
            try (var s = Files.list(work)) {
                composed = s.filter(p -> p.getFileName().toString().matches("f_\\d+\\.png")).sorted().toList();
            }
            assertTrue(composed.size() > 1, "ожидались кадры");
            int firstComposed = opaque(javax.imageio.ImageIO.read(composed.get(0).toFile()));
            assertTrue(firstComposed > 0, "пустой первый кадр");
            for (int f = 1; f < composed.size(); f++) {
                assertTrue(opaque(javax.imageio.ImageIO.read(composed.get(f).toFile())) <= firstComposed + 8,
                        "собранный кадр " + f + " шлейфит");
            }
            Path info = work.resolve("res-info.txt");
            new ProcessBuilder("webpmux", "-info", out.toString()).redirectErrorStream(true)
                    .redirectOutput(info.toFile()).start().waitFor(60, TimeUnit.SECONDS);
            FfmpegCliAdapter.WebpAnim res = FfmpegCliAdapter.parseWebpmuxInfo(Files.readString(info));
            assertTrue(res != null && res.frames().size() > 1, "ожидалась анимация");
            // ffmpeg < 7 результат-анимацию сам не декодирует — тогда проверка шлейфа пропускается
            if (frames > 1) {
                int first = opaque(raw, 0);
                for (int f = 1; f < frames; f++) {
                    assertTrue(opaque(raw, f * frameSize) <= first + 8, "кадр " + f + " шлейфит");
                }
            }
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @Test
    void movingObjectDoesNotLeaveTrail() throws Exception {
        assumeTrue(run(List.of("ffmpeg", "-hide_banner", "-h", "encoder=libwebp_anim"), null).length > 100);
        Path dir = Files.createTempDirectory("spiritus-anim-test-");
        try {
            Path src = dir.resolve("src.webp");
            run(List.of("ffmpeg", "-y", "-f", "lavfi", "-i",
                    "color=c=black@0.0:s=64x64:r=10:d=1,format=rgba[bg];color=c=red:s=8x8:r=10:d=1[fg];"
                            + "[bg][fg]overlay=x=t*40:y=20:format=auto", "-c:v", "libwebp_anim", "-loop", "0",
                    src.toString()), null);
            assumeTrue(Files.exists(src));
            // Результат проверяется декодированием ffmpeg — нужен ffmpeg, читающий анимированный WebP (7.1+);
            // путь webpmux+dwebp для старых ffmpeg покрыт webpToolsPathProducesAnimationWithoutTrail
            boolean ffmpegDecodes = run(List.of("ffmpeg", "-v", "error", "-i", src.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-"), null).length > 64 * 64 * 4 * 2;
            assumeTrue(ffmpegDecodes, "ffmpeg не декодирует анимированный WebP");
            byte[] out = new FfmpegCliAdapter(30).imageToWebp(Files.readAllBytes(src), 64).data();
            Path res = dir.resolve("res.webp");
            Files.write(res, out);
            byte[] raw = run(List.of("ffmpeg", "-v", "error", "-i", res.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-"), null);
            int frameSize = 64 * 64 * 4;
            int frames = raw.length / frameSize;
            assertTrue(frames > 1, "ожидалась анимация");
            int first = opaque(raw, 0);
            for (int f = 1; f < frames; f++) {
                assertTrue(opaque(raw, f * frameSize) <= first + 8, "кадр " + f + " шлейфит");
            }
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @Test
    void transparentGifInputHasNoTrail() throws Exception {
        assumeTrue(run(List.of("ffmpeg", "-hide_banner", "-h", "encoder=libwebp_anim"), null).length > 100);
        Path dir = Files.createTempDirectory("spiritus-gif-test-");
        try {
            Path src = dir.resolve("src.gif");
            run(List.of("ffmpeg", "-y", "-f", "lavfi", "-i",
                    "color=c=black@0.0:s=64x64:r=10:d=1,format=rgba[bg];color=c=red:s=8x8:r=10:d=1[fg];"
                            + "[bg][fg]overlay=x=t*40:y=20:format=auto", src.toString()), null);
            assumeTrue(Files.exists(src));
            byte[] out = new FfmpegCliAdapter(30).imageToWebp(Files.readAllBytes(src), 64).data();
            Path res = dir.resolve("res.webp");
            Files.write(res, out);
            byte[] raw = run(List.of("ffmpeg", "-v", "error", "-i", res.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-"), null);
            int frameSize = 64 * 64 * 4;
            int frames = raw.length / frameSize;
            if (frames <= 1) {
                // ffmpeg < 7 анимированный WebP не декодирует: число кадров — по webpmux, шлейф не проверить
                byte[] info = run(List.of("webpmux", "-info", res.toString()), null);
                assumeTrue(info.length > 0, "нечем прочитать анимированный WebP");
                FfmpegCliAdapter.WebpAnim anim = FfmpegCliAdapter.parseWebpmuxInfo(new String(info));
                assertTrue(anim != null && anim.frames().size() > 1, "ожидалась анимация");
                return;
            }
            int first = opaque(raw, 0);
            for (int f = 1; f < frames; f++) {
                assertTrue(opaque(raw, f * frameSize) <= first + 8, "кадр " + f + " шлейфит");
            }
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static int opaque(java.awt.image.BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 127) n++;
            }
        }
        return n;
    }

    private static int opaque(byte[] raw, int off) {
        int n = 0;
        for (int i = 0; i < 64 * 64; i++) {
            if ((raw[off + i * 4 + 3] & 0xFF) > 127) n++;
        }
        return n;
    }

    private static byte[] run(List<String> cmd, Path dir) throws Exception {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(false)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] out = p.getInputStream().readAllBytes();
            p.waitFor(60, TimeUnit.SECONDS);
            return out;
        } catch (java.io.IOException e) {
            return new byte[0];
        }
    }
}
