package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

/**
 * #170: панель стикеров — одна лента всех паков с заголовками секций. Каждая секция в сетке —
 * заголовок (1 элемент на всю ширину) + её стикеры. Индекс заголовка секции i в общей ленте.
 */
internal fun stickerSectionStarts(sizes: List<Int>): List<Int> {
    val starts = ArrayList<Int>(sizes.size)
    var pos = 0
    for (size in sizes) {
        starts += pos
        pos += 1 + size
    }
    return starts
}

/** Какая секция сейчас вверху ленты (по индексу первого видимого элемента); -1 — секций нет. */
internal fun stickerSectionAt(firstVisibleIndex: Int, starts: List<Int>): Int {
    if (starts.isEmpty()) return -1
    var current = 0
    for ((i, s) in starts.withIndex()) if (s <= firstVisibleIndex) current = i else break
    return current
}
