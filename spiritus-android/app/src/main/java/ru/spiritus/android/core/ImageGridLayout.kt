package ru.spiritus.android.core

/**
 * #163: раскладка нескольких фото в сообщении сеткой (как в Telegram): сколько ячеек в каждой
 * строке. 1 → [1], 2 → [2], 3 → [1,2], 4 → [2,2], 5 → [2,3], дальше — строки по 3,
 * остаток (1 или 2) уходит в начало как строки по 2.
 */
fun imageGridRows(count: Int): List<Int> = when {
    count <= 0 -> emptyList()
    count == 1 -> listOf(1)
    count == 2 -> listOf(2)
    count == 3 -> listOf(1, 2)
    count == 4 -> listOf(2, 2)
    count == 5 -> listOf(2, 3)
    else -> {
        val rem = count % 3
        val head = when (rem) {
            1 -> listOf(2, 2)
            2 -> listOf(2)
            else -> emptyList()
        }
        head + List((count - head.sum()) / 3) { 3 }
    }
}
