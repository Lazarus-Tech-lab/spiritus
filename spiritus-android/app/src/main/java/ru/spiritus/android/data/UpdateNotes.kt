package ru.spiritus.android.data

/** #733: текст заметок в диалоге обновления. Склейку версий делает сервер; здесь — заголовок и «нет заметок». */
object UpdateNotes {
    /** Версия вида `1.38.78` без суффиксов — иначе сервер отклонит запрос (400). */
    private val VALID = Regex("""^\d+(\.\d+){0,3}$""")

    fun canRequest(from: String, to: String): Boolean = VALID.matches(from) && VALID.matches(to)

    /** null/пусто — заметок нет (диалог как раньше); иначе «заголовок + пустая строка + текст». */
    fun message(header: String, serverText: String?): String? =
        serverText?.trim()?.takeIf { it.isNotEmpty() }?.let { "$header\n\n$it" }
}
