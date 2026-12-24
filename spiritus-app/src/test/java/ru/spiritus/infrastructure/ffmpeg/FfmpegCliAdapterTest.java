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
            // Вход-анимацию должен уметь прочитать anim_dump либо сам ffmpeg (новые версии)
            boolean animDump = run(List.of("anim_dump", "-version"), null).length > 0
                    || run(List.of("anim_dump", "-h"), null).length > 0;
            boolean ffmpegDecodes = run(List.of("ffmpeg", "-v", "error", "-i", src.toString(),
                    "-f", "rawvideo", "-pix_fmt", "rgba", "-"), null).length > 64 * 64 * 4 * 2;
            assumeTrue(animDump || ffmpegDecodes, "нет декодера анимированного WebP");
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
