package ru.spiritus.android.ui

/** #20: открывать по тапу на карточке превью можно только http/https. */
fun isOpenableWebUrl(url: String?): Boolean {
    val u = url?.trim()?.lowercase() ?: return false
    return (u.startsWith("http://") && u.length > 7) || (u.startsWith("https://") && u.length > 8)
}

/** Путь картинки превью на сервере (нужен токен). */
fun linkPreviewImagePath(chatId: String, messageId: String): String =
    "/api/chats/$chatId/messages/$messageId/link-preview/image"
