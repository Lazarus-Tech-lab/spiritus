package ru.spiritus.android.core

/** #30: разбор ссылок-приглашений `spiritus://join/<токен>` и `<адрес сервера>/join/<токен>`. */
private const val TOKEN = "([A-Za-z0-9_-]{8,128})/?(?:[?#].*)?$"
private val DEEP_RE = Regex("^spiritus://join/$TOKEN")

/**
 * Токен из ссылки или null, если это не ссылка-приглашение.
 * `https`-ссылка считается приглашением только на адрес текущего сервера [serverBase]:
 * чужие ссылки вида `https://example.com/join/…` должны открываться в браузере как раньше.
 */
fun parseInviteToken(url: String?, serverBase: String? = null): String? {
    val s = url?.trim() ?: return null
    DEEP_RE.matchEntire(s)?.let { return it.groupValues[1] }
    if (serverBase.isNullOrBlank()) return null
    val prefix = Regex.escape(serverBase.trimEnd('/') + "/join/")
    return Regex("^$prefix$TOKEN", RegexOption.IGNORE_CASE).matchEntire(s)?.groupValues?.get(1)
}

/** Ссылка для «Поделиться»/QR: адрес сервера (без хвостового `/`) + `/join/<токен>`. */
fun inviteUrl(serverBase: String, token: String): String = serverBase.trimEnd('/') + "/join/" + token
