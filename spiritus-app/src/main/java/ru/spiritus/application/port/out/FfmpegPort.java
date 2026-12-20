package ru.spiritus.application.port.out;

/**
 * Порт FFmpeg (arch_ffmpeg): синхронная конвертация PNG/WebP -> WebP 512x512 с альфой для стикеров (#13).
 * Раньше результат был WebM VP9: Android-плеер не показывает альфу VP9 — прозрачный фон
 * выглядел чёрным, поэтому стикер остаётся картинкой.
 */
public interface FfmpegPort {
    record Converted(byte[] data, String contentType) {}

    Converted imageToWebp(byte[] imageData);
}
