package ru.spiritus.android.core

/** Максимальная длина одного сообщения; должна совпадать с MessageService.MAX_BODY_LENGTH на бэкенде (#156). */
const val MAX_MESSAGE_LENGTH = 4096

/**
 * Делит длинный текст на части не длиннее [max] символов. Режет по границам абзаца, строки,
 * пробела (в таком порядке предпочтения), в крайнем случае жёстко; не разрывает суррогатные пары.
 * Пробелы на стыках обрезаются, пустых частей не бывает.
 */
fun splitMessage(text: String, max: Int = MAX_MESSAGE_LENGTH): List<String> {
    require(max > 1) { "max must be > 1" }
    val trimmed = text.trim()
    if (trimmed.length <= max) return if (trimmed.isEmpty()) emptyList() else listOf(trimmed)
    val parts = mutableListOf<String>()
    var rest = trimmed
    while (rest.length > max) {
        var cut = bestCut(rest, max)
        // Не оставляем разорванную суррогатную пару.
        if (cut in 1 until rest.length && rest[cut - 1].isHighSurrogate() && rest[cut].isLowSurrogate()) cut -= 1
        val part = rest.substring(0, cut).trim()
        if (part.isNotEmpty()) parts += part
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) parts += rest
    return parts
}

private fun bestCut(s: String, max: Int): Int {
    val window = s.substring(0, max + 1)
    val minCut = max / 2 // слишком короткую первую часть не делаем
    for (sep in listOf("\n\n", "\n", " ")) {
        val idx = window.lastIndexOf(sep)
        if (idx >= minCut) return idx + sep.length
    }
    return max
}
