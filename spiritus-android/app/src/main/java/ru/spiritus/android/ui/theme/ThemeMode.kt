package ru.spiritus.android.ui.theme

/**
 * Режим темы (#5) — отдельно от палитры: палитра задаёт цвета, режим — светлая или тёмная.
 * До #5 режим был зашит в id палитры (`material_dark`, `vim:gruvbox:dark`); [ThemePrefs.split]
 * читает такие id без миграции данных.
 */
enum class ThemeMode(val id: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark"), SCHEDULE("schedule");

    companion object {
        fun of(id: String?): ThemeMode? = entries.firstOrNull { it.id == id }
    }
}

object ThemePrefs {
    /** Ночь по умолчанию для режима «по расписанию»: 22:00–07:00 (минуты от полуночи). */
    const val DEFAULT_NIGHT_FROM = 22 * 60
    const val DEFAULT_NIGHT_TO = 7 * 60

    /** Сохранённый id → (палитра, режим из старого id или null). */
    fun split(storedId: String): Pair<String, ThemeMode?> = when {
        storedId == "material_light" -> ThemeIds.MATERIAL to ThemeMode.LIGHT
        storedId == "material_dark" -> ThemeIds.MATERIAL to ThemeMode.DARK
        storedId.startsWith("vim:") -> {
            val parts = storedId.split(":")
            val mode = when (parts.getOrNull(2)) {
                "dark" -> ThemeMode.DARK
                "light" -> ThemeMode.LIGHT
                else -> null
            }
            ThemeIds.vim(parts.getOrNull(1) ?: "") to mode
        }
        storedId.isBlank() -> ThemeIds.DYNAMIC to null
        else -> storedId to null
    }

    /** Попадает ли минута суток в ночной интервал [from, to); интервал может переходить через полночь. */
    fun isNight(minuteOfDay: Int, from: Int, to: Int): Boolean = when {
        from == to -> false
        from < to -> minuteOfDay in from until to
        else -> minuteOfDay >= from || minuteOfDay < to
    }

    fun isDark(mode: ThemeMode, systemDark: Boolean, minuteOfDay: Int, from: Int, to: Int): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SCHEDULE -> isNight(minuteOfDay, from, to)
    }

    fun formatMinutes(m: Int): String = "%02d:%02d".format(m / 60, m % 60)
}
