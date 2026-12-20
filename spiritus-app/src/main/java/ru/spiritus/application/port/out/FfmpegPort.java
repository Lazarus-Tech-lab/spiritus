package ru.spiritus.application.port.out;

/** Порт FFmpeg (arch_ffmpeg): синхронная конвертация PNG/WebP -> WebM VP9 512x512 для стикеров (#13). */
public interface FfmpegPort {
    record Converted(byte[] data, String contentType) {}

    Converted imageToWebm(byte[] imageData);
}
