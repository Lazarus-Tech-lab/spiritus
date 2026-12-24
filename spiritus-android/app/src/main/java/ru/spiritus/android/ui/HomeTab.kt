package ru.spiritus.android.ui

/**
 * #525: вкладки главного экрана. В сохранённом состоянии вкладка хранится по имени (`TAB:CALLS`), а не по индексу —
 * порядок вкладок можно менять без поломки восстановления. [index] — позиция в нижней панели/рейле.
 */
enum class HomeTab { CHATS, PROFILE, SETTINGS;
    val index: Int get() = ordinal

    companion object {
        const val PREFIX = "TAB:"

        fun byIndex(i: Int): HomeTab = entries.getOrElse(i) { CHATS }

        /** Ключ для сохранения: `TAB:CALLS`. */
        fun encode(index: Int): String = PREFIX + byIndex(index).name

        /**
         * Разбор сохранённого значения (без префикса). Имя — как есть; число — старый формат: 0/1/2 = «Чаты»/«Профиль»/«Настройки»
         * (#528: вкладки «Звонки» нет, индексы снова как до #471). `CALLS` (#525) и мусор → «Чаты».
         */
        fun decode(value: String?): HomeTab {
            if (value.isNullOrBlank()) return CHATS
            entries.firstOrNull { it.name == value }?.let { return it }
            return when (value.toIntOrNull()) {
                1 -> PROFILE
                2 -> SETTINGS
                else -> CHATS
            }
        }

        /** Вкладка из списка сохранённых ключей стека (последний `TAB:`), по умолчанию «Чаты». */
        fun fromKeys(keys: List<String>): HomeTab =
            decode(keys.lastOrNull { it.startsWith(PREFIX) }?.removePrefix(PREFIX))
    }
}
