package ru.spiritus.android.ui

/** Чистая логика режима выбора стикеров своего пака (#603). */
data class StickerSelection(val ids: Set<String> = emptySet(), val active: Boolean = false) {
    val count get() = ids.size
    fun isSelected(id: String) = id in ids

    /** Долгий тап: входим в режим и отмечаем стикер. */
    fun start(id: String) = StickerSelection(ids + id, true)

    /** Тап в режиме выбора. Снятие последней отметки выходит из режима. */
    fun toggle(id: String): StickerSelection {
        if (!active) return this
        val next = if (id in ids) ids - id else ids + id
        return if (next.isEmpty()) StickerSelection() else StickerSelection(next, true)
    }

    fun clear() = StickerSelection()

    /** Оставляет только существующие стикеры (после перезагрузки пака). */
    fun retain(existing: Collection<String>): StickerSelection {
        if (!active) return this
        val next = ids.filter { it in existing }.toSet()
        return if (next.isEmpty()) StickerSelection() else StickerSelection(next, true)
    }
}
