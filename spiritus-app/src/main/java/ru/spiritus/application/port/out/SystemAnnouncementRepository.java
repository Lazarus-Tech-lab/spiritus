package ru.spiritus.application.port.out;

import java.util.UUID;

/** #691: журнал объявлений администратора; key делает рассылку идемпотентной. */
public interface SystemAnnouncementRepository {
    /** true — запись создана (ключ новый), false — такой key уже был. */
    boolean createIfAbsent(String key, String text, UUID createdBy);
}
