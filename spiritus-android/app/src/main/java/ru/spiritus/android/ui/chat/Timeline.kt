package ru.spiritus.android.ui.chat

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ru.spiritus.android.core.LruMemo
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.TYPING_SHOW_MS
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Reactive

/**
 * Состояние ленты чата: история (cache-first, #100), пагинация вверх, обновление по SSE и опросом,
 * секретная сессия (E2EE) и расшифровка. Живёт, пока открыт чат. Позицию прокрутки при вставке
 * старых страниц держит сам RecyclerView — якорь по id видимого сообщения (#98).
 */
class Timeline(private val vm: MainViewModel, val chatId: String, private val context: Context, private val scope: CoroutineScope) : Reactive() {
    var chat by state<ChatResponse?>(null)
    var secretKey by state<ByteArray?>(null); private set
    var messages by state<List<MessageResponse>>(emptyList())
    var loading by state(true); private set
    var loadingOlder by state(false); private set
    var reachedStart by state(false); private set
    var errorText by state<String?>(null); private set
    /** Кто сейчас печатает: userId → момент, до которого показываем «печатает…» (#4). */
    var typingUntil by state<Map<String, Long>>(emptyMap()); private set

    private var session: SecretSession? = null
    private var typingJob: Job? = null
    val isSecret: Boolean get() = chat?.type == "SECRET"
    private val selfId: String? get() = vm.selfUser.value?.id

    // #206: расшифрованные тела по (nonce, шифротекст) — не расшифровываем ленту заново на каждое изменение.
    private val decrypted = LruMemo<String, String?>(2_000)
    private var decryptedFor: ByteArray? = null

    private fun decrypt(key: ByteArray, nonce: String?, body: String?): String? {
        if (decryptedFor !== key) { decrypted.clear(); decryptedFor = key }
        if (nonce == null || body == null) return SecretCrypto.decryptText(key, nonce, body)
        return decrypted.getOrPut("$nonce|$body") { SecretCrypto.decryptText(key, nonce, body) }
    }

    /** Сообщение для показа: в SECRET тело и цитата расшифрованы (у цитаты свой nonce, #8). */
    fun plain(m: MessageResponse): MessageResponse {
        val key = secretKey
        if (!isSecret || key == null) return m
        val reply = m.replyTo?.let { r -> if (r.nonce != null && r.body != null) r.copy(body = decrypt(key, r.nonce, r.body) ?: "") else r }
        return m.copy(body = decrypt(key, m.nonce, m.body) ?: m.body, replyTo = reply)
    }

    /** Тело строки очереди исходящих: в SECRET она хранится зашифрованной. */
    fun plainBody(nonce: String?, body: String?): String? {
        val key = secretKey
        return if (nonce != null && key != null) decrypt(key, nonce, body) else body
    }

