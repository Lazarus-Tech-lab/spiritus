package ru.spiritus.android.nowplaying

/**
 * #741: какие приложения считаются источником «Сейчас слушаю». Чистая логика без Android-зависимостей.
 * Хранятся только переопределения пользователя (`+pkg` — отмечено, `-pkg` — снято); без переопределения
 * отмечены музыкальные сервисы ([KNOWN_MUSIC]). Так дефолт работает и у тех, кто включил показ раньше.
 */
object NowPlayingApps {
    /** Музыкальные сервисы и плееры — отмечены по умолчанию. */
    val KNOWN_MUSIC: List<String> = listOf(
        "ru.yandex.music", "com.uma.musicvk", "com.zvooq.openplay", "com.spotify.music",
        "com.google.android.apps.youtube.music", "com.apple.android.music", "com.soundcloud.android",
        "deezer.android.app", "com.aspiro.tidal", "com.sec.android.app.music", "com.miui.player",
        "com.maxmpz.audioplayer", "com.google.android.music", "org.lineageos.eleven", "com.android.music",
    )

    /** Известное «прочее» — не отмечено по умолчанию: видео, браузеры, подкасты, аудиокниги. */
    val KNOWN_OTHER: List<String> = listOf(
        "com.google.android.youtube", "com.android.chrome", "org.mozilla.firefox", "com.yandex.browser",
        "com.opera.browser", "com.microsoft.emmx", "com.brave.browser", "com.sec.android.app.sbrowser",
        "org.videolan.vlc", "com.mxtech.videoplayer.ad", "au.com.shiftyjelly.pocketcasts",
        "com.google.android.apps.podcasts", "ru.litres.android",
    )

    fun isSelected(pkg: String, overrides: Set<String>): Boolean = when {
        "+$pkg" in overrides -> true
        "-$pkg" in overrides -> false
        else -> pkg in KNOWN_MUSIC
    }

    /** Новый набор переопределений после отметки/снятия; совпадающее с дефолтом переопределение не хранится. */
    fun toggle(overrides: Set<String>, pkg: String, selected: Boolean): Set<String> {
        val rest = overrides - "+$pkg" - "-$pkg"
        return if (selected == (pkg in KNOWN_MUSIC)) rest else rest + (if (selected) "+$pkg" else "-$pkg")
    }

    /** Первый играющий элемент среди отмеченных приложений (или null). */
    fun <T> pickSource(items: List<T>, pkg: (T) -> String, isPlaying: (T) -> Boolean, overrides: Set<String>): T? =
        items.firstOrNull { isPlaying(it) && isSelected(pkg(it), overrides) }
}
