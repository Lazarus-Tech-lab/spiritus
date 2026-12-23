package ru.spiritus.application.port.out;

/** #371: распознавание речи (OpenAI-совместимый /audio/transcriptions). */
public interface TranscriberPort {
    /** Задан ли адрес сервиса — иначе функции нет. */
    boolean enabled();

    /** Текст расшифровки; исключение — сбой. */
    String transcribe(byte[] audio, String fileName, String contentType);
}
