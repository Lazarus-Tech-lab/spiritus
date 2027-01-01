package ru.spiritus.android.core

/** #697: отчёт серверу о версии приложения — нужен ли он (версия/аккаунт изменились с прошлой успешной отправки). */
object AppVersionReport {
    /** Метка «аккаунт + версия», которую храним после успешной отправки. */
    fun marker(userId: String, version: String): String = "$userId|$version"

    fun shouldReport(userId: String?, version: String, lastReported: String?): Boolean {
        if (userId.isNullOrBlank() || version.isBlank()) return false
        return marker(userId, version) != lastReported
    }
}
