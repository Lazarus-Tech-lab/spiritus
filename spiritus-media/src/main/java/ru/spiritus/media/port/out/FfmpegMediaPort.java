package ru.spiritus.media.port.out;

/** Порт FFmpeg медиа-воркера: пережимка картинки/аудио/видео в оптимизированные варианты. */
public interface FfmpegMediaPort {
    record Processed(byte[] data, String contentType, String extension) {}

    Processed processImage(byte[] input);
    Processed processAudio(byte[] input);
    Processed processVideo(byte[] input);
}
