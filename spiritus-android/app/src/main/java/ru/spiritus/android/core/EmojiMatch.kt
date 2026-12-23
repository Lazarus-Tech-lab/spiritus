package ru.spiritus.android.core

/**
 * #169: подсказки стикеров по эмодзи. Сообщение, состоящее ровно из одного эмодзи
 * (с учётом ZWJ-последовательностей, оттенков кожи и флагов), → нормализованный эмодзи; иначе null.
 * Нормализация: без variation selector U+FE0F, чтобы «❤» и «❤️» считались одним.
 */
object EmojiMatch {
    private fun isEmojiCodePoint(cp: Int): Boolean =
        cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp in 0x1F1E6..0x1F1FF || cp in 0x2190..0x21FF || cp == 0x00A9 || cp == 0x00AE ||
            cp == 0x203C || cp == 0x2049 || cp == 0x2122 || cp in 0x2300..0x23FF || cp == 0x3030 || cp == 0x303D

    private fun isJoiner(cp: Int) = cp == 0x200D || cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF

    fun normalize(emoji: String): String = emoji.replace("️", "")

    /**
     * #317: ключ поиска — без вариационного селектора и оттенка кожи: 👍🏽 находит стикеры с 👍,
     * «❤» — с «❤️».
     */
    fun searchKey(emoji: String): String = buildString {
        var i = 0
        while (i < emoji.length) {
            val cp = emoji.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF) continue
            appendCodePoint(cp)
        }
    }

    /** Эмодзи строки по отдельности (у стикера в поле emoji их бывает несколько): ZWJ-цепочки и флаги — целиком. */
    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var joinNext = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0x200D -> { cur.appendCodePoint(cp); joinNext = true }
                isJoiner(cp) -> if (cur.isNotEmpty()) cur.appendCodePoint(cp)
                isEmojiCodePoint(cp) -> {
                    val regionalPair = cp in 0x1F1E6..0x1F1FF && cur.length == 2 && cur.codePointAt(0) in 0x1F1E6..0x1F1FF
                    if (!joinNext && !regionalPair && cur.isNotEmpty()) { out += cur.toString(); cur.setLength(0) }
                    cur.appendCodePoint(cp)
                    joinNext = false
                }
                else -> { if (cur.isNotEmpty()) { out += cur.toString(); cur.setLength(0) }; joinNext = false }
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Есть ли среди эмодзи стикера [stickerEmoji] эмодзи [query] (с точностью до тона и вариаций). */
    fun stickerMatches(stickerEmoji: String?, query: String): Boolean {
        if (stickerEmoji.isNullOrBlank()) return false
        val keys = split(query).map(::searchKey).toSet()
        if (keys.isEmpty()) return false
        return split(stickerEmoji).any { searchKey(it) in keys }
    }

    /** В строке есть хотя бы один эмодзи. */
    fun hasEmoji(text: String): Boolean = split(text).isNotEmpty()

    /** Один эмодзи → нормализованная строка; текст, ещё что-то содержащий, → null. */
    fun singleEmoji(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 32) return null
        var hasEmoji = false
        var clusters = 0
        var prevJoin = false
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0x200D -> prevJoin = true
                isJoiner(cp) -> { /* вариации и оттенки продолжают предыдущий символ */ }
                isEmojiCodePoint(cp) -> {
                    hasEmoji = true
                    // Флаг — пара региональных индикаторов = один кластер.
                    val regional = cp in 0x1F1E6..0x1F1FF
                    if (prevJoin) prevJoin = false
                    else if (regional && i < t.length && t.codePointAt(i) in 0x1F1E6..0x1F1FF) {
                        i += Character.charCount(t.codePointAt(i)); clusters++
                    } else clusters++
                }
                else -> return null
            }
        }
        return if (hasEmoji && clusters == 1) normalize(t) else null
    }
}
