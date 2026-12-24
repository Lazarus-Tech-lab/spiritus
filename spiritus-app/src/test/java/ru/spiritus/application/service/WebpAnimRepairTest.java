package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/** #511: починка «шлейфящих» анимированных WebP. */
public class WebpAnimRepairTest {

    static byte[] le(long v, int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (v >> (8 * i));
        return b;
    }

    static void chunk(ByteArrayOutputStream o, String tag, byte[] payload) {
        o.writeBytes(tag.getBytes());
        o.writeBytes(le(payload.length, 4));
        o.writeBytes(payload);
        if ((payload.length & 1) == 1) o.write(0);
    }

    static byte[] anmf(int x, int y, int w, int h, int flags, int fakeBitstreamLen) {
        ByteArrayOutputStream p = new ByteArrayOutputStream();
        p.writeBytes(le(x / 2, 3));
        p.writeBytes(le(y / 2, 3));
        p.writeBytes(le(w - 1, 3));
        p.writeBytes(le(h - 1, 3));
        p.writeBytes(le(40, 3));
        p.write(flags);
        p.writeBytes(new byte[fakeBitstreamLen]); // нечётная длина — проверка паддинга
        return p.toByteArray();
    }

    /** Фрагмент: каждый кадр = {x,y,w,h,flags}. */
    public static byte[] webp(boolean animFlag, int cw, int ch, int[][] frames) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes("WEBP".getBytes());
        ByteArrayOutputStream vp8x = new ByteArrayOutputStream();
        vp8x.write(animFlag ? 0x12 : 0x10);
        vp8x.writeBytes(new byte[3]);
        vp8x.writeBytes(le(cw - 1, 3));
        vp8x.writeBytes(le(ch - 1, 3));
        chunk(body, "VP8X", vp8x.toByteArray());
        if (animFlag) chunk(body, "ANIM", new byte[6]);
        for (int[] f : frames) chunk(body, "ANMF", anmf(f[0], f[1], f[2], f[3], f[4], 7));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("RIFF".getBytes());
        out.writeBytes(le(body.size(), 4));
        out.writeBytes(body.toByteArray());
        return out.toByteArray();
    }

    /** Смещения флагов кадров (после ANMF: tag4+size4+15). */
    public static int[] flagsOf(byte[] d) {
        java.util.List<Integer> l = new java.util.ArrayList<>();
        int i = 12;
        while (i + 8 <= d.length) {
            long size = (d[i + 4] & 0xFFL) | (d[i + 5] & 0xFFL) << 8 | (d[i + 6] & 0xFFL) << 16 | (d[i + 7] & 0xFFL) << 24;
            if (d[i] == 'A' && d[i + 1] == 'N' && d[i + 2] == 'M' && d[i + 3] == 'F') l.add((int) d[i + 8 + 15] & 0xFF);
            i += 8 + (int) size + (int) (size & 1);
        }
        return l.stream().mapToInt(Integer::intValue).toArray();
    }

    @Test
    void trailingFullFramesGetNoBlend() {
        byte[] src = webp(true, 64, 64, new int[][]{{0, 0, 64, 64, 0}, {0, 0, 64, 64, 0}, {0, 0, 64, 64, 1}});
        byte[] fixed = WebpAnimRepair.repair(src);
        assertNotNull(fixed);
        assertEquals(src.length, fixed.length);
        assertArrayEquals(new int[]{2, 2, 2}, flagsOf(fixed));
        assertNull(WebpAnimRepair.repair(fixed), "повтор — ничего не менять");
    }

    @Test
    void subFramesUntouched() {
        byte[] src = webp(true, 64, 64, new int[][]{{0, 0, 64, 64, 0}, {10, 8, 20, 20, 0}});
        assertNull(WebpAnimRepair.repair(src));
        assertNull(WebpAnimRepair.repair(webp(true, 64, 64, new int[][]{{0, 0, 32, 64, 0}})));
    }

    @Test
    void staticAndGarbageUntouched() {
        assertNull(WebpAnimRepair.repair(webp(false, 64, 64, new int[][]{{0, 0, 64, 64, 0}})));
        assertNull(WebpAnimRepair.repair(null));
        assertNull(WebpAnimRepair.repair(new byte[]{1, 2, 3}));
        assertNull(WebpAnimRepair.repair("RIFFxxxxWEBPVP8 ........................".getBytes()));
    }

    @Test
    void truncatedUntouched() {
        byte[] src = webp(true, 64, 64, new int[][]{{0, 0, 64, 64, 0}, {0, 0, 64, 64, 0}});
        assertNull(WebpAnimRepair.repair(Arrays.copyOf(src, src.length - 5)));
        assertNull(WebpAnimRepair.repair(Arrays.copyOf(src, 25)));
    }
}
