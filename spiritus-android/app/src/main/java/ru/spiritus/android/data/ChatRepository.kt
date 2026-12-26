package ru.spiritus.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.cache.CacheDatabase
import ru.spiritus.android.core.cache.ChatCache
import ru.spiritus.android.core.cache.OutboxCodec
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.core.cache.PendingAttachment
import ru.spiritus.android.core.outbox.OutboxWork
import ru.spiritus.android.ui.MediaCompress
import ru.spiritus.android.ui.mergeTimeline
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** Результат постановки/проваливания отправки из очереди (#31). */
sealed interface SendOutcome {
    /** Сообщение уже на сервере. */
    data class Sent(val message: MessageResponse) : SendOutcome
    /** Нет сети: строка в очереди, отправится WorkManager'ом при появлении связи. */
    data object Queued : SendOutcome
    /** Ответ сервера: строка остаётся в очереди со статусом error — UI покажет ретрай. */
    data class Failed(val error: Throwable) : SendOutcome
}

/** Итог одного прохода по очереди: rowId → отправленное сообщение, ждущие сети, с ошибкой. */
data class FlushResult(
    val sent: Map<String, MessageResponse>,
    val waiting: Int,
    val errors: Int
)

/** Страница списка чатов: сведённый список + курсор для догрузки. */
data class ChatListPage(val chats: List<ChatResponse>, val nextCursor: String?)

/** Первая страница истории: слияние с уже показанным + сколько строк вернула сеть (для reachedStart). */
data class HistoryResult(val messages: List<MessageResponse>, val fetched: Int)

/**
 * Файлы больше порога грузим чанками по 512 КБ (лимит 4 ГБ): не держим файл в памяти
 * и обходим лимиты на размер одного запроса (nginx client_max_body_size, Spring max-request-size).
 * Мелкие файлы — одним запросом, как раньше.
 */
private const val CHUNKED_UPLOAD_THRESHOLD = 4L * 1024 * 1024

/**
 * Спецификация исходящего (#31). Готовится заранее (шифрование для SECRET, сжатие, копирование
 * вложений в своё хранилище), чтобы воркеру не нужен был ключ чата и живые права на content://.
 */
data class SendSpec(
    val chatId: String,
    /** Текст до шифрования; пустой/ null — только вложения или стикер. */
    val body: String? = null,
    /** Вложения: content:// или путь к файлу; kind/durationSec/waveform — для голоса и кружков. */
    val attachments: List<PendingAttachment> = emptyList(),
    val stickerId: String? = null,
    val replyToMessageId: String? = null,
    /** #160: цитата фрагмента чужого сообщения (в SECRET игнорируется). */
    val quoteText: String? = null,
    val quoteOffset: Int? = null,
    /** Не-null = SECRET-чат: шифруем текст и файлы при постановке в очередь. */
    val secretKey: ByteArray? = null,
    /** Сжимать изображения перед постановкой (#73). */
    val compress: Boolean = true,
    /** #167: «Отправить как файлы» — без сжатия, вложения уходят документом (kind=DOCUMENT). */
    val asFiles: Boolean = false,
    /** #424: тема форума; null — General / обычный чат. */
    val topicId: String? = null
)

/**
 * Слой Repository (#31): одна точка входа для экранов поверх ApiClient + ChatCache + очередь
 * исходящих. Чтение — cache-first (кэш мгновенно, сеть догоняет), отправка — через outbox
 * с повтором WorkManager'ом при появлении сети.
 */
class ChatRepository(
    context: Context,
    private val api: ApiClient,
    private val settings: SettingsStore
) {
    private val appContext = context.applicationContext

    /**
     * Строки, которые прямо сейчас отправляются в этом процессе (#31 follow-up: асинхронная
     * очередь). Claim вместо общего mutex: отправка одной строки не ждёт чужие — пока грузится
     * файл, следующее сообщение ставится в очередь и уходит параллельно.
     */
    private val inFlight = HashSet<String>()
    private val inFlightLock = Any()

    /** Версия очереди: UI перечитывает строки чата после любого изменения. */
    private val _outboxVersion = MutableStateFlow(0L)
    val outboxVersion: StateFlow<Long> = _outboxVersion.asStateFlow()

    /** rowId → доля 0..1 текущей загрузки вложений (прогресс пузыря). */
    private val _uploadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val uploadProgress: StateFlow<Map<String, Float>> = _uploadProgress.asStateFlow()

    /** #605: чаты, удалённые из кэша (удалил/вышел) — лента убирает их сразу. */
    private val _removedChats = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 16)
    val removedChats: kotlinx.coroutines.flow.SharedFlow<String> = _removedChats

    suspend fun forgetChat(chatId: String) {
        ChatCache.forgetChat(appContext, chatId)
        _removedChats.emit(chatId)
    }

    private fun dao() = CacheDatabase.get(appContext).cacheDao()
    private fun bump() {
        _outboxVersion.update { it + 1 }
    }

    // ---------------- cache-first чтение (#100/#31) ----------------

    suspend fun cachedChats(): List<ChatResponse> = ChatCache.loadChats(appContext)
    suspend fun cachedFolders(): List<ChatFolderResponse> = ChatCache.loadFolders(appContext)
    suspend fun cachedMessages(chatId: String): List<MessageResponse> = ChatCache.loadMessages(appContext, chatId)
    suspend fun cachedChatInfo(chatId: String): ChatResponse? = ChatCache.loadChatInfo(appContext, chatId)
    suspend fun cachedUser(id: String): UserResponse? = ChatCache.loadUser(appContext, id)

    /** Профиль из сети + в кэш (офлайн-открытие карточки пользователя, #31). */
    suspend fun refreshUser(id: String): UserResponse = withContext(Dispatchers.IO) {
        api.userById(id).also { ChatCache.saveUser(appContext, it) }
    }

    /** Свой профиль в кэш пользователей (/users/me). */
    suspend fun saveSelfUser(user: UserResponse) {
        ChatCache.saveUser(appContext, user)
    }

    /** Шапка чата + участники как пользователи (имена/аватарки без сети). */
    suspend fun refreshChat(chatId: String): ChatResponse = withContext(Dispatchers.IO) {
        api.chat(chatId).also {
            ChatCache.saveChatInfo(appContext, it)
            ChatCache.saveParticipants(appContext, listOf(it))
        }
    }

    /** Одно сообщение (после SSE-события); сохранение списка в кэш — на стороне ленты. */
    suspend fun message(chatId: String, messageId: String): MessageResponse =
        api.message(chatId, messageId)

    /** Первая страница истории: слияние с уже показанным и сохранение в кэш одной операцией. */
    suspend fun refreshHistory(chatId: String, existing: List<MessageResponse>, topicId: String? = null): HistoryResult =
        withContext(Dispatchers.IO) {
            val raw = api.history(chatId, limit = PAGE, topicId = topicId)
            val top = raw.filter { it.parentMessageId == null }
            val merged = mergeTimeline(existing, top)
            // #424: лента темы живёт только в памяти — общий кэш chatId не смешиваем.
            if (topicId == null) ChatCache.saveMessages(appContext, chatId, merged)
            HistoryResult(merged, raw.size)
        }

    /** Страница истории (только верхнеуровневые сообщения — комментарии идут отдельным экраном). */
    suspend fun history(
        chatId: String,
        before: String? = null,
        after: String? = null,
        limit: Int = PAGE,
        topicId: String? = null
    ): List<MessageResponse> = withContext(Dispatchers.IO) {
        api.history(chatId, before = before, after = after, limit = limit, topicId = topicId)
            .filter { it.parentMessageId == null }
    }

    /** Записать ленту в кэш (после любого изменения списка в памяти). */
    suspend fun cacheMessages(chatId: String, messages: List<MessageResponse>) {
        ChatCache.saveMessages(appContext, chatId, messages)
    }

    /** Голова списка чатов: до 3 страниц (чтобы найти SELF) + пин SELF сверху + кэш. */
    suspend fun loadChatHead(): ChatListPage = withContext(Dispatchers.IO) {
        val merged = mutableListOf<ChatResponse>()
        var cursor: String? = null
        var pages = 0
        var lastCursor: String? = null
        while (pages < 3) {
            val page = api.chats(cursor, 50)
            merged += page.items
            lastCursor = page.nextCursor
            pages++
            if (page.nextCursor == null || merged.any { it.type == "SELF" }) break
            cursor = page.nextCursor
        }
        val chats = merged.distinctBy { it.id }
            .sortedByDescending { it.type == "SELF" }
        ChatCache.saveChats(appContext, chats)
        ChatCache.saveParticipants(appContext, chats)
        ChatListPage(chats, lastCursor)
    }

    /** Догрузка списка чатов по курсору с сохранением сведённого результата в кэш. */
    suspend fun loadMoreChats(cursor: String, current: List<ChatResponse>): ChatListPage =
        withContext(Dispatchers.IO) {
            val page = api.chats(cursor, 50)
            val chats = (current + page.items).distinctBy { it.id }
            ChatCache.saveChats(appContext, chats)
            ChatCache.saveParticipants(appContext, chats)
            ChatListPage(chats, page.nextCursor)
        }

    /** Папки пользователя: сеть + кэш; при ошибке экран оставляет показанный кэш сам. */
    suspend fun refreshFolders(): List<ChatFolderResponse> = withContext(Dispatchers.IO) {
        api.chatFolders().also { ChatCache.saveFolders(appContext, it) }
    }

    // ---------------- очередь исходящих (#31) ----------------

    /** Строки очереди одного чата (для пузырей «отправляется»/«Не отправлено»). */
    suspend fun outboxForChat(chatId: String, topicId: String? = null, topicScoped: Boolean = false): List<OutboxEntry> = runCatching {
        withContext(Dispatchers.IO) {
            val rows = dao().outboxForChat(chatId)
            // #424: в ленте темы/General — только строки этой темы (General = null).
            if (topicScoped) rows.filter { it.topicId == topicId } else rows
        }
    }.getOrDefault(emptyList())

    /** Результат отправки одной строки очереди. */
    private sealed interface RowSend {
        data class Sent(val message: MessageResponse) : RowSend
        /** Нет сети/5xx — строка снова pending, повторит воркер при появлении связи. */
        data object Waiting : RowSend
        /** Сервер ответил отказом — статус error, ретрай из UI. */
        data class Refused(val error: Throwable) : RowSend
        /** Строку уже отправляет другой проход (или её удалили). */
        data object Busy : RowSend
    }

    /**
     * Ставит сообщение в очередь и отправляет ЕГО САМО, не дожидаясь чужих строк: пока
     * грузится файл, текст уходит параллельно (асинхронная очередь). Нет сети — строка ждёт
     * WorkManager (Constraint CONNECTED), отказ сервера — статус error для ретрая из UI.
     */
    suspend fun enqueue(spec: SendSpec): SendOutcome {
        val rowId = UUID.randomUUID().toString()
        var inserted = false
        var sentOk = false
        try {
            val prepared = try {
                withContext(Dispatchers.IO) {
                    val attachments = prepareAttachments(rowId, spec)
                    val (body, nonce) = prepareBody(spec)
                    OutboxEntry(
                        id = rowId,
                        chatId = spec.chatId,
                        clientNonce = UUID.randomUUID().toString(),
                        body = body,
                        nonce = nonce,
                        attachments = OutboxCodec.encode(attachments),
                        replyToMessageId = spec.replyToMessageId,
                        quoteText = if (spec.secretKey == null) spec.quoteText else null,
                        quoteOffset = if (spec.secretKey == null && spec.quoteText != null) spec.quoteOffset else null,
                        topicId = spec.topicId,
                        stickerId = spec.stickerId,
                        status = OutboxEntry.STATUS_PENDING,
                        attempts = 0,
                        lastError = null,
                        createdAt = System.currentTimeMillis()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Не смогли подготовить (не прочитали uri) — строка не создана, показываем ошибку.
                return SendOutcome.Failed(e)
            }
            try {
                dao().putOutbox(prepared)
                inserted = true
                bump()
                // Страховка: процесс могут убить между постановкой и отправкой — воркер доработает.
                OutboxWork.schedule(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return SendOutcome.Failed(e)
            }
            // #261: сначала — более старые строки очереди этого чата. Иначе после восстановления
            // связи новое сообщение уходит сразу, а «Отправляется…» висят до backoff воркера
            // (и порядок сообщений в чате нарушается).
            val older = runCatching { dao().outbox() }.getOrDefault(emptyList())
                .filter { it.chatId == spec.chatId && it.id != rowId && it.status != OutboxEntry.STATUS_ERROR }
                .sortedBy { it.createdAt }
            for (o in older) sendRowOwned(o.id)
            val rowSend = sendRowOwned(rowId)
            sentOk = rowSend is RowSend.Sent
            return toOutcome(rowSend)
        } finally {
            // Строка не ушла (нет сети/отказ/отмена) — воркер повторит при появлении связи.
            if (inserted && !sentOk) OutboxWork.schedule(appContext)
        }
    }

    /** Повтор строки после ошибки сервера: сбрасываем в pending и отправляем её одну. */
    suspend fun retryEntry(id: String): SendOutcome {
        withContext(Dispatchers.IO) {
            dao().updateOutboxStatus(id, OutboxEntry.STATUS_PENDING, 0, null)
            bump()
        }
        val rowSend = sendRowOwned(id)
        if (rowSend !is RowSend.Sent) OutboxWork.schedule(appContext)
        return toOutcome(rowSend)
    }

    /** Удалить строку очереди (кнопка «Удалить» у неотправленного) вместе с её файлами. */
    suspend fun deleteEntry(id: String) {
        withContext(Dispatchers.IO) {
            dao().deleteOutbox(id)
            deleteRowDir(id)
            _uploadProgress.update { it - id }
            bump()
        }
    }

    /** Claim/release: одна строка — ровно одна активная отправка в этом процессе. */
    private fun claim(id: String): Boolean = synchronized(inFlightLock) { inFlight.add(id) }
    private fun release(id: String) = synchronized(inFlightLock) { inFlight.remove(id) }

    /** Отправка одной строки под claim: параллельный проход воркера её не перехватит. */
    private suspend fun sendRowOwned(rowId: String): RowSend {
        if (!claim(rowId)) return RowSend.Busy
        try {
            return doSendRow(rowId)
        } finally {
            release(rowId)
        }
    }

    /** Отправка одной уже заявленной строки: вложения → сообщение → удаление строки. */
    private suspend fun doSendRow(rowId: String): RowSend {
        val dao = dao()
        val current = dao.outboxEntry(rowId) ?: return RowSend.Busy // удалили, пока ждали
        if (current.status == OutboxEntry.STATUS_ERROR) return RowSend.Busy
        dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_SENDING, 1, null)
        try {
            val attachments = OutboxCodec.decode(current.attachments).toMutableList()
            val ids = mutableListOf<String>()
            for (i in attachments.indices) {
                val att = attachments[i]
                val uploadedId = att.uploadedId
                if (uploadedId != null) {
                    ids += uploadedId
                    continue
                }
                val uploaded = uploadOne(current, att, i)
                attachments[i] = att.copy(uploadedId = uploaded.id)
                // Прогресс сохраняем сразу: упали на вложении 2 — первый не грузим заново.
                dao.updateOutboxAttachments(current.id, OutboxCodec.encode(attachments))
                ids += uploaded.id
            }
            // Строка могла быть удалена, пока грузились вложения — сообщение не шлём.
            if (dao.outboxEntry(current.id) == null) return RowSend.Busy
            val msg = api.sendMessage(
                current.chatId,
                current.body,
                ids.ifEmpty { null },
                null,
                stickerId = current.stickerId,
                nonce = current.nonce,
                replyToMessageId = current.replyToMessageId,
                clientNonce = current.clientNonce,
                quoteText = current.quoteText,
                quoteOffset = current.quoteOffset,
                topicId = current.topicId
            )
            dao.deleteOutbox(current.id)
            deleteRowDir(current.id)
            _uploadProgress.update { it - current.id }
            bump()
            return RowSend.Sent(msg)
        } catch (e: CancellationException) {
            // Экран закрыли посреди отправки: строка ждёт воркера.
            runCatching { dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_PENDING, 0, null) }
            throw e
        } catch (e: Exception) {
            _uploadProgress.update { it - current.id }
            if (isRetryable(e)) {
                dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_PENDING, 0, e.message)
                bump()
                return RowSend.Waiting
            }
            dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_ERROR, 0, e.message)
            bump()
            return RowSend.Refused(e)
        }
    }

    private fun toOutcome(rowSend: RowSend): SendOutcome = when (rowSend) {
        is RowSend.Sent -> SendOutcome.Sent(rowSend.message)
        RowSend.Waiting -> SendOutcome.Queued
        is RowSend.Refused -> SendOutcome.Failed(rowSend.error)
        RowSend.Busy -> SendOutcome.Queued // строку уже отправляет другой проход
    }

    /**
     * Проход воркера по всей очереди: строки обходятся по порядку, но каждая берётся под
     * claim — уже идущая enqueue-отправка не блокирует проход и не отправляется дважды
     * (страховка — clientNonce на сервере). Ретраится WorkManager'ом при CONNECTED.
     */
    suspend fun flush(): FlushResult {
        // Воркер может стартовать в свежем процессе — сервер ещё не выбран.
        if (api.server == null) runCatching { api.restoreActiveContext() } // #492: + активный аккаунт

        val rows = runCatching { dao().outbox() }.getOrDefault(emptyList())
            .filter { it.status != OutboxEntry.STATUS_ERROR }
        val sent = LinkedHashMap<String, MessageResponse>()
        var waiting = 0
        var errors = 0
        for (row in rows) {
            when (val rowSend = sendRowOwned(row.id)) {
                is RowSend.Sent -> sent[row.id] = rowSend.message
                RowSend.Waiting -> waiting++
                is RowSend.Refused -> errors++
                RowSend.Busy -> {} // отправляет enqueue этой же строки
            }
        }
        return FlushResult(sent, waiting, errors)
    }

    /** Сеть/таймаут/5xx/429 — повторим сами; прочие 4xx — ошибка, которую решает пользователь. */
    private fun isRetryable(e: Throwable): Boolean = when (e) {
        is ApiException -> e.status == 0 || e.status == 429 || e.status >= 500
        is IOException -> true
        else -> false
    }

    // ---------------- подготовка вложений/тела ----------------

    /**
     * Сжимаем (по флагу), стабилизируем (content:// чужого провайдера копируем к себе —
     * права пикера не переживают перезагрузку) и для SECRET шифруем сразу при постановке.
     */
    private suspend fun prepareAttachments(rowId: String, spec: SendSpec): List<PendingAttachment> {
        val dir = File(appContext.filesDir, "outbox/$rowId")
        return spec.attachments.mapIndexed { index, att ->
            val source = uriOf(att.uri)
            val prepared = if (spec.compress && !spec.asFiles) MediaCompress.prepare(appContext, source) else source
            val stable = stabilize(rowId, index, prepared, att, dir)
            val name = att.fileName.ifBlank { displayNameOf(stable) ?: "file$index" }
            val mime = att.contentType.ifBlank { mimeTypeOf(stable) ?: "application/octet-stream" }
            val base = att.copy(
                uri = stable.toString(), fileName = name, contentType = mime,
                kind = if (spec.asFiles) "DOCUMENT" else att.kind
            )
            val key = spec.secretKey
            if (key != null) {
                val enc = SecretCrypto.encryptFile(key, readBytes(stable))
                val dest = File(dir, "att_$index.enc").apply { parentFile?.mkdirs() }
                dest.writeBytes(enc)
                // previewUri — незашифрованная копия: пузырь в ленте показывает картинку, а не байты.
                base.copy(uri = dest.absolutePath, encrypted = true, previewUri = base.uri)
            } else base
        }
    }

    /** content:// чужого провайдера → свой файл; наш FileProvider и file:// не трогаем. */
    private fun stabilize(rowId: String, index: Int, uri: Uri, att: PendingAttachment, dir: File): Uri {
        if (uri.scheme != "content") return uri
        if (uri.authority == appContext.packageName || uri.authority == "${appContext.packageName}.fileprovider") return uri
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        dir.mkdirs()
        val name = att.fileName.ifBlank { displayNameOf(uri) ?: "file$index" }.replace('/', '_')
        val dest = File(dir, "src_${index}_$name")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IOException("cannot read attachment $uri")
        return Uri.fromFile(dest)
    }

    /** Тело сообщения: для SECRET шифруем сейчас — воркеру ключ чата не нужен. */
    private fun prepareBody(spec: SendSpec): Pair<String?, String?> {
        val key = spec.secretKey
        return when {
            key != null && !spec.body.isNullOrEmpty() -> {
                val enc = SecretCrypto.encryptText(key, spec.body)
                enc.bodyBase64 to enc.nonce
            }
            key != null -> null to SecretCrypto.encryptText(key, "").nonce
            else -> spec.body?.ifEmpty { null } to null
        }
    }

    private suspend fun uploadOne(row: OutboxEntry, att: PendingAttachment, index: Int): AttachmentResponse {
        val uri = uriOf(att.uri)
        // content:// (наш FileProvider) не даёт File: больший порога копируем в outbox
        // и грузим чанками, мелкий — одним запросом, как раньше.
        val file = localFile(att.uri) ?: bigContentFile(row.id, index, uri, att)
        val onProgress: (Long, Long) -> Unit = { done, total ->
            if (total > 0) _uploadProgress.update { it + (row.id to done.toFloat() / total) }
        }
        return if (att.encrypted) {
            api.uploadAttachmentBytes(
                readBytes(uri), att.fileName, att.contentType, att.kind, att.durationSec, att.waveform
            )
        } else when {
            file != null && (file.length() > CHUNKED_UPLOAD_THRESHOLD || att.kind == "VIDEO_MESSAGE") ->
                api.uploadFileChunked(file, att.kind, att.durationSec, att.waveform, onProgress)
            file != null ->
                api.uploadFile(file, att.kind, att.durationSec, att.waveform, onProgress)
            else -> api.uploadAttachment(uri, att.kind, att.durationSec, onProgress)
        }
    }

    /**
     * content:// больше порога → копируем в outbox (права пикера не переживают перезагрузку,
     * а чанковой загрузке нужен файл) и отдаём его; мелкий/неизвестный размер → null,
     * его грузим одним запросом. prepareAttachments такие uri не копирует (наш FileProvider).
     */
    private fun bigContentFile(rowId: String, index: Int, uri: Uri, att: PendingAttachment): File? {
        if (uri.scheme != "content") return null
        val size = appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        } ?: return null
        if (size <= CHUNKED_UPLOAD_THRESHOLD) return null
        val dir = File(appContext.filesDir, "outbox/$rowId").apply { mkdirs() }
        val name = att.fileName.ifBlank { displayNameOf(uri) ?: "file$index" }.replace('/', '_')
        val dest = File(dir, "src_${index}_$name")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IOException("cannot read attachment $uri")
        return dest
    }

    private fun uriOf(value: String): Uri =
        if (value.contains("://")) Uri.parse(value) else Uri.fromFile(File(value))

    private fun localFile(value: String): File? {
        if (!value.contains("://")) return File(value)
        if (value.startsWith("file://")) return Uri.parse(value).path?.let(::File)
        return null // content:// — uploadAttachment читает сам
    }

    private fun readBytes(uri: Uri): ByteArray =
        appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("cannot read $uri")

    private fun displayNameOf(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun mimeTypeOf(uri: Uri): String? =
        runCatching { appContext.contentResolver.getType(uri) }.getOrNull()

    private fun deleteRowDir(rowId: String) {
        runCatching { File(appContext.filesDir, "outbox/$rowId").deleteRecursively() }
    }

    companion object {
        /** Сколько страниц истории берём за раз (как в ленте, #100). */
        const val PAGE = 50
    }
}
