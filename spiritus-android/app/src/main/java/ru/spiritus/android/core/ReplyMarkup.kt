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
    /** #709: switch_inline_query (выбор чата) и switch_inline_query_current_chat (вставка в поле). */
    data class SwitchInline(override val text: String, val query: String, val currentChat: Boolean) : BotButton
    /** Неизвестный тип — кнопка видна, но неактивна. */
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
    val cur = o["switch_inline_query_current_chat"].str()
    if (cur != null) return BotButton.SwitchInline(text, cur, true)
    val sw = o["switch_inline_query"].str()
    if (sw != null) return BotButton.SwitchInline(text, sw, false)
    val ct = o["copy_text"]
    val copy = (ct as? JsonObject)?.get("text").str() ?: ct.str()
    if (!copy.isNullOrEmpty()) return BotButton.Copy(text, copy)
    return BotButton.Inert(text)
}

/** #708: reply-разметка бота — клавиатура вместо системной, скрытие, force_reply. */
sealed interface ReplyMarkup
data class ReplyKeyboard(
    val rows: List<List<String>>, val resize: Boolean, val oneTime: Boolean, val placeholder: String,
) : ReplyMarkup
data object RemoveKeyboard : ReplyMarkup
/** Как в вебе: только placeholder, без автоответа. */
data class ForceReply(val placeholder: String) : ReplyMarkup

private fun JsonElement?.flag(): Boolean = (this as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull == "true"

/** Кнопки reply-клавиатуры — строки или `{text}`; пустое и мусор отбрасываются. null — разметки нет. */
fun parseReplyKeyboard(markup: JsonElement?): ReplyMarkup? {
    val o = markup as? JsonObject ?: return null
    if (o["remove_keyboard"].flag()) return RemoveKeyboard
    val placeholder = o["input_field_placeholder"].str().orEmpty()
    if (o["force_reply"].flag()) return ForceReply(placeholder)
    val rows = (o["keyboard"] as? JsonArray)?.mapNotNull { row ->
        (row as? JsonArray)?.mapNotNull { b -> (b.str() ?: (b as? JsonObject)?.get("text").str())?.takeIf { it.isNotBlank() } }
            ?.takeIf { it.isNotEmpty() }
    }.orEmpty()
    if (rows.isEmpty()) return null
    return ReplyKeyboard(rows, o["resize_keyboard"].flag(), o["one_time_keyboard"].flag(), placeholder)
}

/** Активная разметка и индекс её сообщения в списке. */
data class ActiveReply(val index: Int, val markup: ReplyMarkup)

/**
 * Активная разметка: последнее неудалённое сообщение бота с keyboard/remove/force_reply
 * (remove даёт null). [messages] — по возрастанию времени.
 */
fun <M> activeReplyMarkup(messages: List<M>, isBot: (M) -> Boolean, deleted: (M) -> Boolean, markupOf: (M) -> JsonElement?): ActiveReply? {
    for (i in messages.indices.reversed()) {
        val m = messages[i]
        if (deleted(m) || !isBot(m)) continue
        when (val r = parseReplyKeyboard(markupOf(m))) {
            null -> continue
            RemoveKeyboard -> return null
            else -> return ActiveReply(i, r)
        }
    }
    return null
}

/** Что показывать в слоте панели: эмодзи/стикеры или клавиатура бота. */
enum class PanelMode { EMOJI, BOT }
