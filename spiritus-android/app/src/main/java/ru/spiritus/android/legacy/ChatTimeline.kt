package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Состояние ленты чата: загрузка истории, пагинация вверх, обновление по SSE / опросом,
// секретная сессия (E2EE) и расшифровка. Вынесено из ChatScreen (задача #3), поведение не менялось.
// Это держатель состояния уровня экрана (живёт, пока открыт чат), а не AndroidX ViewModel.
// Кэш между заходами в чат — Room (`ChatCache`, #100): при открытии показываем сохранённое,
// сеть догоняет фоном и перезаписывает кэш.

import android.content.Context
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.legacy.components.apiErrorText

private const val PAGE = 50
/** Сколько показывать «печатает…» после последнего события (клиент шлёт раз в 4 с). */
/** «печатает…» показываем столько после последнего события (лента и список чатов). */
internal const val TYPING_SHOW_MS = 6_000L

/**
 * Вливает свежую первую страницу истории в уже открытую (и возможно пролистанную) ленту (#100):
 * известные сообщения обновляются по id, новые добавляются в конец, а загруженные вверх
 * старые страницы не выбрасываются. Пустая лента просто принимает страницу целиком.
 */
internal fun mergeTimeline(existing: List<MessageResponse>, fresh: List<MessageResponse>): List<MessageResponse> {
    if (existing.isEmpty()) return fresh
    val byId = fresh.associateBy { it.id }
    val known = existing.map { it.id }.toSet()
    return existing.map { byId[it.id] ?: it } + fresh.filter { it.id !in known }
}

