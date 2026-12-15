package ru.spiritus.application.port.out;

/** Порт FFmpeg (arch_ffmpeg): синхронная конвертация PNG -> WebM VP9 512x512 для стикеров. */
public interface FfmpegPort {
    record Converted(byte[] data, String contentType) {}

    Converted pngToWebm(byte[] pngData);
}
