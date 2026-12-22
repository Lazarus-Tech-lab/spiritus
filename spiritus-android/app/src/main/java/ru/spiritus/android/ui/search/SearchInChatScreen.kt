package ru.spiritus.android.ui.search

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.legacy.legacyMediaViewer
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.ChatMediaPane
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.openFile
import ru.spiritus.android.ui.setSecureWindow
import ru.spiritus.android.ui.widgets.topBar

/**
 * Поиск по чату (перенос `SearchInChatScreen`): текст — поиском на сервере, в SECRET — локально
 * по расшифрованной истории (#69: FLAG_SECURE, пока экран открыт); без запроса — вложения чата.
 * Тап по результату открывает чат с подсветкой сообщения. #157: стартовый запрос (#тег).
 */
class SearchInChatScreen(private val chatId: String, private val initialQuery: String) : AppScreen() {
    override val dest: Dest get() = Dest.SearchInChat(chatId, initialQuery)
    private lateinit var field: EditText
    private lateinit var results: LinearLayout
    private lateinit var media: ChatMediaPane
    private lateinit var resultsScroll: ScrollView
    private var chat: ChatResponse? = null
    private var job: Job? = null
    private var key: ByteArray? = null

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.redesign_search_in_chat), onBack = { close() })
        vbox {
            bg { it.bg }
            pad(16.dp, 4.dp, 16.dp, 8.dp)
            field = add(textField(context, string(R.string.chat_search_hint)), MATCH, 48.dp)
        }
        val box = FrameLayout(context)
        addView(box, LinearLayout.LayoutParams(MATCH, 0, 1f))
        resultsScroll = ScrollView(context).apply { insetsPadding(bottom = true) }
        results = context.vbox { pad(12.dp, 8.dp, 12.dp, 16.dp) }
        resultsScroll.addView(results)
        box.addView(resultsScroll, FrameLayout.LayoutParams(MATCH, MATCH))
        media = ChatMediaPane(context, vm, scope,
            onOpenImage = { a, all -> app.overlays.show(legacyMediaViewer(context, vm, all, a, key) { app.toast(it) }) },
            onOpenFile = { a -> launch { runCatching { openFile(context, downloadPossiblyDecrypted(context, vm, a.id, a.fileName.ifBlank { a.id }, key), a.contentType) } } })
        media.themed { p -> setBackgroundColor(p.bg) }
        box.addView(ScrollView(context).apply { addView(media); insetsPadding(bottom = true) }, FrameLayout.LayoutParams(MATCH, MATCH))
        field.setText(initialQuery)
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) = search(e.toString().trim())
        })
        if (initialQuery.isBlank()) field.post { showKeyboard(field) }
    }

    private var started = false
    override fun onShown() {
        if (started) return
        started = true
        launch {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull()
            if (chat?.type == "SECRET") {
                setSecureWindow(context as? android.app.Activity, true)
                key = vm.currentServer.value?.id?.let { SecretSession(vm.sessions, it) }?.sessionKey(chatId)
                media.secretKey = key
            }
            media.setChat(chatId)
            search(field.text.toString().trim())
        }
    }

    override fun onDestroy() {
        if (chat?.type == "SECRET") setSecureWindow(context as? android.app.Activity, false)
    }

    private fun search(q: String) {
        job?.cancel()
        val searching = q.isNotBlank()
        resultsScroll.visible = searching
        (media.parent as View).visible = !searching
        if (!searching) return
        results.removeAllViews()
        results.addView(context.progress(), LinearLayout.LayoutParams(36.dp, 36.dp).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = 24.dp })
        job = launch {
            delay(300)
            val found: List<MessageResponse> = try {
                if (chat?.type == "SECRET") secretSearch(q) else vm.api.searchMessages(chatId, q, null, 50).items
            } catch (e: Exception) {
                show(emptyList(), apiErrorText(context, e)); return@launch
            }
            show(found, string(R.string.chat_no_results))
        }
    }

    /** SECRET: сервер видит только шифротекст — ищем по расшифрованной истории (до 5 страниц). */
    private suspend fun secretSearch(q: String): List<MessageResponse> {
        val k = key ?: return emptyList()
        val acc = ArrayList<MessageResponse>()
        var before: String? = null
        repeat(5) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            if (raw.isEmpty()) return acc
            acc += raw.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }
                .map { m -> if (m.nonce != null) m.copy(body = SecretCrypto.decryptText(k, m.nonce, m.body) ?: m.body) else m }
                .filter { TextStyles.strip(it.body ?: "").contains(q, ignoreCase = true) }
            if (raw.size < 100) return acc
            before = raw.first().createdAt
        }
        return acc
    }

    private fun show(list: List<MessageResponse>, emptyText: String) {
        results.removeAllViews()
        if (list.isEmpty()) results.addView(context.emptyState(emptyText))
        val locale = localeOf(context)
        val self = vm.selfUser.value?.id
        for (m in list.sortedByDescending { it.createdAt }) results.vbox {
            pad(16.dp, 10.dp, 16.dp, 10.dp)
            themed { p -> background = roundRect(p.bg, 16f.dp) }
            val author = if (m.senderId == self) string(R.string.chat_you) else chat?.participants?.firstOrNull { it.userId == m.senderId }?.displayName ?: ""
            text(listOf(author, formatFullDateTime(m.createdAt, locale)).filter { it.isNotBlank() }.joinToString(" · "), Type.Caption) { color { it.muted } }
            text(if (m.deleted) string(R.string.chat_deleted_message) else TextStyles.strip(m.body.orEmpty()), Type.Body) {
                maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
            }
            clickable(16f.dp) { app.replace(this@SearchInChatScreen, Dest.Chat(chatId, m.id)) }
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = 8.dp
        }
        Theme.apply(results)
    }

}
