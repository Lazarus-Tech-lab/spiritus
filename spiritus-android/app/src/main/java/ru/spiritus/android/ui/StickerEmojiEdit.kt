package ru.spiritus.android.ui

/**
 * #603: правка «основного» эмодзи стикера не должна терять остальные.
 * Заменяет первый эмодзи на [edited]; пустое значение убирает первый; повторы схлопываются.
 */
fun replaceFirstEmoji(old: List<String>, edited: String): List<String> {
    val e = edited.trim()
    val rest = old.drop(1)
    return (if (e.isEmpty()) rest else listOf(e) + rest).distinct()
}

/** Анимированный WebP: RIFF…WEBP + VP8X с флагом анимации (бит 1 байта 20). */
fun isAnimatedWebp(head: ByteArray): Boolean =
    head.size >= 21 && String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
        String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" &&
        String(head, 12, 4, Charsets.ISO_8859_1) == "VP8X" && (head[20].toInt() and 0x02) != 0
