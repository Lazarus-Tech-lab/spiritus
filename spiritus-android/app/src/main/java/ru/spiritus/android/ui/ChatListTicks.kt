package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import ru.spiritus.android.data.MessageResponse

/** Галочки статуса последнего сообщения в списке чатов. */
internal enum class ChatListTicks {
    /** Одна галочка — моё сообщение доставлено, но ещё не прочитано. */
    DELIVERED,
    /** Две галочки — прочитано (собеседником / всеми участниками). */
    READ,
}

/**
 * Галочки прочтения для строки чата вместо кружка-папки: показываются только у моего
 * последнего сообщения (как в Telegram), SELF-чат — без галочек. [last.isReadByAll] —
 * все участники кроме автора прочитали.
 */
internal fun chatListTicks(last: MessageResponse?, selfId: String?, chatType: String): ChatListTicks? {
    if (last == null || last.deleted || chatType == "SELF") return null
    if (selfId == null || last.senderId != selfId) return null
    return if (last.isReadByAll) ChatListTicks.READ else ChatListTicks.DELIVERED
}
