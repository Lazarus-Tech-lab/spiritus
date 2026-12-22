package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

/**
 * Порядок папок для свайпа (#158): «Все» (null) → папки пользователя → «Без папки» ("none").
 * Если папок нет, свайпать не между чем.
 */
fun folderSwipeOrder(folderIds: List<String>): List<String?> =
    if (folderIds.isEmpty()) listOf(null) else listOf<String?>(null) + folderIds + "none"

/**
 * Следующая папка при свайпе: [step] = +1 — к следующей (свайп влево), −1 — к предыдущей.
 * На краях остаёмся на месте (без зацикливания).
 */
fun nextFolderKey(order: List<String?>, current: String?, step: Int): String? {
    val i = order.indexOf(current).let { if (it < 0) 0 else it }
    return order[(i + step).coerceIn(0, order.lastIndex)]
}
