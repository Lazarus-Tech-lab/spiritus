package ru.spiritus.android.core

/**
 * #510: чистая логика задержки показа подсказок эмодзи/стикеров. Каждое изменение текста
 * ([onText]) перезапускает отсчёт; показывать можно, когда [remaining] == 0. Скрытие — сразу, без задержки.
 */
class HintDebounce(private val delayMs: Long = DELAY_MS) {
    private var lastText: String? = null
    private var changedAt = 0L

    /** Зафиксировать текущий текст; если он изменился — таймер заново. */
    fun onText(text: String, now: Long) {
        if (text != lastText) { lastText = text; changedAt = now }
    }

    /** Сколько ещё ждать до показа (0 — можно показывать). */
    fun remaining(now: Long): Long = (changedAt + delayMs - now).coerceAtLeast(0L)

    companion object { const val DELAY_MS = 300L }
}
