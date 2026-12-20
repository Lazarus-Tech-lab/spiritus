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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    /** Не-null = SECRET-чат: шифруем текст и файлы при постановке в очередь. */
    val secretKey: ByteArray? = null,
    /** Сжимать изображения перед постановкой (#73). */
    val compress: Boolean = true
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
    private val flushMutex = Mutex()

    /** Версия очереди: UI перечитывает строки чата после любого изменения. */
    private val _outboxVersion = MutableStateFlow(0L)
    val outboxVersion: StateFlow<Long> = _outboxVersion.asStateFlow()

    /** rowId → доля 0..1 текущей загрузки вложений (прогресс пузыря). */
    private val _uploadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val uploadProgress: StateFlow<Map<String, Float>> = _uploadProgress.asStateFlow()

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
    suspend fun refreshHistory(chatId: String, existing: List<MessageResponse>): HistoryResult =
        withContext(Dispatchers.IO) {
            val raw = api.history(chatId, limit = PAGE)
            val top = raw.filter { it.parentMessageId == null }
            val merged = mergeTimeline(existing, top)
            ChatCache.saveMessages(appContext, chatId, merged)
            HistoryResult(merged, raw.size)
        }

    /** Страница истории (только верхнеуровневые сообщения — комментарии идут отдельным экраном). */
    suspend fun history(
        chatId: String,
        before: String? = null,
        after: String? = null,
        limit: Int = PAGE
    ): List<MessageResponse> = withContext(Dispatchers.IO) {
        api.history(chatId, before = before, after = after, limit = limit)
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
    suspend fun outboxForChat(chatId: String): List<OutboxEntry> = runCatching {
        withContext(Dispatchers.IO) { dao().outboxForChat(chatId) }
    }.getOrDefault(emptyList())

    /**
     * Ставит сообщение в очередь и сразу пытается отправить. Нет сети — строка ждёт
     * WorkManager (Constraint CONNECTED), ошибка сервера — статус error для ретрая из UI.
     */
    suspend fun enqueue(spec: SendSpec): SendOutcome {
        val rowId = UUID.randomUUID().toString()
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
            bump()
            // Страховка: процесс могут убить между постановкой и отправкой — воркер доработает.
            OutboxWork.schedule(appContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SendOutcome.Failed(e)
        }
        val result = runCatching { flush() }.getOrElse { return SendOutcome.Failed(it) }
        return outcomeAfterFlush(rowId, result)
    }

    /** Повтор строки после ошибки сервера: сбрасываем в pending и проходим очередь заново. */
    suspend fun retryEntry(id: String): SendOutcome {
        withContext(Dispatchers.IO) {
            dao().updateOutboxStatus(id, OutboxEntry.STATUS_PENDING, 0, null)
            bump()
        }
        return outcomeAfterFlush(id, flush())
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

    private suspend fun outcomeAfterFlush(rowId: String, result: FlushResult): SendOutcome {
        result.sent[rowId]?.let { return SendOutcome.Sent(it) }
        val row = runCatching { dao().outboxEntry(rowId) }.getOrNull() ?: return SendOutcome.Queued
        return if (row.status == OutboxEntry.STATUS_ERROR) {
            SendOutcome.Failed(IOException(row.lastError ?: "send failed"))
        } else SendOutcome.Queued
    }
    /**
     * Один проход по очереди (строго по порядку, single-flight): дозагружает недостающие
     * вложения, отправляет с clientNonce (дубль невозможен) и раскладывает строки по статусам.
     * Ретраится WorkManager'ом при Constraint CONNECTED.
     */
    suspend fun flush(): FlushResult = flushMutex.withLock {
        // Воркер может стартовать в свежем процессе — сервер ещё не выбран.
        if (api.server == null) runCatching { api.switchServer(settings.currentServerOnce()) }

        val dao = dao()
        val rows = runCatching { dao.outbox() }.getOrDefault(emptyList())
            .filter { it.status != OutboxEntry.STATUS_ERROR }
        val sent = LinkedHashMap<String, MessageResponse>()
        var waiting = 0
        var errors = 0

        for (row in rows) {
            val current = dao.outboxEntry(row.id) ?: continue // удалили, пока ждали очереди
            if (current.status == OutboxEntry.STATUS_ERROR) continue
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
                if (dao.outboxEntry(current.id) == null) continue
                val msg = api.sendMessage(
                    current.chatId,
                    current.body,
                    ids.ifEmpty { null },
                    null,
                    stickerId = current.stickerId,
                    nonce = current.nonce,
                    replyToMessageId = current.replyToMessageId,
                    clientNonce = current.clientNonce
                )
                dao.deleteOutbox(current.id)
                deleteRowDir(current.id)
                _uploadProgress.update { it - current.id }
                sent[current.id] = msg
            } catch (e: CancellationException) {
                // Экран закрыли посреди отправки: строка ждёт воркера.
                runCatching { dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_PENDING, 0, null) }
                throw e
            } catch (e: Exception) {
                _uploadProgress.update { it - current.id }
                if (isRetryable(e)) {
                    dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_PENDING, 0, e.message)
                    waiting++
                } else {
                    dao.updateOutboxStatus(current.id, OutboxEntry.STATUS_ERROR, 0, e.message)
                    errors++
                }
            }
        }
        bump()
        FlushResult(sent, waiting, errors)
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
            val prepared = if (spec.compress) MediaCompress.prepare(appContext, source) else source
            val stable = stabilize(rowId, index, prepared, att, dir)
            val name = att.fileName.ifBlank { displayNameOf(stable) ?: "file$index" }
            val mime = att.contentType.ifBlank { mimeTypeOf(stable) ?: "application/octet-stream" }
            val base = att.copy(uri = stable.toString(), fileName = name, contentType = mime)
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
