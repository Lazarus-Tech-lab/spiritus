package ru.spiritus.application.port.out;

import ru.spiritus.domain.Attachment;

/** Публикация задачи медиа-обработки в очередь media-processing после коммита загрузки. */
public interface MediaEventPublisher {
    void enqueueProcessing(Attachment attachment);
}
