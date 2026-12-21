package ru.spiritus.android.core

/**
 * Автокоррекция в поле ввода: клавиатура заменила слово у курсора («helo» → «hello »).
 * Compose-поле не поддерживает SuggestionSpan (у системного EditText по тапу на такое слово
 * есть «вернуть»), поэтому замены распознаём по диффу текста и предлагаем откат сами.
 * Диапазон [start, end) — исправленное слово в новом тексте.
 */
data class Correction(val start: Int, val end: Int, val original: String)

object AutoCorrect {
    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-'

    /** Общие префикс и суффикс старого и нового текста (суффикс не залезает в префикс). */
    private fun diff(old: String, new: String): Pair<Int, Int> {
        var p = 0
        val max = minOf(old.length, new.length)
        while (p < max && old[p] == new[p]) p++
        var s = 0
        while (s < max - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        return p to s
    }

    /**
     * Замена — автокоррекция, если: курсор был свёрнут и стоял в конце правки, старое слово
     * целиком заменено непустым другим текстом без переводов строки, и это не дописывание
     * («hel» → «hello»). Обычный ввод, удаление, вставка поверх выделения — не коррекция.
     */
    fun detect(old: String, new: String, oldSelStart: Int, oldSelEnd: Int): Correction? {
        if (oldSelStart != oldSelEnd || old == new) return null
        val (p, s) = diff(old, new)
        val oldEditEnd = old.length - s
        // Замена = что-то убрали И что-то вставили: чистый ввод или чистое удаление — не коррекция.
        if (oldEditEnd <= p || new.length - s <= p) return null
        if (oldSelEnd != oldEditEnd && oldSelEnd != oldEditEnd + countWordChars(old, oldEditEnd)) return null
        var a = p
        while (a > 0 && isWordChar(old[a - 1])) a--
        val k = countWordChars(old, oldEditEnd)
        val removed = old.substring(a, oldEditEnd + k)
        val inserted = new.substring(a, new.length - s + k)
        if (removed.isEmpty() || inserted.isBlank()) return null
        if (!removed.all(::isWordChar) || removed.none { it.isLetter() }) return null
        val word = inserted.trimEnd()
        if ('\n' in word || word.length > 64) return null
        if (word == removed) return null
        if (word.startsWith(removed)) return null // дописывание по подсказке, не исправление
        return Correction(a, a + word.length, removed)
    }

    private fun countWordChars(text: String, from: Int): Int {
        var k = 0
        while (from + k < text.length && isWordChar(text[from + k])) k++
        return k
    }

    /** Сдвинуть запомненные исправления под правку old → new; задетые правкой — забыть. */
    fun shift(list: List<Correction>, old: String, new: String): List<Correction> {
        if (list.isEmpty() || old == new) return list
        val (p, s) = diff(old, new)
        val editStart = p
        val editEnd = old.length - s
        val delta = new.length - old.length
        return list.mapNotNull { c ->
            when {
                c.end <= editStart -> c
                c.start >= editEnd -> c.copy(start = c.start + delta, end = c.end + delta)
                else -> null
            }
        }
    }

    /** Исправление под свёрнутым курсором (тап по слову). */
    fun at(list: List<Correction>, cursor: Int): Correction? = list.lastOrNull { cursor in it.start..it.end }
}
