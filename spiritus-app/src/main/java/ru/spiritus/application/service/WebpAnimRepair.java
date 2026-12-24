package ru.spiritus.application.service;

/**
 * #511: починка «шлейфящих» анимированных WebP (ffmpeg -c:v libwebp: каждый кадр ANMF полный, blend поверх предыдущего).
 * Достаточно выставить в каждом ANMF бит «do not blend» (бит 1) и dispose=none (бит 0). Без перекодирования.
 * Чистая функция, без исключений на битых данных.
 */
public final class WebpAnimRepair {
    private WebpAnimRepair() {}

    /** @return новые байты с no-blend у всех кадров или null, если чинить нечего / файл не подходит. */
    public static byte[] repair(byte[] in) {
        try {
            return doRepair(in);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[] doRepair(byte[] d) {
        if (d == null || d.length < 12 + 8 + 10) return null;
        if (!tag(d, 0, "RIFF") || !tag(d, 8, "WEBP")) return null;
        long riffEnd = Math.min(d.length, 8L + u32(d, 4));
        long i = 12;
        boolean animated = false;
        long canvasW = -1;
        long canvasH = -1;
        int frames = 0;
        boolean anyBlend = false;
        java.util.List<Integer> flagOffsets = new java.util.ArrayList<>();
        while (i + 8 <= riffEnd) {
            long size = u32(d, (int) i + 4);
            long payload = i + 8;
            if (payload + size > d.length) return null; // обрезан
            if (tag(d, (int) i, "VP8X")) {
                if (size < 10) return null;
                animated = (d[(int) payload] & 0x02) != 0;
                canvasW = u24(d, (int) payload + 4) + 1;
                canvasH = u24(d, (int) payload + 7) + 1;
            } else if (tag(d, (int) i, "ANMF")) {
                if (size < 16 || canvasW < 0) return null;
                int p = (int) payload;
                long x = u24(d, p) * 2L;
                long y = u24(d, p + 3) * 2L;
                long w = u24(d, p + 6) + 1;
                long h = u24(d, p + 9) + 1;
                if (x != 0 || y != 0 || w != canvasW || h != canvasH) return null; // суб-кадры — не трогаем
                int flagsAt = p + 15;
                if ((d[flagsAt] & 0x02) == 0) anyBlend = true;
                flagOffsets.add(flagsAt);
                frames++;
            }
            i = payload + size + (size & 1);
        }
        if (!animated || frames == 0 || !anyBlend) return null;
        byte[] out = d.clone();
        for (int off : flagOffsets) out[off] = (byte) ((out[off] | 0x02) & ~0x01);
        return out;
    }

    private static boolean tag(byte[] d, int at, String t) {
        for (int k = 0; k < 4; k++) if (d[at + k] != (byte) t.charAt(k)) return false;
        return true;
    }

    private static long u32(byte[] d, int at) {
        return (d[at] & 0xFFL) | (d[at + 1] & 0xFFL) << 8 | (d[at + 2] & 0xFFL) << 16 | (d[at + 3] & 0xFFL) << 24;
    }

    private static long u24(byte[] d, int at) {
        return (d[at] & 0xFFL) | (d[at + 1] & 0xFFL) << 8 | (d[at + 2] & 0xFFL) << 16;
    }
}
