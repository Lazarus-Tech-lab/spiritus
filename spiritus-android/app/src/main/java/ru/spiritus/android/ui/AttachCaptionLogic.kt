package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

/**
 * Чистая логика переноса текста в подпись вложения (#74).
 * При открытии предпросмотра набранный в поле ввода текст становится подписью «как есть»,
 * а поле ввода очищается только после успешной отправки. Без Compose/Android-зависимостей.
 */

/** Начальная подпись предпросмотра — текст поля ввода без обрезки пробелов и переносов. */
internal fun previewCaptionFromInput(inputText: String): String = inputText

/** Поле ввода чата очищается только после успешной отправки вложения. */
internal fun shouldClearInputAfterAttachSend(ok: Boolean): Boolean = ok
