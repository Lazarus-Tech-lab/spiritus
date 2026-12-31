package ru.spiritus.android.core

/** #692: ссылка на бота `spiritus://bot/<username>?start=<payload>` или `<сервер>/bot/<username>?start=<payload>`. */
data class BotLink(val username: String, val start: String?)

private const val NAME = "([A-Za-z0-9_]{3,64})"
private const val TAIL = "/?(?:\\?([^#]*))?(?:#.*)?$"
private val BOT_DEEP_RE = Regex("^spiritus://bot/$NAME$TAIL")

private fun startParam(query: String?): String? {
    if (query.isNullOrEmpty()) return null
    for (kv in query.split('&')) {
        val i = kv.indexOf('=')
        if (i > 0 && kv.substring(0, i) == "start") {
            val v = runCatching { java.net.URLDecoder.decode(kv.substring(i + 1), "UTF-8") }.getOrNull()
            return v?.takeIf { it.isNotEmpty() }
        }
    }
    return null
}

/** Параметр `start` длиннее 64 символов (как у Telegram) отбрасывается. */
fun parseBotLink(url: String?, serverBase: String? = null): BotLink? {
    val s = url?.trim() ?: return null
    var m = BOT_DEEP_RE.matchEntire(s)
    if (m == null && !serverBase.isNullOrBlank()) {
        val prefix = Regex.escape(serverBase.trimEnd('/') + "/bot/")
        m = Regex("^$prefix$NAME$TAIL", RegexOption.IGNORE_CASE).matchEntire(s)
    }
    m ?: return null
    return BotLink(m.groupValues[1], startParam(m.groupValues[2])?.takeIf { it.length <= 64 })
}
