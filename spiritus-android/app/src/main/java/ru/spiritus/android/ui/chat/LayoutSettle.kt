package ru.spiritus.android.ui.chat

/**
 * #403: когда лента «успокоилась» после закрытия клавиатуры — чтобы открыть меню сообщения у его настоящего места.
 *
 * `isVisible(ime)` становится false уже в начале анимации скрытия, а лента ещё ~250 мс растёт покадрово (#257):
 * #366 ждал только этот флаг и открывал меню посреди анимации. Теперь — клавиатура скрыта И высота ленты не менялась
 * [stableFrames] проверок подряд; не дольше [maxWaitMs].
 */
class LayoutSettle(private val stableFrames: Int = 3, private val maxWaitMs: Int = 800) {
    private var lastHeight = -1
    private var stable = 0
    private var waited = 0

    /** Очередная проверка (раз в [stepMs]); true — можно открывать меню. */
    fun check(keyboardShown: Boolean, listHeight: Int, stepMs: Int): Boolean {
        if (!keyboardShown && listHeight == lastHeight) stable++ else stable = 0
        lastHeight = listHeight
        if (stable >= stableFrames) return true
        waited += stepMs
        return waited >= maxWaitMs
    }

    companion object {
        /**
         * Нужно ли ждать: клавиатура видна или лента ещё не вернулась к полной высоте (идёт анимация закрытия,
         * свернулась панель смайлов) — с допуском [slackPx] на плашку ответа и многострочное поле.
         */
        fun needed(keyboardShown: Boolean, listHeight: Int, fullListHeight: Int, slackPx: Int): Boolean =
            keyboardShown || listHeight < fullListHeight - slackPx
    }
}
