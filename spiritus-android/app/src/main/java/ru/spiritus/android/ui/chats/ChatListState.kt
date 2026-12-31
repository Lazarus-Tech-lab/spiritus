package ru.spiritus.android.ui.chats

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatFolderResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.TYPING_SHOW_MS
import ru.spiritus.android.ui.TypingStrings
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Reactive

/**
 * Состояние ленты чатов (перенос `ChatListScreen` на View, #253): кэш → сеть (#100),
 * подгрузка страниц, папки, «печатает…» по SSE (#60), перечитывание по событиям и при
 * возврате на передний план (#48). Живёт столько же, сколько экран с лентой.
 */
class ChatListState(private val vm: MainViewModel, private val context: Context, private val scope: CoroutineScope) : Reactive() {
    var chats by state<List<ChatResponse>>(emptyList()); private set
    var folders by state<List<ChatFolderResponse>>(emptyList()); private set
    var loading by state(true); private set
    var refreshing by state(false); private set
    var loadingMore by state(false); private set
    var errorText by state<String?>(null); private set
    /** #258: счётчик изменений черновиков — строки ленты перерисовывают «Черновик: …». */
    var draftsVersion by state(0L); private set
    /** #253: ленты комментариев каналов, где я владелец или администратор. */
    var threads by state<List<CommentThreadResponse>>(emptyList()); private set
    /** null — «Все», [NO_FOLDER] — «Без папки», иначе id папки. */
    var selectedFolder by state<String?>(null)
    /** chatId → userId → момент, до которого показываем «печатает…». */
    var typingUntil by state<Map<String, Map<String, Long>>>(emptyMap()); private set

    private var nextCursor: String? = null
    private var typingJob: Job? = null

    val typingStrings: TypingStrings = context.resources.let { res ->
        TypingStrings(
            plain = res.getString(R.string.chat_typing),
            named = { name -> res.getString(R.string.chat_typing_named, name) },
            pair = { a, b -> res.getString(R.string.chat_typing_two, a, b) },
            more = { name, n -> res.getQuantityString(R.plurals.chat_typing_and_more, n, name, n) },
            someone = res.getString(R.string.chat_typing_someone),
        )
    }

    /** Видимые чаты выбранной папки. Секретные в общем списке не показываем (открываются из профиля). */
    val visibleChats: List<ChatResponse> by derived({ listOf(chats, selectedFolder) }) {
        chats.filter { chat ->
            if (chat.type == "SECRET") return@filter false
            when (val f = selectedFolder) {
                null -> true
                NO_FOLDER -> chat.chatFolderId == null
                else -> chat.chatFolderId == f
            }
        }
    }

    /** Строки ленты: чаты и — в папке «Все» — комментарии каналов. */
    val rows: List<Any> by derived({ listOf(visibleChats, threads, nextCursor) }) {
        if (selectedFolder == null) withCommentThreads(visibleChats, threads, hasMore) else visibleChats
    }

    fun start() {
        scope.launch { ru.spiritus.android.core.Drafts.changes.collect { draftsVersion = it } }
        scope.launch {
            folders = vm.repo.cachedFolders()
            val cached = vm.repo.cachedChats()
            if (cached.isNotEmpty() && chats.isEmpty()) { chats = cached; loading = false }
            loadHead()
        }
        scope.launch {
            vm.repo.removedChats.collect { id ->
                chats = withoutChat(chats, id)
                loadHead()
            }
        }
        scope.launch {
            SseHub.events.collect { event ->
                if (event is SseHub.SseEvent.Chat && event.payload.type == ChatEventPayload.CHAT_TYPING) {
                    val chatId = event.payload.chatId
                    val actorId = event.payload.actorId
                    if (chatId != null && actorId != vm.selfUser.value?.id) {
                        typingUntil = typingUntil + (chatId to (typingUntil[chatId].orEmpty() + (actorId to System.currentTimeMillis() + TYPING_SHOW_MS)))
                        scheduleTypingExpiry()
                    }
                    return@collect
                }
                delay(400)
                val updatedId = (event as? SseHub.SseEvent.Chat)?.payload
                    ?.takeIf { it.type == ChatEventPayload.CHAT_UPDATED }?.chatId
                val had = updatedId != null && chats.any { it.id == updatedId }
                loadHead()
                // #605: бывший участник — чата в полной ленте больше нет, чистим и кэш.
                if (had && updatedId != null && nextCursor == null && chats.none { it.id == updatedId }) vm.repo.forgetChat(updatedId)
            }
        }
        scope.launch {
            var seen = 0L
            SseHub.foregroundTick.collect { tick ->
                if (tick > seen) {
                    val first = seen == 0L
                    seen = tick
                    if (!first) loadHead()
                }
            }
        }
        scope.launch {
            vm.selfUser.collect { if (it != null && chats.isEmpty()) loadHead() }
        }
    }

