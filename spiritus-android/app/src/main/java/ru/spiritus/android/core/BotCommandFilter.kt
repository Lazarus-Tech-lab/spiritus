package ru.spiritus.android.core

import ru.spiritus.android.data.BotCommandResponse

/** #692: активный префикс команды в поле ввода: "/st" -> "st"; текст не начинается с "/" или уже есть пробел — null. */
fun commandPrefix(input: String): String? {
    if (!input.startsWith("/")) return null
    val rest = input.substring(1)
    if (rest.any { it.isWhitespace() }) return null
    return rest.substringBefore('@')
}

/** Команды по префиксу (без регистра), порядок сохраняется. */
fun filterBotCommands(all: List<BotCommandResponse>, prefix: String): List<BotCommandResponse> =
    all.filter { it.command.removePrefix("/").startsWith(prefix, ignoreCase = true) }

/** Текст для вставки: в группе — `/cmd@botname ` (если имя известно), в личке — `/cmd `. */
fun commandInsertText(c: BotCommandResponse, group: Boolean): String {
    val cmd = "/" + c.command.removePrefix("/")
    val bot = c.botUsername?.takeIf { it.isNotBlank() }
    return if (group && bot != null) "$cmd@$bot " else "$cmd "
}
