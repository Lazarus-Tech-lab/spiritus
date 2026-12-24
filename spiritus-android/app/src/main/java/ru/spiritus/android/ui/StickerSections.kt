package ru.spiritus.android.ui


/**
 * #170: панель стикеров — одна лента всех паков с заголовками секций. Каждая секция в сетке —
 * заголовок (1 элемент на всю ширину) + её стикеры. Индекс заголовка секции i в общей ленте.
 */
fun stickerSectionStarts(sizes: List<Int>): List<Int> {
    val starts = ArrayList<Int>(sizes.size)
    var pos = 0
    for (size in sizes) {
        starts += pos
        pos += 1 + size
    }
    return starts
}

/** Какая секция сейчас вверху ленты (по индексу первого видимого элемента); -1 — секций нет. */
fun stickerSectionAt(firstVisibleIndex: Int, starts: List<Int>): Int {
    if (starts.isEmpty()) return -1
    var current = 0
    for ((i, s) in starts.withIndex()) if (s <= firstVisibleIndex) current = i else break
    return current
}

/** #497: индексы заголовков секций в ленте по признаку «ячейка — заголовок». */
fun headerIndices(isHeader: List<Boolean>): List<Int> = isHeader.indices.filter { isHeader[it] }

/** #497: иконка стандартной категории эмодзи — её первый эмодзи (😀, 👋, ❤️ …). */
fun categoryIcon(emojis: List<String>): String = emojis.firstOrNull() ?: "🙂"
