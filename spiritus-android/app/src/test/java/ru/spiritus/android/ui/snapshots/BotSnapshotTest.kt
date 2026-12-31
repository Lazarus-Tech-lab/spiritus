package ru.spiritus.android.ui.snapshots

import android.app.Application
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.MainScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.core.BotButton
import ru.spiritus.android.core.parseInlineKeyboard
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ViaBot
import ru.spiritus.android.ui.chat.BotButtonsView
import ru.spiritus.android.ui.chat.BotStartCard
import ru.spiritus.android.ui.chat.BubbleEnv
import ru.spiritus.android.ui.chat.MessageActions
import ru.spiritus.android.ui.chat.MessageBindState
import ru.spiritus.android.ui.chat.MessageView
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.setNameBadge

/** #692: снимки кнопок бота, «via @bot», шапки бота/SYSTEM, карточки «Начать» и сущностей. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class BotSnapshotTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val env by lazy { BubbleEnv(null, MainScope(), {}, {}, {}).apply { botsForTest = true } }
    private val noop = object : MessageActions {
        override fun onTap(m: MessageResponse, anchor: View) {}
        override fun onLongPress(m: MessageResponse, anchor: View) {}
        override fun onDoubleTap(m: MessageResponse) {}
        override fun onReplyClick(messageId: String) {}
        override fun onReact(m: MessageResponse, emoji: String) {}
        override fun onReactionUsers(m: MessageResponse, emoji: String) {}
        override fun onComments(m: MessageResponse) {}
        override fun onOpenUser(userId: String) {}
        override fun onHashtag(tag: String) {}
        override fun onVoicePlay(attId: String) {}
    }

    private val markup = Json.parseToJsonElement(
        """{"inline_keyboard":[[{"text":"Это я","callback_data":"me"},{"text":"Завершить сеанс","callback_data":"kill"}],
            [{"text":"Сайт","url":"https://example.com"},{"text":"Копировать","copy_text":{"text":"x"}}],
            [{"text":"Inline","switch_inline_query":"q"}]]}"""
    ).jsonObject

    @Before fun enabled() = Snapshots.requireEnabled()

    @Test fun buttons() {
        for (dark in listOf(false, true)) {
            Snapshots.theme(dark)
            val rows = parseInlineKeyboard(markup)
            val normal = BotButtonsView(ctx).apply { bind(rows) }
            val waiting = BotButtonsView(ctx).apply { bind(rows); setPending(rows[0][0]) }
            val box = ctx.vbox { bg { it.chatBg }; setPadding(16.dp, 8.dp, 16.dp, 8.dp); addView(normal); addView(waiting) }
            Snapshots.save("bot_buttons_" + if (dark) "dark" else "light", box, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
        }
    }

    @Test fun viaAndButtonsInBubble() {
        Snapshots.theme(false)
        val m = MessageResponse(id = "1", chatId = "c", senderId = "bot", body = "Ваши сеансы", createdAt = "2026-12-22T12:41:00Z",
            replyMarkup = markup, viaBot = ViaBot("b", "spiritus_bot"))
        val view = MessageView(ctx, env, noop).apply { bind(m, MessageBindState(null, "me", false, false, false, false, 390.dp, false)) }
        val box = ctx.vbox { bg { it.chatBg }; addView(view) }
        Snapshots.save("bot_via_bubble", box, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
        // без features.bots — ни via, ни кнопок
        assertTrue(visibleTexts(view).any { it == "via @spiritus_bot" })
        assertTrue(visibleViews(view).any { it is BotButtonsView })
        env.botsForTest = false
        view.bind(m, MessageBindState(null, "me", false, false, false, false, 390.dp, false))
        assertTrue(visibleTexts(view).none { it.startsWith("via @") })
        assertTrue(visibleViews(view).none { it is BotButtonsView })
        env.botsForTest = true
    }

    private fun visibleViews(v: View): List<View> {
        if (v.visibility != View.VISIBLE) return emptyList()
        return listOf(v) + ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { visibleViews(g.getChildAt(it)) } } ?: emptyList())
    }
    private fun visibleTexts(v: View): List<String> = visibleViews(v).filterIsInstance<TextView>().map { it.text.toString() }

    @Test fun headers() {
        Snapshots.theme(false)
        val p = ru.spiritus.android.ui.kit.Theme.palette
        fun row(name: String, bot: Boolean, system: Boolean, sub: String) = ctx.vbox {
            setPadding(16.dp, 8.dp, 16.dp, 8.dp)
            val t: TextView = ctx.textView(name, Type.Toolbar); t.setNameBadge(bot, system, p.link)
            addView(t); addView(ctx.textView(sub, Type.Subtitle))
        }
        val box = ctx.vbox { bg { it.bg }; addView(row("Погодный бот", true, false, "бот")); addView(row("Spiritus", false, true, "служебный аккаунт")) }
        Snapshots.save("bot_headers", box, 390)
        val t = (box.getChildAt(0) as android.view.ViewGroup).getChildAt(0) as TextView
        assertTrue(t.compoundDrawablesRelative[2] != null)
    }

    @Test fun startCard() {
        Snapshots.theme(false)
        val card = BotStartCard(ctx).apply { bind("Погодный бот", "weather_bot", "b1", null, MainScope()) }
        Snapshots.save("bot_start_card", card, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
    }

    @Test fun startCardWithDescription() {
        Snapshots.theme(false)
        val desc = "Показываю погоду по городу.\nНапишите /start, чтобы начать."
        val card = BotStartCard(ctx).apply { bind("Погодный бот", "weather_bot", "b1", null, MainScope(), desc) }
        Snapshots.save("bot_start_card_desc", card, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
        assertTrue(visibleTexts(card).contains(desc)) // описание бота видно (#710)
        card.bind("Погодный бот", "weather_bot", "b1", null, MainScope(), "  ")
        assertTrue(visibleTexts(card).none { it == "  " }) // пробельное описание скрыто
    }

    /** #708: reply-клавиатура бота — resize/не resize, светлая и тёмная. */
    @Test fun replyKeyboard() {
        val rows = listOf(listOf("Да", "Нет"), listOf("Подробнее"), listOf("Отмена", "Меню", "Помощь"))
        for (dark in listOf(false, true)) for (resize in listOf(false, true)) {
            Snapshots.theme(dark)
            val kb = ru.spiritus.android.ui.chat.BotKeyboardView(ctx).apply { bind(rows, resize) }
            val box = ctx.vbox { bg { it.chatBg }; addView(kb, android.widget.LinearLayout.LayoutParams(ru.spiritus.android.ui.kit.MATCH, 280.dp)) }
            Snapshots.save("bot_reply_keyboard_" + (if (dark) "dark" else "light") + (if (resize) "_resize" else ""), box, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
        }
    }

    /** #708 (критерий 5): без активной клавиатуры (в т.ч. features.bots=false) кнопки нет и hint прежний; с ней — кнопка и placeholder. */
    @Test fun composerBotKeyboardButton() {
        Snapshots.theme(false)
        val actions = object : ru.spiritus.android.ui.chat.ComposerActions {
            override fun onTogglePanel() {}
            override fun onAttach() {}
            override fun onSend() {}
            override fun onCancelReply() {}
            override fun onReplyClick() {}
            override fun onRecordStart(mode: String) = false
            override fun onRecordEnd(mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long) {}
            override fun onRecordZones(cancelled: Boolean, locked: Boolean) {}
            override fun onVoiceAskDiscard() {}
        }
        val input = ru.spiritus.android.ui.chat.RichInput(ctx)
        val composer = ru.spiritus.android.ui.chat.ComposerView(ctx, input, actions)
        val desc = ctx.getString(ru.spiritus.android.R.string.bot_keyboard_button)
        fun find(v: View): View? {
            if (v.contentDescription == desc) return v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
            return null
        }
        val hint = ctx.getString(ru.spiritus.android.R.string.chat_message_hint)
        assertEquals(View.GONE, find(composer)!!.visibility)
        assertEquals(hint, input.view.hint.toString())
        composer.setBotKeyboardButton(true, false)
        composer.setHint("Выбери")
        assertEquals(View.VISIBLE, find(composer)!!.visibility)
        assertEquals("Выбери", input.view.hint.toString())
        Snapshots.save("bot_composer_keyboard_button", ctx.vbox { bg { it.chatBg }; addView(composer) }, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
        composer.setBotKeyboardButton(false, false)
        composer.setHint(hint)
        assertEquals(View.GONE, find(composer)!!.visibility)
        assertEquals(hint, input.view.hint.toString())
    }

    /** #709: панель inline-результатов — article, photo, document, «Ещё», switchPm. */
    @Test fun inlinePanel() {
        for (dark in listOf(false, true)) {
            Snapshots.theme(dark)
            fun res(type: String, id: String, title: String?, desc: String? = null, size: Long? = null, preview: String? = null) =
                ru.spiritus.android.core.InlineItem("q1", ru.spiritus.android.data.InlineResult(type = type, id = id, title = title, description = desc, sizeBytes = size, previewUrl = preview, mimeType = if (type == "document") "application/pdf" else null))
            val ui = ru.spiritus.android.ui.chat.InlineUi(
                visible = true, botUsername = "gif_bot", query = "cats",
                items = listOf(res("article", "a", "Кошки в Википедии", "Статья о домашних кошках"), res("photo", "p", "Рыжий кот", preview = "/x"),
                    res("document", "d", "report.pdf", size = 1_258_291)),
                nextOffset = "20", switchPm = ru.spiritus.android.data.SwitchPm("Настроить бота", "setup"), done = true)
            val panel = ru.spiritus.android.ui.chat.InlinePanelView(ctx)
            panel.render(ui, MainScope(), { null }, {}, {}, {})
            Snapshots.save("bot_inline_panel_" + if (dark) "dark" else "light", ctx.vbox { bg { it.chatBg }; addView(panel) }, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
            assertEquals(View.VISIBLE, panel.visibility)
            assertTrue(visibleTexts(panel).containsAll(listOf("Кошки в Википедии", "Статья о домашних кошках", "report.pdf", "Настроить бота", ctx.getString(ru.spiritus.android.R.string.inline_more))))
            panel.render(ru.spiritus.android.ui.chat.InlineUi(), MainScope(), { null }, {}, {}, {})
            assertEquals(View.GONE, panel.visibility)
        }
    }

    @Test fun entities() {
        Snapshots.theme(false)
        val body = "> цитата в начале\n[Иван](spiritus://user/u1) ||спойлер||\n```kotlin\nval x = 1\n```\n[ссылка](https://example.com) и обычный текст"
        val m = MessageResponse(id = "2", chatId = "c", senderId = "anna", body = body, createdAt = "2026-12-22T12:41:00Z")
        val view = MessageView(ctx, env, noop).apply { bind(m, MessageBindState(null, "me", false, false, false, false, 390.dp, false)) }
        val parsed = ru.spiritus.android.core.TextStyles.parse(body)
        assertEquals(0, parsed.quotes.first().start) // blockquote в начале строки
        assertEquals("spiritus://user/u1", parsed.links.first { it.url?.startsWith("spiritus://user/") == true }.url) // text_mention
        Snapshots.save("bot_entities", ctx.vbox { bg { it.chatBg }; addView(view) }, 390, background = ru.spiritus.android.ui.kit.Theme.palette.chatBg)
    }
}
