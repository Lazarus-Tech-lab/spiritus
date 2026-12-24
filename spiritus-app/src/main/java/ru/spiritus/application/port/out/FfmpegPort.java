package ru.spiritus.application.port.out;

/**
 * Порт FFmpeg (arch_ffmpeg): синхронная конвертация PNG/WebP/GIF -> WebP 512x512 с альфой для стикеров (#13).
 * Раньше результат был WebM VP9: Android-плеер не показывает альфу VP9 — прозрачный фон
 * выглядел чёрным, поэтому стикер остаётся картинкой. Анимированный вход (GIF, animated WebP)
 * сохраняет анимацию — на выходе анимированный WebP (бесконечное повторение).
 */
public interface FfmpegPort {
    record Converted(byte[] data, String contentType) {}

    /** Квадрат size x size: 512 для стикеров, 160 для смайликов (#481). */
    Converted imageToWebp(byte[] imageData, int size);

    default Converted imageToWebp(byte[] imageData) {
        return imageToWebp(imageData, 512);
    }
}
