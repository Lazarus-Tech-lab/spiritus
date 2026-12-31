package ru.spiritus.android.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** #692: inline-кнопка под сообщением бота. Разбор терпимый: мусор не роняет ленту. */
sealed interface BotButton {
    val text: String
    /** Нажимается: callback, url, copy_text. */
    val active: Boolean get() = true

    data class Callback(override val text: String, val data: String) : BotButton
    data class Url(override val text: String, val url: String) : BotButton
    data class Copy(override val text: String, val copy: String) : BotButton
    /** switch_inline_* (часть C) и неизвестный тип — кнопка видна, но неактивна. */
    data class Inert(override val text: String) : BotButton { override val active get() = false }
}

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

/** Ряды кнопок из `replyMarkup.inline_keyboard`; не объект/нет массива/мусор — пустой список. Пустые ряды отбрасываются. */
fun parseInlineKeyboard(markup: JsonElement?): List<List<BotButton>> {
    val rows = ((markup as? JsonObject)?.get("inline_keyboard") as? JsonArray) ?: return emptyList()
    return rows.mapNotNull { row ->
        val buttons = (row as? JsonArray)?.mapNotNull { parseButton(it) }.orEmpty()
        buttons.takeIf { it.isNotEmpty() }
    }
}

private fun parseButton(e: JsonElement): BotButton? {
    val o = e as? JsonObject ?: return null
    val text = o["text"].str()?.takeIf { it.isNotBlank() } ?: return null
    o["callback_data"].str()?.takeIf { it.isNotEmpty() }?.let { return BotButton.Callback(text, it) }
    o["url"].str()?.takeIf { it.isNotBlank() }?.let { return BotButton.Url(text, it) }
    val ct = o["copy_text"]
    val copy = (ct as? JsonObject)?.get("text").str() ?: ct.str()
    if (!copy.isNullOrEmpty()) return BotButton.Copy(text, copy)
    return BotButton.Inert(text)
}
