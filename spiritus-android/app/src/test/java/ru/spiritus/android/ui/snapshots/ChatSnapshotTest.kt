package ru.spiritus.android.ui.snapshots

import android.app.Application
import android.view.View
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.MainScope
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount
import ru.spiritus.android.data.ReplyPreview
import ru.spiritus.android.ui.chat.BubbleEnv
import ru.spiritus.android.ui.chat.ComposerActions
import ru.spiritus.android.ui.chat.ComposerView
import ru.spiritus.android.ui.chat.MessageActions
import ru.spiritus.android.ui.chat.MessageBindState
import ru.spiritus.android.ui.chat.MessageView
import ru.spiritus.android.ui.chat.RichInput
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.vbox

/** Снимки ленты и поля ввода чата (#253/#261). Запуск: ./gradlew testDebugUnitTest -Psnapshots=1 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class ChatSnapshotTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val env by lazy { BubbleEnv(null, MainScope(), {}, {}, {}) }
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

    @Before fun enabled() = Snapshots.requireEnabled()

    private fun msg(id: String, body: String, own: Boolean, reply: ReplyPreview? = null, reactions: List<ReactionCount> = emptyList(), comments: Long = 0) =
        MessageResponse(id = id, chatId = "c", senderId = if (own) "me" else "anna", body = body, createdAt = "2026-12-22T12:41:00Z",
            replyTo = reply, reactions = reactions, commentCount = comments, readCount = if (own) 1 else 0)

    private fun feed(dark: Boolean, chat: ChatResponse?, msgs: List<MessageResponse>) = run {
        Snapshots.theme(dark)
        ctx.vbox {
            bg { it.chatBg }
            setPadding(0, 8.dp, 0, 8.dp)
            for (m in msgs) addView(MessageView(ctx, env, noop).apply {
                bind(m, MessageBindState(chat, "me", false, false, false, false, 390.dp, false))
            })
        }
    }

    @Test fun bubbles() {
        val msgs = listOf(
            msg("1", "Привет! Посмотришь новые макеты?", false),
            msg("2", "Да, открываю", true),
            msg("3", "Ок", true, reply = ReplyPreview("1", "anna", "Анна Котова", "Привет! Посмотришь новые макеты?")),
            msg("4", "Бокового меню больше нет, внизу три раздела: чаты, профиль и настройки. А на планшете список и чат рядом", true,
                reactions = listOf(ReactionCount("👍", 2, true), ReactionCount("🔥", 1, false))),
            msg("5", "**Жирный**, __курсив__, `код` и ссылка https://example.com", false),
            // #402: цитата короткого сообщения в длинном пузыре — на всю ширину
            msg("6", "Отлично, тогда завтра утром соберу всё в один документ и пришлю тебе ссылку", false,
                reply = ReplyPreview("2", "me", "Я", "Да")),
        )
        Snapshots.save("chat_bubbles_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
        Snapshots.save("chat_bubbles_dark", feed(true, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** Группа: входящие с именем отправителя — ширина пузыря по тексту (регрессия после #286). */
    @Test fun group() {
        val chat = ChatResponse(id = "g", type = "GROUP", title = "Команда",
            participants = listOf(ru.spiritus.android.data.ParticipantResponse(userId = "anna", username = "anna", displayName = "Анна Котова")))
        val msgs = listOf(
            msg("1", "Привет! Посмотришь новые макеты сегодня вечером, когда будет время?", false),
            msg("2", "Ок", false),
            msg("3", "Да, открываю", true),
            // #408: капсула реакции с аватаром поставившего
            msg("4", "Макеты готовы, ссылка в закрепе", true,
                reactions = listOf(ReactionCount("❤️", 1, false, userIds = listOf("anna")))),
        )
        Snapshots.save("chat_group_light", feed(false, chat, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #584: карточки звонков — исходящий, входящий, пропущенный, видео. */
    @Test fun calls() {
        val c = { id: String, own: Boolean, info: ru.spiritus.android.data.CallInfo -> msg(id, "", own).copy(body = null, call = info) }
        val msgs = listOf(
            c("1", true, ru.spiritus.android.data.CallInfo("a", "ENDED", durationSec = 125)),
            c("2", false, ru.spiritus.android.data.CallInfo("b", "ENDED", durationSec = 42)),
            c("3", false, ru.spiritus.android.data.CallInfo("c", "ENDED", reason = "MISSED")),
            c("4", true, ru.spiritus.android.data.CallInfo("d", "ENDED", video = true, durationSec = 600)),
        )
        Snapshots.save("chat_calls_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #572: карточки-приглашения — адресату с кнопками, принято, истекло, у отправителя. */
    @Test fun invites() {
        val inv = { id: String, own: Boolean, type: String, status: String ->
            msg(id, "news", own).copy(invite = ru.spiritus.android.data.InviteInfo("ch$id", type, "Новости района", null,
                "SUBSCRIBER", status, null, if (own) "anna" else "me"))
        }
        val msgs = listOf(
            inv("1", false, "CHANNEL", "PENDING"),
            inv("2", false, "GROUP", "ACCEPTED"),
            inv("3", false, "CHANNEL", "EXPIRED"),
            inv("4", true, "CHANNEL", "PENDING"),
        )
        Snapshots.save("chat_invites_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #586: карточки-контакты: не в контактах, уже в контактах, своя. */
    @Test fun contacts() {
        val c = { id: String, own: Boolean, user: String, inContacts: Boolean ->
            msg(id, "@" + user, own).copy(contact = ru.spiritus.android.data.ContactInfo(user + "-id", user, "Анна Петрова", null, null, inContacts))
        }
        val msgs = listOf(c("1", false, "anna", false), c("2", false, "boris", true), c("3", true, "anna", false))
        Snapshots.save("chat_contacts_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #327: опрос до голоса, результаты с процентами и список задач. */
    @Test fun polls() {
        val o = { id: String, t: String, v: Long, chosen: Boolean, done: Boolean -> ru.spiritus.android.data.PollOptionResponse(id, t, v, chosen, if (done) "anna" else null) }
        val open = ru.spiritus.android.data.PollResponse("p1", "POLL", "Куда идём в субботу?", anonymous = true,
            options = listOf(o("a", "Кино", 0, false, false), o("b", "Парк", 0, false, false), o("c", "Кафе", 0, false, false)))
        val voted = ru.spiritus.android.data.PollResponse("p2", "POLL", "Во сколько встречаемся?", voters = 7,
            options = listOf(o("a", "В 12:00", 4, true, false), o("b", "В 15:00", 2, false, false), o("c", "В 18:00", 1, false, false)))
        val list = ru.spiritus.android.data.PollResponse("p3", "CHECKLIST", "Покупки",
            options = listOf(o("a", "Хлеб", 0, false, true), o("b", "Молоко", 0, false, false), o("c", "Сыр", 0, false, true)))
        val msgs = listOf(
            msg("1", open.question, false).copy(poll = open),
            msg("2", voted.question, true).copy(poll = voted),
            msg("3", list.question, false).copy(poll = list),
        )
        Snapshots.save("chat_polls_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #329: музыка — карточка трека. */
    @Test fun music() {
        val track = ru.spiritus.android.data.AttachmentResponse(id = "t1", kind = "AUDIO", fileName = "Кино - Группа крови.mp3",
            contentType = "audio/mpeg", sizeBytes = 5_400_000, durationSec = 286)
        val plain = ru.spiritus.android.data.AttachmentResponse(id = "t2", kind = "AUDIO", fileName = "demo_track.ogg",
            contentType = "audio/ogg", sizeBytes = 900_000, durationSec = 62)
        val msgs = listOf(
            msg("1", "", false).copy(attachments = listOf(track)),
            msg("2", "Послушай", true).copy(attachments = listOf(plain)),
        )
        Snapshots.save("chat_music_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    /** #371: голосовое с расшифровкой (раскрыта) и в ожидании. */
    @Test fun voiceTranscript() {
        val done = ru.spiritus.android.data.AttachmentResponse(id = "v1", kind = "VOICE", fileName = "v.ogg", contentType = "audio/ogg", durationSec = 7,
            transcription = ru.spiritus.android.data.TranscriptionResponse("DONE", "Привет! Буду через десять минут, возьми, пожалуйста, хлеб."))
        val pending = ru.spiritus.android.data.AttachmentResponse(id = "v2", kind = "VOICE", fileName = "v.ogg", contentType = "audio/ogg", durationSec = 3,
            transcription = ru.spiritus.android.data.TranscriptionResponse("PENDING"))
        ru.spiritus.android.ui.chat.TranscriptState.request("v1")
        val msgs = listOf(msg("1", "", false).copy(attachments = listOf(done)), msg("2", "", true).copy(attachments = listOf(pending)))
        Snapshots.save("chat_voice_transcript_light", feed(false, null, msgs), 390, background = Theme.palette.chatBg)
    }

    @Test fun channel() {
        val chat = ChatResponse(id = "news", type = "CHANNEL", title = "Новости проекта")
        val msgs = listOf(
            msg("1", "Неделя исправлений: быстрее открывается список чатов.", false, comments = 8),
            msg("2", "Вышла версия для планшетов. Расскажите, что неудобно.", false),
        )
        Snapshots.save("chat_channel", feed(false, chat, msgs), 390, background = Theme.palette.chatBg)
    }

    @Test fun composer() {
        Snapshots.theme(false)
        val c = ComposerView(ctx, RichInput(ctx), object : ComposerActions {
            override fun onTogglePanel() {}
            override fun onAttach() {}
            override fun onSend() {}
            override fun onCancelReply() {}
            override fun onReplyClick() {}
            override fun onRecordStart(mode: String) = false
            override fun onRecordEnd(mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long) {}
            override fun onRecordZones(cancelled: Boolean, locked: Boolean) {}
            override fun onVoiceAskDiscard() {}
        })
        c.setReply(msg("1", "x", false), "Ответ: Анна Котова", "Привет! Посмотришь новые макеты?")
        Snapshots.save("chat_composer", c, 390, background = Theme.palette.chatBg)
    }
}
