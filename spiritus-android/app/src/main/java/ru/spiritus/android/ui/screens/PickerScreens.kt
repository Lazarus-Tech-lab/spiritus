package ru.spiritus.android.ui.screens

import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.PendingShare
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.findActivity
import ru.spiritus.android.ui.formatFullDateTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.showKeyboard
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.PersonRow
import ru.spiritus.android.ui.widgets.RowsAdapter
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.list
import ru.spiritus.android.ui.widgets.onTextChanged
import ru.spiritus.android.ui.widgets.page
import ru.spiritus.android.ui.widgets.titleFor

/** Поле поиска-«таблетка» под шапкой. */
fun LinearLayout.searchField(hint: CharSequence, onChange: (String) -> Unit): EditText =
    add(textField(context, hint), MATCH, 48.dp) {
        margins(16.dp, 4.dp, 16.dp, 8.dp)
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setSingleLine()
        onTextChanged(onChange)
    }

/** Выбор чата: «Переслать в…» и «Поделиться». Страницы подгружаются при прокрутке. */
abstract class ChatPickerScreen : AppScreen() {
    protected abstract val title: String
    protected open val subtitle: String? get() = null
    protected open fun accepts(c: ChatResponse): Boolean = true
    protected abstract fun onPick(c: ChatResponse)
    /** Чат, на который уже нажали: показываем прогресс. */
    protected var busyId: String? = null
        set(value) { field = value; adapter.refresh() }

    private lateinit var state: StateFrame
    private var cursor: String? = null
    private var loading = false
    private val adapter: RowsAdapter<ChatResponse, PersonRow> = RowsAdapter({ it.id }, { parent, item ->
        PersonRow(parent.context, 44, 62).apply {
            trailing.addView(parent.context.progress(), 22.dp, 22.dp)
            setOnClickListener { if (busyId == null) item()?.let { onPick(it) } }
        }
    }) { row, c ->
        row.bind(c, vm, scope)
        row.trailing.visibility = if (busyId == c.id) View.VISIBLE else View.GONE
    }

    override fun build(): View = page(title) { bar ->
        bar.setSubtitle(subtitle)
        state = add(StateFrame(context, context.list(adapter) { if (cursor != null) load() }.apply { insetsPadding(bottom = true) }), MATCH, 0) { weight = 1f }
        load()
    }

    private fun load() {
        if (loading) return
        loading = true
        launch {
            try {
                val page = vm.api.chats(cursor, 50)
                cursor = page.nextCursor
                adapter.items = (adapter.items + page.items.filter { accepts(it) }).distinctBy { it.id }
                if (adapter.items.isEmpty() && cursor == null) state.empty(string(R.string.redesign_chats_empty)) else state.content()
            } catch (e: Exception) {
                if (adapter.items.isEmpty()) state.error(apiErrorText(context, e)) { state.loading(); load() }
                else app.toast(apiErrorText(context, e))
            } finally {
                loading = false
            }
        }
    }
}

class ForwardPickerScreen(override val dest: Dest.ForwardPicker) : ChatPickerScreen() {
    override val title: String get() = string(R.string.chat_forward_to)
    override fun accepts(c: ChatResponse) = c.canPost

    override fun onPick(c: ChatResponse) {
        busyId = c.id
        launch {
            var first: Exception? = null
            for (id in dest.sourceMessageIds) {
                try { vm.api.forwardMessage(c.id, id) } catch (e: Exception) { if (first == null) first = e }
            }
            busyId = null
            val err = first
            if (err != null) app.toast(apiErrorText(context, err)) else app.replaceRoot(Dest.Chat(c.id))
        }
    }
}

class SharePickerScreen : ChatPickerScreen() {
    override val dest: Dest get() = Dest.SharePicker
    override val title: String get() = string(R.string.share_title)
    override val subtitle: String? get() = PendingShare.pending?.let {
        if (it.uris.isNotEmpty()) string(R.string.share_files_count, it.uris.size) else it.text
    }
    override fun accepts(c: ChatResponse) = c.canPost

    override fun onPick(c: ChatResponse) {
        val share = PendingShare.pending ?: run { close(); return }
        PendingShare.target = c.id to share
        PendingShare.pending = null
        app.replaceRoot(Dest.Chat(c.id))
    }

    override fun onDestroy() { PendingShare.pending = null }
}

/** Глобальный поиск: чаты (по названию и никнейму) и люди. */
class GlobalSearchScreen : AppScreen() {
    override val dest: Dest get() = Dest.GlobalSearch
    private sealed interface Row {
        data class Header(val title: String) : Row
        data class Chat(val c: ChatResponse) : Row
        data class User(val u: UserResponse) : Row
    }

    private lateinit var state: StateFrame
    private lateinit var field: EditText
    private var chats: List<ChatResponse> = emptyList()
    private var users: List<UserResponse> = emptyList()
    private var searched = false
    private var error: String? = null
    private var job: Job? = null