@Stable
internal class ChatTimelineState(
    private val vm: MainViewModel,
    val chatId: String,
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var chat by mutableStateOf<ChatResponse?>(null)
    var secretSession by mutableStateOf<SecretSession?>(null); internal set
    var secretKey by mutableStateOf<ByteArray?>(null); private set
    var messages by mutableStateOf<List<MessageResponse>>(emptyList())
    var loading by mutableStateOf(true); private set
    var loadingOlder by mutableStateOf(false); private set
    var reachedStart by mutableStateOf(false); private set
    var errorText by mutableStateOf<String?>(null)
    /** Кто сейчас печатает: userId → момент, до которого показываем «печатает…» (#4). */
    var typingUntil by mutableStateOf<Map<String, Long>>(emptyMap()); private set

    val typingUserIds: List<String> get() = typingUntil.keys.toList()

    val isSecretChat: Boolean get() = requiresSecureFlag(chat?.type)

    // #206: расшифрованные тела по (ключ сессии, nonce, шифротекст) — повторно не расшифровываем
    // всю ленту на каждое изменение messages (SSE, подгрузка страниц, реакции).
    private val decrypted = ru.spiritus.android.core.LruMemo<String, String?>(2_000)
    private var decryptedFor: ByteArray? = null

    private fun decryptCached(key: ByteArray, nonce: String?, body: String?): String? {
        if (decryptedFor !== key) {
            decrypted.clear()
            decryptedFor = key
        }
        if (nonce == null || body == null) return SecretCrypto.decryptText(key, nonce, body)
        return decrypted.getOrPut(nonce + "|" + body) { SecretCrypto.decryptText(key, nonce, body) }
    }

    /** Лента для показа: в SECRET тела расшифрованы, служебные hello и удалённые сообщения скрыты. */
    val displayMessages: List<MessageResponse> by derivedStateOf {
        val key = secretKey
        if (isSecretChat && key != null) {
            messages.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }
                .map { m ->
                    val plain = decryptCached(key, m.nonce, m.body)
                    // Цитата ответа (#8) тоже зашифрована — своим nonce.
                    val reply = m.replyTo?.let { r ->
                        if (r.nonce != null && r.body != null) r.copy(body = decryptCached(key, r.nonce, r.body) ?: "") else r
                    }
                    (if (plain != null) m.copy(body = plain) else m).copy(replyTo = reply)
                }
        } else if (isSecretChat) {
            messages.filter { !it.deleted && it.nonce?.startsWith("v1.hello.") != true }
        } else {
            messages.filter { !it.deleted }
        }
    }

    fun markReadUpTo(lastIso: String?) {
        if (lastIso != null) scope.launch { vm.api.markRead(chatId, lastIso) }
    }

    suspend fun loadInitial() {
        // #100 cache-first: показываем сохранённую ленту и шапку сразу, сеть догоняет фоном.
        if (messages.isEmpty()) {
            val cachedChat = vm.repo.cachedChatInfo(chatId)
            if (chat == null && cachedChat != null) chat = cachedChat
            val cached = vm.repo.cachedMessages(chatId)
            if (cached.isNotEmpty()) {
                messages = cached
                loading = false
            }
        }
        try {
            // #31: сетевые загрузки идут через ChatRepository — он же сохраняет в кэш.
            val chatInfo = runCatching { vm.repo.refreshChat(chatId) }.getOrNull()
            if (chatInfo != null) {
                chat = chatInfo
            }
            val page = vm.repo.refreshHistory(chatId, messages)
            // #100: повторный loadInitial (SSE-событие, возврат в чат) не должен обнулять
            // уже пролистанные старые страницы — свежую первую страницу вливаем в ленту.
            messages = page.messages
            // Дошли до начала — больше не сбрасываем: иначе повторная загрузка снова откроет пагинацию.
            if (page.fetched < PAGE) reachedStart = true
            markReadUpTo(messages.lastOrNull()?.createdAt)
            errorText = null
        } catch (e: Exception) {
            // #100: при наличии кэша ошибку сети не показываем — тихо обновимся при следующей связи.
            if (messages.isEmpty()) errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    /** Повтор после ошибки первой загрузки. */
    fun retry() {
        loading = true
        scope.launch { loadInitial() }
    }

    /**
     * Сброс ленты перед повторной загрузкой с нуля — после «Очистить историю» (#7):
     * mergeTimeline в loadInitial иначе оставил бы старые сообщения в ленте.
     */
    internal fun resetForReload() {
        messages = emptyList()
        reachedStart = false
    }

    /** Догрузка страницы истории вверх с сохранением позиции прокрутки (#98). */
    fun loadOlder(listState: LazyListState) {
        if (loadingOlder || reachedStart || messages.isEmpty()) return
        val firstIso = messages.first().createdAt
        // Якорь по id сообщения: индексы сдвигаются от вставки старых, скрытых hello и элемента загрузки.
        val anchorId = displayMessages.getOrNull(listState.firstVisibleItemIndex)?.id
        val anchorOffset = listState.firstVisibleItemScrollOffset
        loadingOlder = true
        scope.launch {
            var added = false
            try {
                val raw = vm.repo.history(chatId, before = firstIso, limit = PAGE)
                val known = messages.map { it.id }.toSet()
                val older = raw.filter { it.id !in known }
                if (raw.isEmpty() || older.isEmpty()) {
                    reachedStart = true
                } else {
                    messages = older + messages
                    added = true
                    if (raw.size < PAGE) reachedStart = true
                    vm.repo.cacheMessages(chatId, messages)
                }
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingOlder = false
            }
            // Прокручиваем после снятия индикатора загрузки, иначе его элемент смещает индексы.
            if (added && anchorId != null) {
                val newIndex = displayMessages.indexOfFirst { it.id == anchorId }
                if (newIndex >= 0) listState.scrollToItem(newIndex, anchorOffset)
            }
        }
    }

    /**
     * Новые сообщения после последнего известного.
     * true — лента актуальна (новые пришли или новых просто нет — перезагрузка не нужна);
     * false — нет точки отсчёта (лента пуста), вызывающий может перезагрузить её через loadInitial.
     * Ошибка сети исключением летит наружу: обработчики оборачивают в runCatching
     * и при неудаче зовут loadInitial (который вливает страницу, а не обнуляет ленту).
     */
    internal suspend fun fetchNewer(): Boolean {
        val after = messages.lastOrNull()?.createdAt ?: return false
        val fresh = vm.repo.history(chatId, after = after, limit = PAGE)
        if (fresh.isEmpty()) return true
        val known = messages.map { it.id }.toSet()
        messages = messages + fresh.filter { it.id !in known }
        vm.repo.cacheMessages(chatId, messages)
        // Пришло сообщение — автор больше не «печатает».
        val senders = fresh.mapNotNull { it.senderId }.toSet()
        if (senders.isNotEmpty()) typingUntil = typingUntil - senders
        markReadUpTo(messages.lastOrNull()?.createdAt)
        return true
    }

    /** Перечитать сведения о чате/участниках (шапка, роли, аватарки) — по chat.updated/user.updated (#48). */
    internal suspend fun refreshChatInfo() {
        runCatching { vm.repo.refreshChat(chatId) }.getOrNull()?.let {
            chat = it
        }
    }

    /** Реалтайм-событие чата (#4, #48): правка/удаление — подтянуть сообщение, прочтение — обновить галочки, печать — индикатор. */
    internal suspend fun onChatEvent(event: ChatEventPayload, selfId: String?) {
        when (event.type) {
            ChatEventPayload.MESSAGE_CREATED -> {
                // #48: событие приходит только автору (его другим устройствам); на отправившем
                // устройстве сообщение уже в ленте — дубликат отсекаем по id.
                val id = event.messageId
                if (id != null && messages.any { it.id == id }) return
                val ok = runCatching { fetchNewer() }.getOrDefault(false)
                if (!ok) loadInitial()
            }
            ChatEventPayload.CHAT_UPDATED -> refreshChatInfo()
            ChatEventPayload.USER_UPDATED -> {
                // #48: профиль свой или собеседника — участники/шапка в chat перечитываются;
                // свой профиль в VM обновляется отдельно (MainViewModel).
                refreshChatInfo()
            }
            ChatEventPayload.MESSAGE_UPDATED, ChatEventPayload.MESSAGE_DELETED, ChatEventPayload.MESSAGE_REACTIONS -> {
                val id = event.messageId ?: return
                if (messages.none { it.id == id }) return
                val updated = runCatching { vm.repo.message(chatId, id) }.getOrNull() ?: return
                messages = messages.map { if (it.id == id) updated else it }
                vm.repo.cacheMessages(chatId, messages)
            }
            ChatEventPayload.CHAT_READ -> {
                if (event.actorId == selfId) return
                // Галочки считает сервер: перечитываем последнюю страницу и подменяем известные сообщения.
                val recent = runCatching { vm.repo.history(chatId, limit = PAGE) }.getOrNull() ?: return
                val byId = recent.associateBy { it.id }
                messages = messages.map { byId[it.id] ?: it }
                vm.repo.cacheMessages(chatId, messages)
            }
            ChatEventPayload.CHAT_TYPING -> {
                if (event.actorId == selfId) return
                typingUntil = typingUntil + (event.actorId to System.currentTimeMillis() + TYPING_SHOW_MS)
            }
        }
    }

    internal fun pruneTyping(now: Long = System.currentTimeMillis()) {
        typingUntil = typingUntil.filterValues { it > now }
    }

    // SECRET (E2EE): learn peer identity keys from hellos, derive the session key.
    internal fun learnSecret() {
        val session = secretSession ?: return
        if (chat?.type != "SECRET") return
        session.learnFromMessages(chatId, messages)
        secretKey = session.sessionKey(chatId)
    }

    // ...and send our own hello once (its nonce carries our public key).
    internal suspend fun sendHelloIfNeeded(selfId: String?) {
        val session = secretSession ?: return
        if (chat?.type != "SECRET" || loading) return
        val myId = selfId ?: return
        val helloSentHere = messages.any {
            it.senderId == myId && it.nonce?.startsWith("v1.hello.") == true
        }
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

@Composable
internal fun rememberChatTimeline(vm: MainViewModel, chatId: String): ChatTimelineState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timeline = remember(chatId) { ChatTimelineState(vm, chatId, context, scope) }
    val selfUser by vm.selfUser.collectAsState()
    val sseState by SseHub.connectionState.collectAsState()
    val currentServer by vm.currentServer.collectAsState()
    timeline.secretSession = remember(chatId, currentServer?.id) {
        currentServer?.id?.let { SecretSession(vm.sessions, it) }
    }

    LaunchedEffect(chatId) { timeline.loadInitial() }
    LaunchedEffect(timeline.messages, timeline.chat?.type, timeline.secretSession) { timeline.learnSecret() }
    LaunchedEffect(timeline.chat?.type, timeline.loading, timeline.secretSession, selfUser?.id) {
        timeline.sendHelloIfNeeded(selfUser?.id)
    }

    // SSE-driven refresh + polling fallback when SSE is down.
    LaunchedEffect(chatId) {
        SseHub.events.collect { event ->
            if (event is SseHub.SseEvent.Notification && event.payload.chatId == chatId) {
                val ok = runCatching { timeline.fetchNewer() }.getOrDefault(false)
                if (!ok) timeline.loadInitial()
            } else if (event is SseHub.SseEvent.Chat && event.payload.chatId == chatId) {
                timeline.onChatEvent(event.payload, selfUser?.id)
            } else if (event is SseHub.SseEvent.Chat &&
                event.payload.type == ChatEventPayload.USER_UPDATED) {
                // #48: chatId у события нет — перечитываем участников открытого чата на всякий случай.
                timeline.onChatEvent(event.payload, selfUser?.id)
            } else if (event is SseHub.SseEvent.Connected) {
                // #48 (страховка): переподключение SSE — могли пропустить события, пока стрима не было.
                runCatching { timeline.fetchNewer() }
            }
        }
    }
    // #48 (страховка): возврат на передний план — перечитать сведения о чате и новые сообщения.
    LaunchedEffect(chatId) {
        var seen = 0L
        SseHub.foregroundTick.collect { tick ->
            if (tick > seen) {
                val first = seen == 0L
                seen = tick
                if (!first) {
                    timeline.refreshChatInfo()
                    runCatching { timeline.fetchNewer() }
                }
            }
        }
    }
    // «Печатает…» гаснет сам, если новых событий нет.
    LaunchedEffect(timeline.typingUntil) {
        val next = timeline.typingUntil.values.minOrNull() ?: return@LaunchedEffect
        delay((next - System.currentTimeMillis()).coerceAtLeast(0) + 50)
        timeline.pruneTyping()
    }
    LaunchedEffect(chatId, sseState) {
        if (sseState == SseConnectionState.CONNECTED) return@LaunchedEffect
        while (true) {
            delay(20_000)
            if (sseState != SseConnectionState.CONNECTED) {
                runCatching { timeline.fetchNewer() }
            }
        }
    }
    return timeline
}
