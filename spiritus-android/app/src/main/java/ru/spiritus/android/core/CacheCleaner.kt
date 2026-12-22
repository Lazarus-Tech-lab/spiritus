package ru.spiritus.android.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ru.spiritus.android.legacy.components.AttachmentCache
import java.io.File

/**
 * #24: автоочистка кэша старше N дней.
 * Чистка запускается на старте процесса и на возврате на передний план — но не чаще
 * раза в [MIN_INTERVAL_MS], чтобы не гонять файловую систему на каждое переключение.
 * Очищаются файлы вложений и диск-кэш картинок; Room-кэш (#100, офлайн-лента) не трогаем —
 * он маленький и отвечает за мгновенный старт.
 */
object CacheCleaner {

    private const val PREFS = "cache_clean"
    private const val KEY_LAST_AT = "last_auto_clean_at"

    /** Минимальный интервал автозапуска: 6 часов. */
    const val MIN_INTERVAL_MS = 6L * 60 * 60 * 1000

    /** Удаляет файлы старше [days] дней в [dirs] (рекурсивно); возвращает число удалённых. */
    fun cleanOlderThan(dirs: List<File>, days: Int): Int {
        if (days <= 0) return 0
        val cutoff = System.currentTimeMillis() - days * 24L * 3600_000L
        var removed = 0
        fun walk(dir: File) {
            dir.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    walk(child)
                } else if (child.lastModified() < cutoff && child.delete()) {
                    removed++
                }
            }
        }
        dirs.forEach { if (it.exists()) walk(it) }
        return removed
    }

    /**
     * Автозапуск по настройке [SettingsStore.mediaAutoCleanDays]: 0 — выключено.
     * [force] — пропустить проверку интервала (когда пользователь только что выбрал срок).
     * Возвращает число удалённых файлов (0 — нечего чистить или очистка выключена).
     */
    suspend fun autoClean(context: Context, settings: SettingsStore, force: Boolean = false): Int {
        val days = settings.mediaAutoCleanDays.first()
        if (days <= 0) return 0
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_AT, 0L) < MIN_INTERVAL_MS) return 0
        prefs.edit().putLong(KEY_LAST_AT, now).apply()
        val dirs = listOf(AttachmentCache.dir(context), context.cacheDir)
        return withContext(Dispatchers.IO) { cleanOlderThan(dirs, days) }
    }
}
