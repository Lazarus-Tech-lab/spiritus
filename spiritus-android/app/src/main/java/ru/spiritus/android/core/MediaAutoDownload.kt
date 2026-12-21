package ru.spiritus.android.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import ru.spiritus.android.data.AttachmentResponse

/**
 * #24 (B11): автозагрузка медиа.
 * Чистая политика — без Android-зависимостей, покрывается JVM-тестами.
 * Стикеры и голосовые автозагрузкой не управляются (мелкие, их ждёт пользователь),
 * поэтому [mediaKindOf] возвращает только эти три вида.
 */
enum class MediaKind { PHOTO, VIDEO, FILE }

/**
 * Настройки автозагрузки: что грузить само по Wi-Fi и по мобильной сети
 * и лимит размера одного файла (0 — без лимита).
 */
data class AutoDownloadConfig(
    val wifi: Set<MediaKind>,
    val mobile: Set<MediaKind>,
    /** Лимит одного файла в мегабайтах; 0 — без лимита. */
    val limitMb: Int
) {
    /** Грузить ли [kind] размером [sizeBytes] автоматически в сети [isWifi]. */
    fun allows(kind: MediaKind, sizeBytes: Long, isWifi: Boolean): Boolean {
        if (!(if (isWifi) wifi else mobile).contains(kind)) return false
        if (limitMb > 0 && sizeBytes > limitMb * 1024L * 1024L) return false
        return true
    }

    fun withEnabled(isWifi: Boolean, kind: MediaKind, enabled: Boolean): AutoDownloadConfig {
        val current = if (isWifi) wifi else mobile
        val updated = if (enabled) current + kind else current - kind
        return if (isWifi) copy(wifi = updated) else copy(mobile = updated)
    }

    companion object {
        /** Wi-Fi — всё, мобильная — только фото; лимит 100 МБ (загрузки до 4 ГБ не уедут молча). */
        val DEFAULT = AutoDownloadConfig(
            wifi = setOf(MediaKind.PHOTO, MediaKind.VIDEO, MediaKind.FILE),
            mobile = setOf(MediaKind.PHOTO),
            limitMb = 100
        )

        /** Варианты лимита в мегабайтах (0 — без лимита), как они показываются в настройках. */
        val LIMIT_CHOICES_MB = listOf(0, 5, 10, 50, 100)
    }
}

/** Вид вложения для политики автозагрузки (#24). */
fun mediaKindOf(att: AttachmentResponse): MediaKind = when {
    att.isVideo -> MediaKind.VIDEO
    att.isImage -> MediaKind.PHOTO
    else -> MediaKind.FILE
}

/** Тип сети для политики: Wi-Fi/проводная — Wi-Fi, всё остальное (включая неизвестное) — мобильная. */
object NetworkInfo {
    fun isWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