    private val adapter = RowsAdapter<Row, PersonRow>({
        when (it) { is Row.Header -> "h_" + it.title; is Row.Chat -> "c_" + it.c.id; is Row.User -> "u_" + it.u.id }
    }, { parent, item ->
        PersonRow(parent.context).apply {
            setOnClickListener {
                hideKeyboard(this)
                when (val r = item()) {
                    is Row.Chat -> open(Dest.Chat(r.c.id))
                    is Row.User -> open(Dest.UserProfile(r.u.id))
                    else -> Unit
                }
            }
        }
    }) { row, r ->
        val header = r is Row.Header
        row.isClickable = !header
        row.minimumHeight = if (header) 40.dp else 68.dp
        row.avatar.visibility = if (header) View.GONE else View.VISIBLE
        when (r) {
            is Row.Header -> { row.name.text = r.title; row.setSub(null) }
            is Row.Chat -> row.bind(r.c, vm, scope, r.c.lastMessage?.body?.takeIf { r.c.lastMessage.nonce == null }?.let { TextStyles.strip(it) })
            is Row.User -> row.bind(r.u, vm, scope)
        }
    }

    override fun build(): View = page(string(R.string.global_search_title), ime = true) {
        field = searchField(string(R.string.global_search_hint)) { search() }
        state = add(StateFrame(context, context.list(adapter).apply { insetsPadding(bottom = true) }), MATCH, 0) { weight = 1f }
        render()
        launch { runCatching { vm.api.chats(null, 100) }.onSuccess { chats = it.items; render() }.onFailure { error = apiErrorText(context, it); render() } }
        showKeyboard(field)
    }

    private fun query() = field.text.toString().trim().removePrefix("@")

    private fun search() {
        job?.cancel()
        users = emptyList(); searched = false
        render()
        val q = query()
        if (q.isBlank()) return
        job = launch {
            delay(350)
            runCatching { vm.api.searchUsers(q) }
                .onSuccess { users = it; error = null }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = apiErrorText(context, it) }
            searched = true
            render()
        }
    }

    private fun render() {
        if (!::state.isInitialized) return
        val q = query()
        val selfId = vm.selfUser.value?.id
        // Секретные чаты скрыты и здесь — как и в общем списке, только через профиль.
        val matched = if (q.isBlank()) emptyList() else chats.filter { c ->
            c.type != "SECRET" && (c.titleFor(context, selfId).contains(q, true) || c.participants.any { it.username.contains(q, true) })
        }
        val rows = ArrayList<Row>()
        if (matched.isNotEmpty()) { rows += Row.Header(string(R.string.chats_title)); matched.mapTo(rows) { Row.Chat(it) } }
        // #250: заголовок «Люди» — только когда есть кого показать.
        if (users.isNotEmpty()) { rows += Row.Header(string(R.string.redesign_people)); users.mapTo(rows) { Row.User(it) } }
        adapter.items = rows
        val err = error
        when {
            q.isBlank() -> state.empty(string(R.string.redesign_search_prompt))
            rows.isNotEmpty() -> state.content()
            !searched -> state.loading()
            err != null -> state.error(err) { search() }
            else -> state.empty(string(R.string.search_no_results_global))
        }
    }
}

/** Поиск по сообщениям чата с фильтрами по типу; в SECRET — по расшифрованной истории на устройстве. */
class SearchInChatScreen(override val dest: Dest.SearchInChat) : AppScreen() {
    private val chatId get() = dest.chatId
    private lateinit var state: StateFrame
    private lateinit var field: EditText
    private var mode = 0
    private var chat: ChatResponse? = null
    private var secret: SecretSession? = null
    /** Поиск по скачанной истории: SECRET или сломанный серверный поиск (HTTP 5xx). */
    private var local = false
    private var cursor: String? = null
    private var before: String? = null
    private var ended = false
    private var loading = false
    private var job: Job? = null

    private val adapter = RowsAdapter<MessageResponse, ResultRow>({ it.id }, { parent, item ->
        ResultRow(parent.context).apply {
            setOnClickListener { item()?.let { hideKeyboard(this); app.replace(this@SearchInChatScreen, Dest.Chat(chatId, it.id)) } }
        }
    }) { row, m -> row.bind(m) }