    suspend fun loadHead() {
        errorText = null
        try {
            val head = vm.repo.loadChatHead()
            chats = head.chats
            nextCursor = head.nextCursor
            // Сервер без этого метода или сбой сети — оставляем прежние строки.
            if (nextCursor != null || chats.any { it.type == "CHANNEL" && (it.role == "OWNER" || it.role == "ADMIN") }) runCatching { vm.api.commentThreads() }.onSuccess { threads = it }
            else threads = emptyList()
            runCatching { vm.repo.refreshFolders() }.onSuccess { folders = it }
            if (selectedFolder != null && selectedFolder != NO_FOLDER && folders.none { it.id == selectedFolder }) selectedFolder = null
        } catch (e: Exception) {
            android.util.Log.e("SpiritusChats", "loadHead failed", e)
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
            refreshing = false
        }
    }

    fun refresh() {
        refreshing = true
        scope.launch { loadHead() }
    }

    fun retry() {
        loading = true
        scope.launch { loadHead() }
    }

    fun loadMore() {
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val page = vm.repo.loadMoreChats(cursor, chats)
                chats = page.chats
                nextCursor = page.nextCursor
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingMore = false
            }
        }
    }

    val hasMore: Boolean get() = nextCursor != null

    private fun scheduleTypingExpiry() {
        typingJob?.cancel()
        typingJob = scope.launch {
            while (true) {
                val next = typingUntil.values.flatMap { it.values }.minOrNull() ?: return@launch
                delay((next - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                val now = System.currentTimeMillis()
                typingUntil = typingUntil.mapValues { (_, byUser) -> byUser.filterValues { it > now } }.filterValues { it.isNotEmpty() }
            }
        }
    }

    // ---------- Действия над чатом ----------

    fun markRead(chat: ChatResponse) = scope.launch {
        runCatching { vm.api.markRead(chat.id, java.time.Instant.now().toString()) }
        loadHead()
    }

    /** Закрепить/открепить; [onError] — текст ошибки сервера (лимит закреплённых, #254). */
    fun togglePin(chat: ChatResponse, onError: (String) -> Unit) = scope.launch {
        runCatching { if (chat.isPinned) vm.api.unpinChat(chat.id) else vm.api.pinChat(chat.id) }
            .onFailure { onError(apiErrorText(context, it)) }
        loadHead()
    }

    fun toggleMute(chat: ChatResponse) = scope.launch {
        runCatching { vm.api.updateNotificationSettings(chat.id, muted = !chat.isMuted()) }
        loadHead()
    }

    fun assignFolder(chat: ChatResponse, folderId: String?) = scope.launch {
        runCatching { vm.api.assignFolder(chat.id, folderId) }
        loadHead()
    }

    companion object {
        const val NO_FOLDER = "none"
    }
}

/** #605: список без чата [id]. */
fun withoutChat(chats: List<ChatResponse>, id: String): List<ChatResponse> = chats.filter { it.id != id }
