package ru.spiritus.android.ui.chat

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import ru.spiritus.android.ui.filterForTopic
import ru.spiritus.android.ui.withIncoming
import ru.spiritus.android.ui.withUpdated
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Reactive
import ru.spiritus.android.ui.requiresSecureFlag

private const val PAGE = 50
private const val MAX_READ_REFRESH = 100 // серверный потолок limit истории

/** #678: сколько сообщений перечитать по `chat.read`, чтобы обновить `readCount` у всех загруженных постов. */
internal fun readRefreshLimit(loaded: Int): Int = loaded.coerceIn(PAGE, MAX_READ_REFRESH)

/**
 * Лента чата (перенос `ChatTimelineState` на View, #253): история, пагинация вверх, обновление
 * по SSE и опросом, секретная сессия (E2EE) и расшифровка. Кэш между заходами — Room (#100):
 * при открытии показываем сохранённое, сеть догоняет фоном.
 */
class ChatTimeline(
    private val vm: MainViewModel,
    val chatId: String,
    private val context: Context,
    private val scope: CoroutineScope,
    /** #424: лента одной темы форума (null — вся лента чата). Лента темы живёт только в памяти. */
    val topicId: String? = null,
    /** #424: подсказка из Dest — лента General (до загрузки темы). */
    private val generalHint: Boolean = false,
) : Reactive() {
    /** #424: сведения о теме (название, закрыта ли, General) — подгружаются в [loadInitial]. */
    var topic by state<ru.spiritus.android.data.TopicResponse?>(null)
    /** #424: лента — General (его сообщения приходят с topicId=null). */
    val topicGeneral: Boolean get() = topic?.general ?: generalHint

    /** #679: счётчик непрочитанных темы, снятый при входе до отметки прочтения. */
    var entryTopicUnread: Long? = null
        private set
    /** #679: первая загрузка завершена (успешно или нет) — границу непрочитанного можно фиксировать. */
    var entryDone by state(false)
        private set

    suspend fun refreshTopic() {
        val id = topicId ?: return
        runCatching { vm.api.topics(chatId) }.getOrNull()?.firstOrNull { it.id == id }?.let { topic = it }
    }

    private suspend fun cacheNow() { if (topicId == null) vm.repo.cacheMessages(chatId, messages) }
    var chat by state<ChatResponse?>(null)
    var secretSession by state<SecretSession?>(null); private set
    var secretKey by state<ByteArray?>(null); private set
    var messages by state<List<MessageResponse>>(emptyList())
    var loading by state(true); private set
    var loadingOlder by state(false); private set
    var reachedStart by state(false); private set
    var errorText by state<String?>(null)
    /** Кто печатает: userId → момент, до которого показываем «печатает…» (#4). */
    var typingUntil by state<Map<String, Long>>(emptyMap()); private set

    val typingUserIds: List<String> get() = typingUntil.keys.toList()
    val isSecretChat: Boolean get() = requiresSecureFlag(chat?.type)

    // #206: расшифрованные тела по (nonce, шифротекст) — ленту целиком повторно не расшифровываем.
    private val decrypted = LruMemo<String, String?>(2_000)
    private var decryptedFor: ByteArray? = null

    private fun decryptCached(key: ByteArray, nonce: String?, body: String?): String? {
        if (decryptedFor !== key) { decrypted.clear(); decryptedFor = key }
        if (nonce == null || body == null) return SecretCrypto.decryptText(key, nonce, body)
        return decrypted.getOrPut("$nonce|$body") { SecretCrypto.decryptText(key, nonce, body) }
    }

    /** Лента для показа: в SECRET тела расшифрованы, служебные hello и удалённые сообщения скрыты. */
    val displayMessages: List<MessageResponse> by derived({ listOf(messages, secretKey, chat?.type) }) {
        val key = secretKey
        when {
            isSecretChat && key != null -> messages.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }.map { m ->
                val plain = decryptCached(key, m.nonce, m.body)
                val reply = m.replyTo?.let { r -> if (r.nonce != null && r.body != null) r.copy(body = decryptCached(key, r.nonce, r.body) ?: "") else r }
                (if (plain != null) m.copy(body = plain) else m).copy(replyTo = reply)
            }
            isSecretChat -> messages.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }
            else -> messages.filter { !it.deleted }
        }
    }

    private var typingJob: Job? = null
    private var pollJob: Job? = null
    private var lastSecretInputs: List<Any?>? = null
    private var lastHelloInputs: List<Any?>? = null

    /** Запустить загрузку и подписки; живут, пока жив [scope] экрана. */
    fun start() {
        // #492: E2EE-ключи — по паре (сервер, аккаунт); пересоздаём при смене активного аккаунта.
        scope.launch { vm.activeAccountId.collect { secretSession = vm.secretSession() } }
        observe { onStateChanged() }
        scope.launch { loadInitial() }
        scope.launch {
            SseHub.events.collect { event ->
                val self = vm.selfUser.value?.id
                when {
                    event is SseHub.SseEvent.Notification && event.payload.chatId == chatId -> {
                        val ok = runCatching { fetchNewer() }.getOrDefault(false)
                        if (!ok) loadInitial()
                    }
                    event is SseHub.SseEvent.Chat && event.payload.chatId == chatId -> onChatEvent(event.payload, self)
                    // #48: у user.updated нет chatId — перечитываем участников открытого чата.
                    event is SseHub.SseEvent.Chat && event.payload.type == ChatEventPayload.USER_UPDATED -> onChatEvent(event.payload, self)
                    // #48: переподключение SSE — могли пропустить события.
                    event is SseHub.SseEvent.Connected -> runCatching { fetchNewer() }
                }
            }
        }
        scope.launch {
            var seen = 0L
            SseHub.foregroundTick.collect { tick ->
                if (tick > seen) {
                    val first = seen == 0L
                    seen = tick
                    if (!first) { refreshChatInfo(); runCatching { fetchNewer() } }
                    flushPendingRead()
                }
            }
        }
        // Опрос раз в 20 с, пока SSE не подключён.
        scope.launch {
            SseHub.connectionState.collect { s ->
                pollJob?.cancel()
                if (s != SseConnectionState.CONNECTED) pollJob = scope.launch {
                    while (true) { delay(20_000); runCatching { fetchNewer() } }
                }
            }
        }
    }

    /** Эффекты по изменению состояния: ключи сессии, свой hello, гашение «печатает…». */
    private fun onStateChanged() {
        val secretInputs = listOf(messages, chat?.type, secretSession)
        if (lastSecretInputs == null || secretInputs.zip(lastSecretInputs!!).any { (a, b) -> a !== b }) {
            lastSecretInputs = secretInputs
            learnSecret()
        }
        val helloInputs = listOf(chat?.type, loading, secretSession, vm.selfUser.value?.id)
        if (helloInputs != lastHelloInputs) {
            lastHelloInputs = helloInputs
            scope.launch { sendHelloIfNeeded(vm.selfUser.value?.id) }
        }
        scheduleTypingExpiry()
    }

    private fun scheduleTypingExpiry() {
        val next = typingUntil.values.minOrNull() ?: return
        typingJob?.cancel()
        typingJob = scope.launch {
            delay((next - System.currentTimeMillis()).coerceAtLeast(0) + 50)
            pruneTyping()
        }
    }

    /** #326: чат на экране (ChatScreen.onShown/onHidden). */
    var visible = true
        set(v) { field = v; if (v) flushPendingRead() }
    /** #326: отметка, отложенная, пока пользователь чат не видит (экран выключен, заблокирован, приложение в фоне). */
    private var pendingRead: String? = null
    private var flushJob: kotlinx.coroutines.Job? = null

    /**
     * Отметить прочитанным до [lastIso] — только если пользователь реально видит чат (#326: раньше сообщения
     * читались при заблокированном телефоне, если был открыт диалог). Иначе отметка откладывается до возврата.
     */
    /** #349: сведения о чате получены из сети (своя отметка прочтения — свежая, до отметки этим открытием). */
    var chatFresh = false
        private set

    fun markReadUpTo(lastIso: String?) {
        if (lastIso == null) return
        if (!ReadGate.canRead(context, visible)) {
            if (pendingRead == null || lastIso > pendingRead!!) pendingRead = lastIso
            return
        }
        pendingRead = null
        scope.launch {
            runCatching { if (topicId != null) vm.api.markTopicRead(chatId, topicId) else vm.api.markRead(chatId, lastIso) }
        }
    }

    /** #326: дослать отложенную отметку; экран ещё под блокировкой — повтор раз в секунду, пока приложение открыто. */
    fun flushPendingRead() {
        if (pendingRead == null) return
        flushJob?.cancel()
        flushJob = scope.launch {
            repeat(60) {
                val iso = pendingRead ?: return@launch
                if (ReadGate.canRead(context, visible)) { markReadUpTo(iso); return@launch }
                if (!SseHub.appInForeground || !visible) return@launch
                delay(1000)
            }
        }
    }

    suspend fun loadInitial() {
        if (messages.isEmpty()) {
            val cachedChat = vm.repo.cachedChatInfo(chatId)
            if (chat == null && cachedChat != null) chat = cachedChat
            val cached = if (topicId == null) vm.repo.cachedMessages(chatId) else emptyList()
            if (cached.isNotEmpty()) { messages = cached; loading = false }
        }
        try {
            runCatching { vm.repo.refreshChat(chatId) }.getOrNull()?.let { chat = it; chatFresh = true }
            if (topicId != null && (topic == null || entryTopicUnread == null)) {
                val fresh = if (topic == null) vm.api.topics(chatId).firstOrNull { it.id == topicId } else runCatching { vm.api.topics(chatId).firstOrNull { it.id == topicId } }.getOrNull()
                if (fresh != null) { topic = fresh; entryTopicUnread = fresh.unreadCount }
                else if (topic == null) throw ru.spiritus.android.data.ApiException(404, null, "topic not found")
            }
            val page = vm.repo.refreshHistory(chatId, messages, topicId)
            messages = page.messages.filterForTopic(topicId, topicGeneral)
            if (page.fetched < PAGE) reachedStart = true
            markReadUpTo(messages.lastOrNull()?.createdAt)
            errorText = null
        } catch (e: Exception) {
            if (messages.isEmpty()) errorText = apiErrorText(context, e)
        } finally {
            loading = false
            entryDone = true
        }
    }

    fun retry() { loading = true; scope.launch { loadInitial() } }

    /** Сброс перед загрузкой с нуля — после «Очистить историю» (#7). */
    fun resetForReload() { messages = emptyList(); reachedStart = false }

    /** Догрузка страницы истории вверх (#98); позицию держит RecyclerView (вставка выше видимого). */
    fun loadOlder() {
        if (loadingOlder || reachedStart || messages.isEmpty()) return
        val firstIso = messages.first().createdAt
        loadingOlder = true
        scope.launch {
            try {
                val raw = vm.repo.history(chatId, before = firstIso, limit = PAGE, topicId = topicId)
                val known = messages.map { it.id }.toSet()
                val older = raw.filter { it.id !in known }.filterForTopic(topicId, topicGeneral)
                if (raw.isEmpty() || older.isEmpty()) reachedStart = true
                else {
                    messages = older + messages
                    if (raw.size < PAGE) reachedStart = true
                    cacheNow()
                }
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingOlder = false
            }
        }
    }

    /** Новые сообщения после последнего известного; false — нет точки отсчёта (лента пуста). */
    suspend fun fetchNewer(): Boolean {
        val after = messages.lastOrNull()?.createdAt ?: return false
        val fresh = vm.repo.history(chatId, after = after, limit = PAGE, topicId = topicId)
            .filterForTopic(topicId, topicGeneral)
        if (fresh.isEmpty()) return true
        val known = messages.map { it.id }.toSet()
        messages = messages + fresh.filter { it.id !in known }
        cacheNow()
        val senders = fresh.mapNotNull { it.senderId }.toSet()
        if (senders.isNotEmpty()) typingUntil = typingUntil - senders
        markReadUpTo(messages.lastOrNull()?.createdAt)
        return true
    }

    /** Перечитать сведения о чате (шапка, роли, закреп) — по chat.updated/user.updated (#48). */
    suspend fun refreshChatInfo() {
        runCatching { vm.repo.refreshChat(chatId) }.getOrNull()?.let { chat = it }
    }

    private suspend fun onChatEvent(event: ChatEventPayload, selfId: String?) {
        when (event.type) {
            ChatEventPayload.MESSAGE_CREATED -> {
                val id = event.messageId
                if (id != null && messages.any { it.id == id }) return
                val ok = runCatching { fetchNewer() }.getOrDefault(false)
                if (!ok) loadInitial()
            }
            ChatEventPayload.CHAT_UPDATED, ChatEventPayload.USER_UPDATED -> refreshChatInfo()
            ChatEventPayload.CHAT_TOPICS -> refreshTopic()
            ChatEventPayload.MESSAGE_UPDATED, ChatEventPayload.MESSAGE_DELETED, ChatEventPayload.MESSAGE_REACTIONS -> {
                val id = event.messageId ?: return
                if (messages.none { it.id == id }) return
                val updated = runCatching { vm.repo.message(chatId, id) }.getOrNull() ?: return
                replace(updated)
                cacheNow()
            }
            ChatEventPayload.CHAT_READ -> {
                if (event.actorId == selfId) return
                val recent = runCatching { vm.repo.history(chatId, limit = readRefreshLimit(messages.size), topicId = topicId) }.getOrNull() ?: return
                val byId = recent.filterForTopic(topicId, topicGeneral).associateBy { it.id }
                messages = messages.map { byId[it.id] ?: it }
                cacheNow()
            }
            ChatEventPayload.CHAT_TYPING -> {
                if (event.actorId == selfId) return
                typingUntil = typingUntil + (event.actorId to System.currentTimeMillis() + TYPING_SHOW_MS)
            }
        }
    }

    /** Подменить сообщение по id (правка, реакция, удаление). */
    fun replace(updated: MessageResponse) {
        messages = messages.withUpdated(updated, topicId, topicGeneral)
    }

    fun append(m: MessageResponse) {
        messages = messages.withIncoming(m, topicId, topicGeneral)
    }

    private fun pruneTyping(now: Long = System.currentTimeMillis()) {
        typingUntil = typingUntil.filterValues { it > now }
    }

    // SECRET (E2EE): ключи собеседника из hello, ключ сессии.
    private fun learnSecret() {
        val session = secretSession ?: return
        if (chat?.type != "SECRET") return
        session.learnFromMessages(chatId, messages)
        secretKey = session.sessionKey(chatId)
    }

    // …и свой hello один раз (в nonce — наш открытый ключ).
    private suspend fun sendHelloIfNeeded(selfId: String?) {
        val session = secretSession ?: return
        if (chat?.type != "SECRET" || loading) return
        val myId = selfId ?: return
        val helloSentHere = messages.any { it.senderId == myId && it.nonce?.startsWith("v1.hello.") == true }
        if (!helloSentHere && !session.isHelloSent(chatId)) {
            runCatching {
                val enc = SecretCrypto.encryptText(session.selfKey(chatId), "hello")
                val msg = vm.api.sendMessage(chatId, enc.bodyBase64, null, null, nonce = session.helloNonce())
                session.markHelloSent(chatId)
                messages = messages + msg
            }
        }
    }
}

/** #326: видит ли пользователь чат — экран на переднем плане, включён и не заблокирован. */
internal object ReadGate {
    /** Для тестов: подменить проверку устройства. */
    internal var deviceCheck: ((Context) -> Boolean)? = null

    fun canRead(context: Context, visible: Boolean): Boolean {
        if (!visible || !SseHub.appInForeground) return false
        deviceCheck?.let { return it(context) }
        val power = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        if (power != null && !power.isInteractive) return false
        if (keyguard != null && keyguard.isKeyguardLocked) return false
        return true
    }
}