    override fun build(): View = page(string(R.string.redesign_search_in_chat), ime = true) {
        field = searchField(string(R.string.global_search_hint)) { q -> job?.cancel(); job = launch { delay(400); start(q) } }
        val chips = listOf(R.string.redesign_search_text, R.string.chat_filter_media, R.string.chat_filter_links, R.string.chat_filter_documents)
        add(ChipRow(context, chips.map { string(it) }, 0) { i -> mode = i; field.visibility = if (i == 0) View.VISIBLE else View.GONE; start(field.text.toString()) }) {
            margins(16.dp, 0, 8.dp, 0)
        }
        state = add(StateFrame(context, context.list(adapter) { if (!ended) load() }.apply { insetsPadding(bottom = true) }), MATCH, 0) { weight = 1f }
        state.loading()
        launch {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull()
            // #69: поиск показывает открытый текст SECRET-сообщений — FLAG_SECURE, пока экран открыт.
            if (chat?.type == "SECRET") {
                local = true
                updateSecureFlag(true)
                vm.currentServer.value?.id?.let { secret = SecretSession(vm.sessions, it) }
            }
            if (dest.query.isNotBlank()) field.setText(dest.query) else { showKeyboard(field); start("") }
        }
    }

    override fun onShown() = updateSecureFlag(chat?.type == "SECRET")
    override fun onHidden() = updateSecureFlag(false)

    private fun updateSecureFlag(on: Boolean) {
        val w = context.findActivity()?.window ?: return
        if (on) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun start(q: String) {
        cursor = null; before = null; ended = false
        generation++
        loading = false
        adapter.items = emptyList()
        if (mode == 0 && q.isBlank()) { ended = true; state.empty(string(R.string.redesign_search_prompt)); return }
        state.loading()
        load()
    }

    private var generation = 0

    private fun load() {
        if (loading || ended) return
        loading = true
        val gen = generation
        val q = field.text.toString().trim()
        launch {
            try {
                val found = when {
                    mode > 0 -> loadType(TYPES[mode])
                    local -> loadLocal(q)
                    else -> try {
                        vm.api.searchMessages(chatId, q, cursor, 50).also { cursor = it.nextCursor; ended = it.nextCursor == null }.items
                    } catch (e: ApiException) {
                        if (e.status !in 500..599) throw e
                        local = true
                        loadLocal(q)
                    }
                }
                if (gen != generation) return@launch
                adapter.items = (adapter.items + found).distinctBy { it.id }
                loading = false
                if (adapter.items.isNotEmpty()) state.content()
                else if (ended) state.empty(string(R.string.chat_no_results))
                else load()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                loading = false
                ended = true
                if (adapter.items.isEmpty()) state.error(apiErrorText(context, e)) { start(q) } else app.toast(apiErrorText(context, e))
            }
        }
    }

    private suspend fun loadType(type: String): List<MessageResponse> {
        val items = vm.api.history(chatId, before = before, type = type, limit = 50)
        before = items.minOfOrNull { it.createdAt } ?: before
        ended = items.size < 50
        return items.sortedByDescending { it.createdAt }
    }

    private suspend fun loadLocal(q: String): List<MessageResponse> {
        val out = ArrayList<MessageResponse>()
        repeat(3) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            if (raw.isEmpty()) { ended = true; return@repeat }
            secret?.learnFromMessages(chatId, raw)
            val key = secret?.sessionKey(chatId)
            val plain = raw.map { m ->
                if (key != null && m.nonce != null) m.copy(body = SecretCrypto.decryptText(key, m.nonce, m.body) ?: m.body) else m
            }
            // По тексту без разметки (#148): «**привет**» находится по «привет».
            out += plain.filter { TextStyles.strip(it.body.orEmpty()).contains(q, ignoreCase = true) }
            before = raw.minOf { it.createdAt }
            if (raw.size < 100) ended = true
            if (ended) return out.sortedByDescending { it.createdAt }
        }
        return out.sortedByDescending { it.createdAt }
    }

    private inner class ResultRow(context: android.content.Context) : LinearLayout(context) {
        private val author: TextView
        private val body: TextView
        private val time: TextView

        init {
            orientation = VERTICAL
            setPadding(20.dp, 10.dp, 20.dp, 10.dp)
            author = text(null, Type.Section) { singleLine() }
            body = text(null, Type.Menu, MATCH) { maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END; margins(top = 3.dp) }
            time = text(null, Type.Caption) { color { it.muted }; margins(top = 4.dp) }
            author.color { it.link }
            themed { p -> background = rippleBg(null, 0f, p.ripple) }
        }

        fun bind(m: MessageResponse) {
            author.text = chat?.participants?.firstOrNull { it.userId == m.senderId }?.displayName.orEmpty()
            body.text = if (m.deleted) string(R.string.chat_deleted_message) else buildString {
                // #171: у стикера имя файла не показываем.
                m.attachments.forEach { a -> if (isNotEmpty()) append('\n'); append(if (a.isSticker) string(R.string.chat_preview_sticker) else a.fileName) }
                if (!m.body.isNullOrBlank()) { if (isNotEmpty()) append('\n'); append(TextStyles.strip(m.body)) }
            }
            time.text = formatFullDateTime(m.createdAt, localeOf(context))
        }
    }

    private companion object { val TYPES = listOf("TEXT", "MEDIA", "LINKS", "DOCUMENTS") }
}