    /** Лента для показа: без удалённых и служебных hello. */
    val display: List<MessageResponse> by derived({ listOf(messages, secretKey, isSecret) }) {
        messages.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }.map { plain(it) }
    }

    fun start() {
        scope.launch {
            vm.currentServer.collectLatest { server ->
                session = server?.id?.let { SecretSession(vm.sessions, it) }
                learnSecret()
            }
        }
        scope.launch { loadInitial() }
        scope.launch { SseHub.events.collect { onSse(it) } }
        scope.launch {
            // #48 (страховка): возврат на передний план — перечитать сведения и новые сообщения.
            var seen = 0L
            SseHub.foregroundTick.collect { tick ->
                if (tick > seen) {
                    val first = seen == 0L
                    seen = tick
                    if (!first) { refreshChatInfo(); quietly { fetchNewer() } }
                }
            }
        }
        // Опрос, пока SSE не подключён.
        scope.launch {
            SseHub.connectionState.collectLatest { st ->
                while (st != SseConnectionState.CONNECTED) { delay(20_000); quietly { fetchNewer() } }
            }
        }
    }

    /** Ошибка сети не важна (повторим по следующему событию); отмену корутины не глотаем. */
    private suspend fun quietly(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private fun markReadUpTo(iso: String?) {
        if (iso != null) scope.launch { runCatching { vm.api.markRead(chatId, iso) } }
    }

    suspend fun loadInitial() {
        if (messages.isEmpty()) {
            if (chat == null) chat = vm.repo.cachedChatInfo(chatId)
            val cached = vm.repo.cachedMessages(chatId)
            if (cached.isNotEmpty() && messages.isEmpty()) { messages = cached; loading = false }
            learnSecret()
        }
        try {
            refreshChatInfo()
            val page = vm.repo.refreshHistory(chatId, messages)
            messages = page.messages
            if (page.fetched < PAGE) reachedStart = true
            markReadUpTo(messages.lastOrNull()?.createdAt)
            errorText = null
            learnSecret()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // #100: при наличии кэша ошибку сети не показываем — тихо обновимся при следующей связи.
            if (messages.isEmpty()) errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
        sendHelloIfNeeded()
    }

    fun retry() {
        loading = true
        errorText = null
        scope.launch { loadInitial() }
    }

    /** После «Очистить историю» (#7): иначе [mergeTimeline] оставил бы старые сообщения. */
    suspend fun reloadFromScratch() {
        messages = emptyList()
        reachedStart = false
        vm.repo.cacheMessages(chatId, emptyList())
        loadInitial()
    }

    fun loadOlder(onError: (String) -> Unit = {}) {
        if (loadingOlder || reachedStart || loading || messages.isEmpty()) return
        loadingOlder = true
        scope.launch { olderPage()?.let(onError) }
    }

    /** Догрузить страницу вверх; возвращает текст ошибки или null. */
    suspend fun olderPage(): String? {
        val first = messages.firstOrNull()?.createdAt ?: return null
        loadingOlder = true
        try {
            val raw = vm.repo.history(chatId, before = first, limit = PAGE)
            val known = messages.mapTo(HashSet()) { it.id }
            val older = raw.filter { it.id !in known }
            if (older.isEmpty() || raw.size < PAGE) reachedStart = true
            if (older.isNotEmpty()) {
                messages = older + messages
                learnSecret()
                vm.repo.cacheMessages(chatId, messages)
            }
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return apiErrorText(context, e)
        } finally {
            loadingOlder = false
        }
    }

    /** Новые сообщения после последнего известного; false — лента пуста, нужна полная загрузка. */
    suspend fun fetchNewer(): Boolean {
        val after = messages.lastOrNull()?.createdAt ?: return false
        val fresh = vm.repo.history(chatId, after = after, limit = PAGE)
        if (fresh.isEmpty()) return true
        append(fresh)
        // Пришло сообщение — автор больше не «печатает».
        typingUntil = typingUntil - fresh.mapTo(HashSet()) { it.senderId }
        markReadUpTo(messages.lastOrNull()?.createdAt)
        return true
    }

    /** Добавить в конец без дублей (ответ на отправку, новые сообщения). */
    suspend fun append(fresh: List<MessageResponse>) {
        val known = messages.mapTo(HashSet()) { it.id }
        val add = fresh.filter { it.id !in known }
        if (add.isEmpty()) return
        messages = messages + add
        learnSecret()
        vm.repo.cacheMessages(chatId, messages)
    }

    fun replace(m: MessageResponse) {
        messages = messages.map { if (it.id == m.id) m else it }
        scope.launch { vm.repo.cacheMessages(chatId, messages) }
    }

    suspend fun refreshChatInfo() {
        try {
            vm.repo.refreshChat(chatId).let { chat = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        learnSecret()
        sendHelloIfNeeded()
    }

    private suspend fun onSse(event: SseHub.SseEvent) {
        when (event) {
            is SseHub.SseEvent.Notification -> if (event.payload.chatId == chatId) catchUp()
            is SseHub.SseEvent.Chat -> if (event.payload.chatId == chatId || event.payload.type == ChatEventPayload.USER_UPDATED) onChatEvent(event.payload)
            is SseHub.SseEvent.Connected -> quietly { fetchNewer() }
            else -> Unit
        }
    }

    private suspend fun catchUp() { if (!quietly { fetchNewer() }) loadInitial() }

    private suspend fun onChatEvent(e: ChatEventPayload) {
        when (e.type) {
            // #48: приходит только автору — его другим устройствам; своё отсекаем по id.
            ChatEventPayload.MESSAGE_CREATED -> if (messages.none { it.id == e.messageId }) catchUp()
            ChatEventPayload.CHAT_UPDATED, ChatEventPayload.USER_UPDATED -> refreshChatInfo()
            ChatEventPayload.MESSAGE_UPDATED, ChatEventPayload.MESSAGE_DELETED, ChatEventPayload.MESSAGE_REACTIONS -> {
                val id = e.messageId ?: return
                if (messages.any { it.id == id }) quietly { replace(vm.repo.message(chatId, id)); true }
                if (chat?.pinnedMessage?.id == id) refreshChatInfo()
            }
            ChatEventPayload.CHAT_READ -> if (e.actorId != selfId) quietly {
                // Галочки считает сервер: перечитываем последнюю страницу и подменяем известные сообщения.
                val byId = vm.repo.history(chatId, limit = PAGE).associateBy { it.id }
                messages = messages.map { byId[it.id] ?: it }
                vm.repo.cacheMessages(chatId, messages)
                true
            }
            ChatEventPayload.CHAT_TYPING -> if (e.actorId != selfId) {
                typingUntil = typingUntil + (e.actorId to System.currentTimeMillis() + TYPING_SHOW_MS)
                typingJob?.cancel()
                typingJob = scope.launch {
                    // «Печатает…» гаснет сам, если новых событий нет.
                    while (typingUntil.isNotEmpty()) {
                        delay((typingUntil.values.min() - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                        val now = System.currentTimeMillis()
                        typingUntil = typingUntil.filterValues { it > now }
                    }
                }
            }
        }
    }

    // ---------- SECRET ----------

    /** Заучить ключ собеседника из hello и вывести ключ сессии. */
    private fun learnSecret() {
        val s = session ?: return
        if (!isSecret) return
        s.learnFromMessages(chatId, messages)
        val k = s.sessionKey(chatId)
        // Тот же ключ — та же ссылка: иначе сбрасывался бы кэш расшифровки.
        if (k == null || secretKey?.contentEquals(k) != true) secretKey = k
    }

    private var sendingHello = false

    /** Свой hello — один раз: его nonce несёт наш публичный ключ. */
    private suspend fun sendHelloIfNeeded() {
        val s = session ?: return
        val me = selfId ?: return
        if (!isSecret || loading || sendingHello || s.isHelloSent(chatId)) return
        if (messages.any { it.senderId == me && it.nonce?.startsWith("v1.hello.") == true }) return
        sendingHello = true
        try {
            quietly {
                val enc = SecretCrypto.encryptText(s.selfKey(chatId), "hello")
                val msg = vm.api.sendMessage(chatId, enc.bodyBase64, null, null, nonce = s.helloNonce())
                s.markHelloSent(chatId)
                append(listOf(msg))
                true
            }
        } finally {
            sendingHello = false
        }
    }

    private companion object { const val PAGE = 50 }
}
