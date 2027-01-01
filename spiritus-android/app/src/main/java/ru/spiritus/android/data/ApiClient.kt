package ru.spiritus.android.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.Response
import okhttp3.Route
import ru.spiritus.android.core.AccountStore
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.core.SessionStore
import ru.spiritus.android.core.SettingsStore
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class ApiException(
    val status: Int,
    val code: String?,
    message: String,
    val details: List<String> = emptyList()
) : Exception(message) {
    val isUnauthorized: Boolean get() = status == 401

    init {
        // #87: в журнал — только статус и код ошибки, без текста ответа.
        ru.spiritus.android.core.AppLog.w("api", "error status=$status code=$code")
    }
}

class ApiClient(
    private val context: Context,
    val settings: SettingsStore,
    val sessions: SessionStore,
    /** #492: аккаунты на устройстве; вход создаёт/обновляет запись и делает её активной. */
    private val accounts: AccountStore,
    val certMonitor: CertMonitor = CertMonitor()
) {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    @Volatile
    var server: ServerConfig? = null
        private set

    /**
     * #492: активный аккаунт `(serverId, userId)`; ключи сессии — по этой паре.
     * Инвариант: принадлежит [server]; меняется только вместе с ним и при остановленных
     * SSE/демоне (потоки OkHttp читают server+accountId).
     */
    @Volatile
    var accountId: String? = null
        private set

    /** Called when refresh fails and the local session is dropped. */
    var onAuthExpired: (() -> Unit)? = null

    private val cookieJar = PersistentCookieJar(sessions, { server }, { accountId })

    private val authInterceptor = okhttp3.Interceptor { chain ->
        val sid = server
        val acc = accountId
        val token = sid?.let { sessions.accessToken(it.id, acc) }
        val request = chain.request()
        val out = if (!token.isNullOrBlank() && request.header("Authorization") == null) {
            request.newBuilder().header("Authorization", "Bearer $token").build()
        } else request
        chain.proceed(out)
    }

    /** #492: токен активного аккаунта (провайдер для SSE-клиентов). */
    fun currentAccessToken(): String? = server?.let { sessions.accessToken(it.id, accountId) }

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(certMonitor.socketFactory, certMonitor.trustManager)
        .hostnameVerifier(certMonitor.hostnameVerifier)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .cookieJar(cookieJar)
        .addInterceptor(authInterceptor)
        .authenticator(RefreshAuthenticator())
        .build()

    // Client without the authenticator/interceptor, for the refresh call itself.
    private val refreshClient: OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(certMonitor.socketFactory, certMonitor.trustManager)
        .hostnameVerifier(certMonitor.hostnameVerifier)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .cookieJar(cookieJar)
        .build()

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(certMonitor.socketFactory, certMonitor.trustManager)
        .hostnameVerifier(certMonitor.hostnameVerifier)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val refreshMutex = Mutex()
    private val refreshLock = Any()

    /** #492: [accountId] — активный аккаунт этого сервера (null — нет аккаунта/старый формат). */
    suspend fun switchServer(server: ServerConfig?, accountId: String? = null) {
        this.server = server
        this.accountId = accountId
        cookieJar.load()
    }

    /**
     * #492: восстановить контекст «сервер + активный аккаунт» в свежем процессе
     * (SSE-демон после перезапуска процесса, воркер очереди, BootReceiver).
     */
    suspend fun restoreActiveContext(): ServerConfig? {
        val srv = server ?: settings.currentServerOnce() ?: return null
        if (server != null && accountId != null) return srv
        val acc = runCatching {
            accounts.activeOnce()?.takeIf { it.serverId == srv.id } ?: accounts.forServer(srv.id).firstOrNull()
        }.getOrNull()
        if (server?.id != srv.id || accountId != acc?.id) switchServer(srv, acc?.id)
        return srv
    }

    fun apiBase(): String = server?.apiUrl?.trimEnd('/') ?: error("No server selected")
    fun sseBase(): String = server?.sseUrl?.trimEnd('/') ?: apiBase()

    fun absoluteUrl(path: String): String =
        if (path.startsWith("http://") || path.startsWith("https://")) path else apiBase() + path

    // ---------------- low level ----------------

    /**
     * Executes the call and fully buffers the response body on the IO thread.
     * Reading the body later on the caller (main) thread would trip
     * NetworkOnMainThreadException as soon as the payload outgrows OkHttp's
     * socket buffer, so callers only ever see an in-memory Response here.
     * (Large file downloads use the streaming path in downloadAttachmentTo.)
     */
    private suspend fun execute(request: Request): Response = withContext(Dispatchers.IO) {
        val call = baseClient.newCall(request)
        // #73: отмена корутины (кнопка Cancel) должна прерывать и сам запрос.
        coroutineContext.job.invokeOnCompletion { cause ->
            if (cause is kotlinx.coroutines.CancellationException) call.cancel()
        }
        try {
            call.execute().use { resp ->
                val contentType = resp.body?.contentType()
                val bytes = resp.body?.bytes()
                Response.Builder()
                    .request(resp.request)
                    .protocol(resp.protocol)
                    .code(resp.code)
                    .message(resp.message)
                    .headers(resp.headers)
                    .body(bytes?.toResponseBody(contentType))
                    .build()
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw ApiException(0, "err_network", e.message ?: "Network error")
        }
    }

    private fun Response.requireSuccess(pathForError: String): Response {
        if (isSuccessful) return this
        val raw = try { body?.string() } catch (e: Exception) { null }
        val err = raw?.let { runCatching { json.decodeFromString<ErrorResponse>(it) }.getOrNull() }
        close()
        throw ApiException(
            code = err?.code ?: "err_http_$code",
            status = code,
            message = err?.message ?: "HTTP $code ($pathForError)",
            details = err?.details ?: emptyList()
        )
    }

    private suspend inline fun <reified T> requestJson(request: Request, path: String): T {
        val response = execute(request).requireSuccess(path)
        val raw = response.body?.string() ?: error("Empty response for $path")
        return json.decodeFromString(raw)
    }

    private inline fun <reified T> jsonBody(body: T): okhttp3.RequestBody {
        val raw = if (body == null) "{}" else json.encodeToString(body)
        return raw.toRequestBody("application/json".toMediaType())
    }

    private fun builder(path: String) = Request.Builder().url(apiBase() + path)

    // ---------------- auth ----------------

    suspend fun register(username: String, displayName: String, password: String, deviceName: String?): AuthResponse {
        val req = RegisterRequest(username.trim(), displayName.trim(), password, deviceName?.trim()?.takeIf { it.isNotEmpty() })
        val resp = builder("/api/auth/register").post(jsonBody(req)).build()
        val auth = requestJson<AuthResponse>(resp, "/api/auth/register")
        saveAuth(auth)
        return auth
    }

    suspend fun login(username: String, password: String, deviceName: String?): AuthResponse {
        val req = LoginRequest(username.trim(), password, deviceName?.trim()?.takeIf { it.isNotEmpty() })
        val resp = builder("/api/auth/login").post(jsonBody(req)).build()
        val auth = requestJson<AuthResponse>(resp, "/api/auth/login")
        saveAuth(auth)
        return auth
    }

    /**
     * Сохранить результат входа. [activate] false — путь refresh (поток OkHttp): обновляем
     * только токен/профиль текущего активного аккаунта, активный контекст не трогаем,
     * иначе гонка с [switchServer] откатила бы его на старый аккаунт (#492, ревью).
     */
    private fun saveAuth(auth: AuthResponse, activate: Boolean = true) {
        val sid = server?.id ?: return
        val userJson = json.encodeToString(UserResponse(auth.id, auth.username, auth.displayName, null, null, false, null, null))
        if (!activate) {
            val accId = accountId ?: return
            // Токен пишем только если refresh вернул того же пользователя, что и активный аккаунт.
            if (accId.substringAfterLast(':') != auth.id) return
            sessions.saveAccessToken(sid, auth.accessToken, accId)
            sessions.saveCachedUser(sid, userJson, accId)
            return
        }
        // #492: аккаунт = (server, userId); вход создаёт/обновляет запись и делает её активной.
        val acc = kotlinx.coroutines.runBlocking {
            val a = accounts.upsertBy(sid, auth.id, auth.displayName, auth.username, touch = false)
            accounts.setActive(a.id)
            a
        }
        accountId = acc.id
        sessions.saveAccessToken(sid, auth.accessToken, acc.id)
        sessions.saveCachedUser(sid, userJson, acc.id)
    }

    fun cachedUser(): UserResponse? {
        val sid = server?.id ?: return null
        val raw = sessions.cachedUser(sid, accountId) ?: return null
        return runCatching { json.decodeFromString<UserResponse>(raw) }.getOrNull()
    }

    fun storeProfile(user: UserResponse) {
        val sid = server?.id ?: return
        sessions.saveCachedUser(sid, json.encodeToString(user), accountId)
    }

    /** Single-flight refresh used by the SSE client and the authenticator path. */
    suspend fun refreshSession(): Boolean = refreshMutex.withLock { refreshBlocking() }

    private fun refreshBlocking(): Boolean {
        val sid = server?.id ?: return false
        val req = Request.Builder()
            .url(apiBase() + "/api/auth/refresh")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            refreshClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    sessions.clear(sid, accountId)
                    onAuthExpired?.invoke()
                    false
                } else {
                    val auth = json.decodeFromString<AuthResponse>(resp.body!!.string())
                    saveAuth(auth, activate = false) // refresh не трогает активный контекст (#492)
                    true
                }
            }
        } catch (e: Exception) {
            false
        }
    }

    private inner class RefreshAuthenticator : Authenticator {
        override fun authenticate(route: Route?, response: Response): Request? {
            if (response.request.url.encodedPath.startsWith("/api/auth/")) return null
            if (response.request.header("X-Auth-Retry") != null) return null
            if (responseCount(response) >= 3) return null
            val ok = synchronized(refreshLock) {
                // Another thread may already have refreshed while we waited.
                val sid = server?.id ?: return null
                val acc = accountId
                val current = sessions.accessToken(sid, acc)
                val used = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
                if (current != null && used != null && current != used) true
                else refreshBlocking()
            }
            if (!ok) return null
            val sid = server?.id ?: return null
            val token = sessions.accessToken(sid, accountId) ?: return null
            return response.request.newBuilder()
                .header("Authorization", "Bearer $token")
                .header("X-Auth-Retry", "1")
                .build()
        }

        private fun responseCount(response: Response): Int {
            var r: Response? = response
            var count = 0
            while (r != null) { count++; r = r.priorResponse }
            return count
        }
    }

    suspend fun logout() {
        val sid = server?.id ?: return
        try {
            execute(builder("/api/auth/logout").post("{}".toRequestBody("application/json".toMediaType())).build())
                .requireSuccess("/api/auth/logout").close()
        } catch (e: ApiException) {
            if (e.status != 401) throw e
        } finally {
            sessions.clear(sid, accountId)
        }
    }

    suspend fun logoutAll() {
        val sid = server?.id ?: return
        try {
            execute(builder("/api/auth/logout-all").post("{}".toRequestBody("application/json".toMediaType())).build())
                .requireSuccess("/api/auth/logout-all").close()
        } catch (e: ApiException) {
            if (e.status != 401) throw e
        } finally {
            sessions.clear(sid, accountId)
        }
    }

    suspend fun sessions(): List<SessionResponse> {
        val resp = execute(builder("/api/auth/sessions").get().build())
            .requireSuccess("/api/auth/sessions")
        val raw = resp.body?.string() ?: "[]"
        return json.decodeFromString(raw)
    }

    /** #704: смена пароля; сервер отзывает остальные сеансы, текущий остаётся. 400 err_wrong_password — неверный текущий. */
    suspend fun changePassword(currentPassword: String, newPassword: String) {
        execute(builder("/api/users/me/password").post(jsonBody(ChangePasswordRequest(currentPassword, newPassword))).build())
            .requireSuccess("/api/users/me/password").close()
    }

    suspend fun revokeSession(sessionId: String) {
        execute(builder("/api/auth/sessions/$sessionId").delete().build())
            .requireSuccess("/api/auth/sessions/$sessionId").close()
    }

    // ---------------- users / profile ----------------

    suspend fun me(): UserResponse {
        val user = requestJson<UserResponse>(builder("/api/users/me").get().build(), "/api/users/me")
        storeProfile(user)
        return user
    }

    suspend fun updateMe(displayName: String?, statusText: String?): UserResponse {
        val body = UpdateProfileRequest(displayName, statusText)
        val user = requestJson<UserResponse>(
            builder("/api/users/me").patch(jsonBody(body)).build(), "/api/users/me"
        )
        storeProfile(user)
        return user
    }

    suspend fun userById(id: String): UserResponse =
        requestJson(builder("/api/users/$id").get().build(), "/api/users/$id")

    suspend fun searchUsers(query: String): List<UserResponse> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val resp = execute(builder("/api/users/search?q=$q").get().build())
            .requireSuccess("/api/users/search")
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    suspend fun uploadAvatarFromUri(uri: Uri): UserResponse {
        val (bytes, fileName, mime) = readUri(uri)
        val fileBody = bytes.toRequestBody(mime.toMediaType())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, fileBody)
            .build()
        val user = requestJson<UserResponse>(
            builder("/api/users/me/avatar").post(multipart).build(), "/api/users/me/avatar"
        )
        storeProfile(user)
        return user
    }

    suspend fun uploadAvatarBytes(bytes: ByteArray, fileName: String, mime: String): UserResponse {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaType()))
            .build()
        val user = requestJson<UserResponse>(
            builder("/api/users/me/avatar").post(multipart).build(), "/api/users/me/avatar"
        )
        storeProfile(user)
        return user
    }

    suspend fun deleteAvatar(): UserResponse {
        val user = requestJson<UserResponse>(
            builder("/api/users/me/avatar").delete().build(), "/api/users/me/avatar"
        )
        storeProfile(user)
        return user
    }

    // ---------------- #331: история фото профиля ----------------

    suspend fun userPhotos(userId: String): List<UserPhotoResponse> {
        val path = "/api/users/$userId/photos"
        val resp = execute(builder(path).get().build()).requireSuccess(path)
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    suspend fun deletePhoto(photoId: String): UserResponse {
        val path = "/api/users/me/photos/$photoId"
        return requestJson<UserResponse>(builder(path).delete().build(), path).also { storeProfile(it) }
    }

    suspend fun setMainPhoto(photoId: String): UserResponse {
        val path = "/api/users/me/photos/$photoId/main"
        return requestJson<UserResponse>(builder(path).put(ByteArray(0).toRequestBody(null)).build(), path).also { storeProfile(it) }
    }

    // ---------------- #333: своё имя и фото для контакта ----------------

    suspend fun setContactName(userId: String, name: String?): UserResponse {
        val path = "/api/users/$userId/contact/name"
        return requestJson(builder(path).put(jsonBody(ContactNameRequest(name))).build(), path)
    }

    suspend fun setContactAvatar(userId: String, bytes: ByteArray): UserResponse {
        val path = "/api/users/$userId/contact/avatar"
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "contact.jpg", bytes.toRequestBody("image/jpeg".toMediaType())).build()
        return requestJson(builder(path).post(multipart).build(), path)
    }

    suspend fun resetContactAvatar(userId: String): UserResponse {
        val path = "/api/users/$userId/contact/avatar"
        return requestJson(builder(path).delete().build(), path)
    }

    // ---------------- #504: контакты ----------------

    suspend fun addContact(userId: String, name: String? = null) {
        val path = "/api/users/$userId/contact"
        execute(builder(path).put(jsonBody(AddContactRequest(name))).build()).requireSuccess(path).close()
    }

    suspend fun removeContact(userId: String) {
        val path = "/api/users/$userId/contact"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    suspend fun contacts(cursor: String? = null, limit: Int = 50): ContactPage {
        val path = "/api/users/me/contacts?limit=$limit" + (cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")
        return requestJson(builder(path).get().build(), path)
    }

    // ---------------- #332: приватность фото профиля ----------------

    suspend fun avatarPrivacy(): AvatarPrivacyResponse =
        requestJson(builder("/api/users/me/privacy/avatar").get().build(), "/api/users/me/privacy/avatar")

    suspend fun setAvatarPrivacy(r: AvatarPrivacyRequest): AvatarPrivacyResponse =
        requestJson(builder("/api/users/me/privacy/avatar").put(jsonBody(r)).build(), "/api/users/me/privacy/avatar")

    suspend fun uploadPublicPhoto(bytes: ByteArray): AvatarPrivacyResponse {
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "public.jpg", bytes.toRequestBody("image/jpeg".toMediaType())).build()
        return requestJson(builder("/api/users/me/public-photo").post(multipart).build(), "/api/users/me/public-photo")
    }

    suspend fun deletePublicPhoto(): AvatarPrivacyResponse =
        requestJson(builder("/api/users/me/public-photo").delete().build(), "/api/users/me/public-photo")

    /** #371: возможности сервера (расшифровка голосовых и т.п.). */
    suspend fun features(): FeaturesResponse = requestJson(builder("/api/features").get().build(), "/api/features")

    /** #464: ICE-серверы для звонков (STUN + TURN с временной учёткой). */
    suspend fun iceServers(): IceServersResponse = requestJson(builder("/api/calls/ice-servers").get().build(), "/api/calls/ice-servers")

    // ---------------- #465: звонки 1:1 (только данные, UI — отдельной задачей) ----------------

    suspend fun startCall(chatId: String, video: Boolean): CallResponse =
        requestJson(builder("/api/calls").post(jsonBody(StartCallRequest(chatId, video))).build(), "/api/calls")

    suspend fun acceptCall(id: String): CallResponse = callAction(id, "accept")
    suspend fun declineCall(id: String): CallResponse = callAction(id, "decline")
    suspend fun hangupCall(id: String, failed: Boolean = false): CallResponse {
        val path = "/api/calls/$id/hangup"
        return requestJson(builder(path).post(jsonBody(HangupCallRequest(if (failed) "FAILED" else null))).build(), path)
    }

    private suspend fun callAction(id: String, action: String): CallResponse {
        val path = "/api/calls/$id/$action"
        return requestJson(builder(path).post(ByteArray(0).toRequestBody(null)).build(), path)
    }

    suspend fun sendCallOffer(id: String, sdp: String) = callSignal(id, "offer", jsonBody(CallSdpRequest(sdp)))
    suspend fun sendCallAnswer(id: String, sdp: String) = callSignal(id, "answer", jsonBody(CallSdpRequest(sdp)))
    suspend fun sendCallIce(id: String, candidate: String, sdpMid: String?, sdpMLineIndex: Int?) =
        callSignal(id, "ice", jsonBody(CallIceRequest(candidate, sdpMid, sdpMLineIndex)))
    /** «Камера включалась» — бабл итога станет видеозвонком. */
    suspend fun markCallVideo(id: String) = callSignal(id, "video", ByteArray(0).toRequestBody(null))

    private suspend fun callSignal(id: String, action: String, body: okhttp3.RequestBody) {
        val path = "/api/calls/$id/$action"
        execute(builder(path).post(body).build()).requireSuccess(path).close()
    }

    suspend fun callHistory(cursor: String? = null, limit: Int = 30): CallPage {
        val path = "/api/calls?limit=$limit" + (cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")
        return requestJson(builder(path).get().build(), path)
    }

    /** Мой текущий звонок (RINGING/ACTIVE) — догон после рестарта/потери SSE; null — нет (204). */
    suspend fun activeCall(): CallResponse? {
        val path = "/api/calls/active"
        val response = execute(builder(path).get().build()).requireSuccess(path)
        if (response.code == 204) { response.close(); return null }
        val raw = response.body?.string() ?: return null
        return json.decodeFromString(raw)
    }

    suspend fun getCall(id: String): CallResponse =
        requestJson(builder("/api/calls/$id").get().build(), "/api/calls/$id")

    /** #334: «Сейчас слушаю» (Redis с TTL на сервере, истории нет). */
    suspend fun setNowPlaying(artist: String, title: String) {
        val path = "/api/users/me/presence/music"
        execute(builder(path).put(jsonBody(NowPlayingRequest(artist.take(128), title.take(256)))).build()).requireSuccess(path).close()
    }

    suspend fun clearNowPlaying() {
        val path = "/api/users/me/presence/music"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    suspend fun callsPrivacy(): CallsPrivacy =
        requestJson(builder("/api/users/me/privacy/calls").get().build(), "/api/users/me/privacy/calls")

    suspend fun setCallsPrivacy(mode: String): CallsPrivacy =
        requestJson(builder("/api/users/me/privacy/calls").put(jsonBody(CallsPrivacy(mode))).build(), "/api/users/me/privacy/calls")

    /** #371: расшифровать голосовое (очередь на сервере; готовое придёт с message.updated). */
    suspend fun requestTranscription(attachmentId: String): TranscriptionResponse {
        val path = "/api/attachments/$attachmentId/transcription"
        return requestJson(builder(path).post(ByteArray(0).toRequestBody(null)).build(), path)
    }

    /** #351: отметить прослушивание голосового или кружка. */
    suspend fun markListened(attachmentId: String) {
        val path = "/api/attachments/$attachmentId/listened"
        execute(builder(path).post(ByteArray(0).toRequestBody(null)).build()).requireSuccess(path).close()
    }

    // ---------------- chat folders ----------------

    suspend fun chatFolders(): List<ChatFolderResponse> {
        val resp = execute(builder("/api/users/me/chat-folders").get().build())
            .requireSuccess("/api/users/me/chat-folders")
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    suspend fun createChatFolder(title: String, color: String?, sortOrder: Int?): ChatFolderResponse =
        requestJson(
            builder("/api/users/me/chat-folders").post(jsonBody(ChatFolderRequest(title, color, sortOrder))).build(),
            "/api/users/me/chat-folders"
        )

    suspend fun updateChatFolder(id: String, title: String, color: String?, sortOrder: Int?): ChatFolderResponse =
        requestJson(
            builder("/api/users/me/chat-folders/$id").patch(jsonBody(ChatFolderRequest(title, color, sortOrder))).build(),
            "/api/users/me/chat-folders/$id"
        )

    // ---------------- #327: опросы и списки ----------------

    suspend fun createPoll(chatId: String, r: CreatePollRequest): MessageResponse {
        val path = "/api/chats/$chatId/polls"
        return requestJson(builder(path).post(jsonBody(r)).build(), path)
    }

    suspend fun votePoll(chatId: String, messageId: String, optionIds: List<String>): MessageResponse {
        val path = "/api/chats/$chatId/messages/$messageId/poll/votes"
        return requestJson(builder(path).put(jsonBody(PollVoteRequest(optionIds))).build(), path)
    }

    suspend fun togglePollItem(chatId: String, messageId: String, optionId: String): MessageResponse {
        val path = "/api/chats/$chatId/messages/$messageId/poll/options/$optionId/toggle"
        return requestJson(builder(path).post(ByteArray(0).toRequestBody(null)).build(), path)
    }

    suspend fun closePoll(chatId: String, messageId: String): MessageResponse {
        val path = "/api/chats/$chatId/messages/$messageId/poll/close"
        return requestJson(builder(path).post(ByteArray(0).toRequestBody(null)).build(), path)
    }

    // ---------------- #318: фоны чатов ----------------

    suspend fun backgrounds(): List<ChatBackgroundResponse> {
        val resp = execute(builder("/api/users/me/backgrounds").get().build()).requireSuccess("/api/users/me/backgrounds")
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    /** [chatId] null — общий фон. */
    suspend fun setBackground(chatId: String?, spec: String): ChatBackgroundResponse {
        val path = "/api/users/me/backgrounds/${chatId ?: "default"}"
        return requestJson(builder(path).put(jsonBody(ChatBackgroundRequest(spec))).build(), path)
    }

    /** #405: фон чата для всех участников (OWNER/ADMIN канала или группы). */
    suspend fun setChatWallpaper(chatId: String, spec: String) {
        val path = "/api/chats/$chatId/wallpaper"
        execute(builder(path).put(jsonBody(ChatBackgroundRequest(spec))).build()).requireSuccess(path).close()
    }

    suspend fun resetChatWallpaper(chatId: String) {
        val path = "/api/chats/$chatId/wallpaper"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    /** #405: отключить (true) или вернуть фон чата у себя. */
    suspend fun setChatWallpaperHidden(chatId: String, hidden: Boolean) {
        val path = "/api/chats/$chatId/wallpaper/hidden"
        execute(builder(path).put(jsonBody(WallpaperHiddenRequest(hidden))).build()).requireSuccess(path).close()
    }

    suspend fun resetBackground(chatId: String?) {
        val path = "/api/users/me/backgrounds/${chatId ?: "default"}"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    suspend fun deleteChatFolder(id: String) {
        execute(builder("/api/users/me/chat-folders/$id").delete().build())
            .requireSuccess("/api/users/me/chat-folders/$id").close()
    }

    // ---------------- chats ----------------

    suspend fun createChat(request: CreateChatRequest): ChatResponse =
        requestJson(builder("/api/chats").post(jsonBody(request)).build(), "/api/chats")

    suspend fun chats(cursor: String?, limit: Int = 50): ChatPageResponse {
        val path = buildString {
            append("/api/chats?limit=$limit")
            if (!cursor.isNullOrBlank()) append("&cursor=${java.net.URLEncoder.encode(cursor, "UTF-8")}")
        }
        return requestJson(builder(path).get().build(), "/api/chats")
    }

    suspend fun chat(id: String): ChatResponse =
        requestJson(builder("/api/chats/$id").get().build(), "/api/chats/$id")

    suspend fun addParticipant(chatId: String, userId: String, role: String?): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/participants").post(jsonBody(AddParticipantRequest(userId, role))).build(),
            "/api/chats/$chatId/participants"
        )

    // #30: ссылки-приглашения
    suspend fun createInviteLink(chatId: String, expiresAt: String?, usageLimit: Int?): InviteLinkResponse =
        requestJson(
            builder("/api/chats/$chatId/invite-links").post(jsonBody(CreateInviteLinkRequest(expiresAt, usageLimit))).build(),
            "/api/chats/$chatId/invite-links"
        )

    suspend fun inviteLinks(chatId: String): List<InviteLinkResponse> =
        requestJson(builder("/api/chats/$chatId/invite-links").get().build(), "/api/chats/$chatId/invite-links")

    suspend fun revokeInviteLink(chatId: String, id: String) {
        execute(builder("/api/chats/$chatId/invite-links/$id").delete().build())
            .requireSuccess("/api/chats/$chatId/invite-links/$id").close()
    }

    suspend fun invitePreview(token: String): InviteLinkPreview =
        requestJson(builder("/api/invite-links/$token").get().build(), "/api/invite-links/{token}")

    suspend fun joinByInvite(token: String): ChatResponse =
        requestJson(
            builder("/api/invite-links/$token/join").post(jsonBody<Map<String, String>?>(null)).build(),
            "/api/invite-links/{token}/join"
        )

    /** #572: принять адресное приглашение (404 — не мне, 410 — отклонено/истекло). */
    suspend fun acceptChatInvite(chatId: String): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/invite/accept").post(ByteArray(0).toRequestBody(null)).build(),
            "/api/chats/{chatId}/invite/accept"
        )

    /** #572: отклонить адресное приглашение. */
    suspend fun declineChatInvite(chatId: String) {
        execute(builder("/api/chats/$chatId/invite/decline").post(ByteArray(0).toRequestBody(null)).build())
            .requireSuccess("/api/chats/{chatId}/invite/decline").close()
    }

    suspend fun setParticipantRole(chatId: String, userId: String, role: String): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/participants/$userId").patch(jsonBody(SetParticipantRoleRequest(role))).build(),
            "/api/chats/$chatId/participants/$userId"
        )

    suspend fun removeParticipant(chatId: String, userId: String) {
        execute(builder("/api/chats/$chatId/participants/$userId").delete().build())
            .requireSuccess("/api/chats/$chatId/participants/$userId").close()
    }

    suspend fun updateChannelSettings(chatId: String, allowComments: Boolean): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/settings").patch(jsonBody(ChannelSettingsRequest(allowComments))).build(),
            "/api/chats/$chatId/settings"
        )

    // ---------------- #82: описание и аватарка чата ----------------

    suspend fun updateChatProfile(chatId: String, description: String): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/profile").patch(jsonBody(ChatProfileRequest(description))).build(),
            "/api/chats/$chatId/profile"
        )

    suspend fun uploadChatAvatarBytes(chatId: String, bytes: ByteArray, fileName: String, mime: String): ChatResponse {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaType()))
            .build()
        return requestJson(
            builder("/api/chats/$chatId/avatar").post(multipart).build(), "/api/chats/$chatId/avatar"
        )
    }

    suspend fun deleteChatAvatar(chatId: String): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/avatar").delete().build(), "/api/chats/$chatId/avatar"
        )

    suspend fun assignFolder(chatId: String, folderId: String?) {
        // folderId=null must be sent explicitly: encode the JSON by hand.
        val raw = if (folderId == null) """{"folderId":null}""" else """{"folderId":"$folderId"}"""
        execute(
            builder("/api/chats/$chatId/folder")
                .patch(raw.toRequestBody("application/json".toMediaType())).build()
        ).requireSuccess("/api/chats/$chatId/folder").close()
    }

    // ---------------- #7/#85: настройки чата, закрепление, очистка истории ----------------

    /** Уведомления чата: null-поля не меняются; muted=false снимает mute, mutedUntil=null при muted=true — навсегда. */
    suspend fun updateNotificationSettings(
        chatId: String,
        muted: Boolean? = null,
        mutedUntil: String? = null,
        preview: Boolean? = null,
        sound: Boolean? = null,
        vibrate: Boolean? = null
    ): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/notifications")
                .patch(jsonBody(ChatNotificationSettingsRequest(muted, mutedUntil, preview, sound, vibrate))).build(),
            "/api/chats/$chatId/notifications"
        )

    /** #697: сообщаем серверу версию клиента (204). */
    suspend fun reportAppVersion(version: String) {
        val path = "/api/users/me/app-version"
        execute(builder(path).post(jsonBody(AppVersionRequest("android", version))).build()).requireSuccess(path).close()
    }

    /** #733: заметки «Что нового» версий (from, to] — для диалога обновления; null — заметок нет. */
    suspend fun releaseNotes(from: String, to: String): String? {
        val path = "/api/users/me/release-notes?from=${java.net.URLEncoder.encode(from, "UTF-8")}&to=${java.net.URLEncoder.encode(to, "UTF-8")}"
        return requestJson<ReleaseNotesResponse>(builder(path).get().build(), path).text
    }

    suspend fun userNotificationSettings(): UserNotificationSettings =
        requestJson(builder("/api/users/me/notification-settings").get().build(), "/api/users/me/notification-settings")

    suspend fun setReleaseNotesOptOut(optOut: Boolean): UserNotificationSettings =
        requestJson(
            builder("/api/users/me/notification-settings").patch(jsonBody(UserNotificationSettings(optOut))).build(),
            "/api/users/me/notification-settings"
        )

    suspend fun pinChat(chatId: String): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/pin").put(ByteArray(0).toRequestBody(null)).build(),
            "/api/chats/$chatId/pin"
        )

    suspend fun unpinChat(chatId: String): ChatResponse =
        requestJson(builder("/api/chats/$chatId/pin").delete().build(), "/api/chats/$chatId/pin")

    suspend fun pinMessage(chatId: String, messageId: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/pinned-messages/$messageId").put(ByteArray(0).toRequestBody(null)).build(),
            "/api/chats/$chatId/pinned-messages/$messageId"
        )

    // #28: отложенные сообщения
    suspend fun scheduledMessages(chatId: String): List<ScheduledMessageResponse> {
        val path = "/api/chats/$chatId/scheduled-messages"
        return requestJson(builder(path).get().build(), path)
    }

    suspend fun scheduleMessage(chatId: String, body: String, sendAt: String, replyToMessageId: String?, topicId: String? = null): ScheduledMessageResponse {
        val path = "/api/chats/$chatId/scheduled-messages"
        return requestJson(builder(path).post(jsonBody(ScheduledMessageRequest(body, sendAt, replyToMessageId, topicId))).build(), path)
    }

    suspend fun updateScheduledMessage(chatId: String, id: String, body: String?, sendAt: String?): ScheduledMessageResponse {
        val path = "/api/chats/$chatId/scheduled-messages/$id"
        return requestJson(builder(path).patch(jsonBody(ScheduledMessagePatch(body, sendAt))).build(), path)
    }

    suspend fun cancelScheduledMessage(chatId: String, id: String) {
        val path = "/api/chats/$chatId/scheduled-messages/$id"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    suspend fun unpinMessage(chatId: String) {
        runCatching {
            execute(builder("/api/chats/$chatId/pinned-messages").delete().build()).close()
        }
    }

    suspend fun clearHistory(chatId: String) {
        execute(builder("/api/chats/$chatId/messages").delete().build())
            .requireSuccess("/api/chats/$chatId/messages").close()
    }

    /** #72: выйти из группы/канала. */
    suspend fun leaveChat(chatId: String) {
        execute(builder("/api/chats/$chatId/leave").post(ByteArray(0).toRequestBody(null)).build())
            .requireSuccess("/api/chats/$chatId/leave").close()
    }

    /** #72: удалить группу/канал (только OWNER). */
    suspend fun deleteChat(chatId: String) {
        execute(builder("/api/chats/$chatId").delete().build())
            .requireSuccess("/api/chats/$chatId").close()
    }

    // ---------------- messages ----------------

    suspend fun sendMessage(
        chatId: String,
        body: String?,
        attachmentIds: List<String>?,
        parentMessageId: String?,
        stickerId: String? = null,
        nonce: String? = null,
        replyToMessageId: String? = null,
        /** #31: ключ идемпотентности — повтор из очереди не создаёт дубль на сервере. */
        clientNonce: String? = null,
        quoteText: String? = null,
        quoteOffset: Int? = null,
        /** #424: тема форума; null — General / обычный чат. */
        topicId: String? = null,
        /** #586: поделиться профилем (body сервер ставит сам). */
        contactUserId: String? = null
    ): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages")
                .post(jsonBody(SendMessageRequest(body, attachmentIds, parentMessageId, stickerId, nonce, replyToMessageId, clientNonce, quoteText, quoteOffset, topicId, contactUserId))).build(),
            "/api/chats/$chatId/messages"
        )

    /** #700: данные inline-бота (404 — у бота inline выключен или бота нет). */
    suspend fun inlineBot(username: String): InlineBot {
        val u = java.net.URLEncoder.encode(username.trimStart('@'), "UTF-8")
        return requestJson(builder("/api/inline/bot?username=$u").get().build(), "/api/inline/bot")
    }

    /** #700: inline-запрос «@bot запрос»; сервер ждёт бота до ~10 с, затем отдаёт пустой ответ. */
    suspend fun inlineQuery(botUsername: String, query: String, offset: String = "", chatId: String? = null): InlineAnswerResponse {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        val path = buildString {
            append("/api/inline?botUsername=${enc(botUsername.trimStart('@'))}&q=${enc(query)}&offset=${enc(offset)}")
            if (!chatId.isNullOrBlank()) append("&chatId=$chatId")
        }
        return requestJson(builder(path).get().build(), "/api/inline")
    }

    /** #700: отправить выбранный inline-результат от своего имени («via @bot»). */
    suspend fun inlineSend(request: InlineSendRequest): MessageResponse =
        requestJson(builder("/api/inline/send").post(jsonBody(request)).build(), "/api/inline/send")

    /** #692: нажатие callback-кнопки; сервер ждёт бота до ~10 с (readTimeout клиента — 30 с). */
    suspend fun botCallback(chatId: String, messageId: String, data: String): CallbackAnswerResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId/callback").post(jsonBody(CallbackRequest(data))).build(),
            "/api/chats/$chatId/messages/callback"
        )

    /** #692: команды ботов чата для подсказки по «/» (описания — на языке приложения). */
    suspend fun botCommands(chatId: String): List<BotCommandResponse> =
        requestJson(
            builder("/api/chats/$chatId/bot-commands")
                .header("Accept-Language", java.util.Locale.getDefault().toLanguageTag()).get().build(),
            "/api/chats/bot-commands"
        )

    /** #700: URL превью результата (картинка; грузится с авторизацией клиента). */
    fun inlinePreviewUrl(queryId: String, resultId: String): String =
        apiBase() + "/api/inline/$queryId/results/" + java.net.URLEncoder.encode(resultId, "UTF-8").replace("+", "%20") + "/preview"

    suspend fun readReceipts(chatId: String, messageId: String): ReadReceiptsResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId/read-receipts").get().build(),
            "/api/chats/$chatId/messages/$messageId/read-receipts"
        )

    suspend fun forwardMessage(targetChatId: String, sourceMessageId: String): MessageResponse =
        requestJson(
            builder("/api/chats/$targetChatId/messages/forward")
                .post(jsonBody(ForwardMessageRequest(sourceMessageId))).build(),
            "/api/chats/$targetChatId/messages/forward"
        )

    suspend fun history(
        chatId: String,
        before: String? = null,
        after: String? = null,
        type: String? = null,
        limit: Int = 50,
        topicId: String? = null
    ): List<MessageResponse> {
        val path = historyPath(chatId, before, after, type, limit, topicId)
        val page = requestJson<MessagePageResponse>(builder(path).get().build(), "/api/chats/$chatId/messages")
        return page.items
    }

    /** #424: включить/выключить режим тем в группе. */
    suspend fun setForum(chatId: String, enabled: Boolean): ChatResponse =
        requestJson(
            builder("/api/chats/$chatId/forum").patch(jsonBody(ForumRequest(enabled))).build(),
            "/api/chats/$chatId/forum"
        )

    suspend fun topics(chatId: String): List<TopicResponse> =
        requestJson(builder("/api/chats/$chatId/topics").get().build(), "/api/chats/$chatId/topics")

    suspend fun createTopic(chatId: String, title: String): TopicResponse =
        requestJson(
            builder("/api/chats/$chatId/topics").post(jsonBody(CreateTopicRequest(title))).build(),
            "/api/chats/$chatId/topics"
        )

    suspend fun updateTopic(chatId: String, topicId: String, title: String? = null, closed: Boolean? = null): TopicResponse =
        requestJson(
            builder("/api/chats/$chatId/topics/$topicId").patch(jsonBody(UpdateTopicRequest(title = title, closed = closed))).build(),
            "/api/chats/$chatId/topics/{id}"
        )

    /** #621: mute темы для себя; muted=true без даты — «навсегда». */
    suspend fun setTopicMuted(chatId: String, topicId: String, muted: Boolean, mutedUntil: String? = null): TopicResponse =
        requestJson(
            builder("/api/chats/$chatId/topics/$topicId/notifications").patch(jsonBody(TopicNotificationsRequest(muted, mutedUntil))).build(),
            "/api/chats/$chatId/topics/{id}/notifications"
        )

    suspend fun deleteTopic(chatId: String, topicId: String) {
        val path = "/api/chats/$chatId/topics/$topicId"
        execute(builder(path).delete().build()).requireSuccess(path).close()
    }

    suspend fun markTopicRead(chatId: String, topicId: String) {
        val path = "/api/chats/$chatId/topics/$topicId/read"
        execute(builder(path).post(jsonBody(MarkReadRequest())).build()).requireSuccess(path).close()
    }

    suspend fun searchMessages(chatId: String, query: String, cursor: String? = null, limit: Int = 50): MessagePageResponse {
        val path = buildString {
            append("/api/chats/$chatId/messages/search?query=${java.net.URLEncoder.encode(query, "UTF-8")}&limit=$limit")
            if (!cursor.isNullOrBlank()) append("&cursor=${java.net.URLEncoder.encode(cursor, "UTF-8")}")
        }
        return requestJson(builder(path).get().build(), "/api/chats/$chatId/messages/search")
    }

    suspend fun comments(chatId: String, postId: String, cursor: String? = null, limit: Int = 50): MessagePageResponse {
        val path = buildString {
            append("/api/chats/$chatId/messages/$postId/comments?limit=$limit")
            if (!cursor.isNullOrBlank()) append("&cursor=${java.net.URLEncoder.encode(cursor, "UTF-8")}")
        }
        return requestJson(builder(path).get().build(), "/api/chats/$chatId/messages/$postId/comments")
    }

    /** #253: каналы, где я владелец или админ, с последним комментарием и числом непрочитанных. */
    suspend fun commentThreads(): List<CommentThreadResponse> =
        requestJson(builder("/api/chats/comment-threads").get().build(), "/api/chats/comment-threads")

    /** #253: комментарии ко всем постам канала (только владелец и админы). */
    suspend fun channelComments(chatId: String, cursor: String? = null, limit: Int = 50): ChannelCommentsResponse {
        val path = buildString {
            append("/api/chats/$chatId/comments?limit=$limit")
            if (!cursor.isNullOrBlank()) append("&cursor=${java.net.URLEncoder.encode(cursor, "UTF-8")}")
        }
        return requestJson(builder(path).get().build(), "/api/chats/$chatId/comments")
    }

    /** #253: отметить прочитанными комментарии под всеми постами канала. */
    suspend fun markChannelCommentsRead(chatId: String) {
        execute(builder("/api/chats/$chatId/comments/read").post(ByteArray(0).toRequestBody(null)).build())
            .requireSuccess("/api/chats/$chatId/comments/read").close()
    }

    suspend fun editMessage(chatId: String, messageId: String, body: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId").patch(jsonBody(EditMessageRequest(body))).build(),
            "/api/chats/$chatId/messages/$messageId"
        )

    suspend fun deleteMessage(chatId: String, messageId: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId").delete().build(),
            "/api/chats/$chatId/messages/$messageId"
        )

    /** Поставить реакцию (#9); заменяет прежнюю мою реакцию. Возвращает сообщение со свежими реакциями. */
    suspend fun setReaction(chatId: String, messageId: String, emoji: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId/reaction").put(jsonBody(ReactionRequest(emoji))).build(),
            "/api/chats/$chatId/messages/$messageId/reaction"
        )

    /** Снять мою реакцию (#9). */
    suspend fun removeReaction(chatId: String, messageId: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId/reaction").delete().build(),
            "/api/chats/$chatId/messages/$messageId/reaction"
        )

    /** Кто поставил реакцию (#59): пользователи с эмодзи, свежие сверху. */
    suspend fun reactionUsers(chatId: String, messageId: String): List<ReactionUserResponse> =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId/reactions").get().build(),
            "/api/chats/$chatId/messages/$messageId/reactions"
        )

    /** Одно сообщение — подтянуть после SSE-события message.updated/deleted (#4). */
    suspend fun message(chatId: String, messageId: String): MessageResponse =
        requestJson(
            builder("/api/chats/$chatId/messages/$messageId").get().build(),
            "/api/chats/$chatId/messages/$messageId"
        )

    /** «Печатает…» (#4): best-effort, ошибки не показываем. */
    suspend fun sendTyping(chatId: String) {
        runCatching {
            execute(
                builder("/api/chats/$chatId/typing").post(ByteArray(0).toRequestBody(null)).build()
            ).close()
        }
    }

    // ---------------- presence (#93) ----------------

    /** Я на переднем плане: продлевает online (TTL на сервере ~150 с, шлём раз в ~60 с). */
    suspend fun touchPresence() {
        runCatching {
            execute(builder("/api/users/me/presence").post(ByteArray(0).toRequestBody(null)).build()).close()
        }
    }

    /** Ушёл в фон: снимает online, сервер записывает lastSeenAt. Демон SSE при этом продолжает слушать. */
    suspend fun clearPresence() {
        runCatching {
            execute(builder("/api/users/me/presence").delete().build()).close()
        }
    }

    // ---------------- UnifiedPush (#11) ----------------

    /** Регистрация endpoint'а дистрибьютора (идемпотентна: тот же (user, endpoint) — без дублей). */
    suspend fun registerPushEndpoint(endpoint: String, distributor: String?): PushRegistrationResponse =
        requestJson(
            builder("/api/users/me/push-registrations")
                .post(jsonBody(PushRegistrationRequest(endpoint, distributor?.trim()?.takeIf { it.isNotEmpty() })))
                .build(),
            "/api/users/me/push-registrations"
        )

    suspend fun listPushRegistrations(): List<PushRegistrationResponse> =
        requestJson(builder("/api/users/me/push-registrations").get().build(), "/api/users/me/push-registrations")

    /** Удаление регистрации при logout/выключении пуша: best-effort, ошибки не показываем. */
    suspend fun deletePushRegistration(id: String) {
        runCatching {
            execute(builder("/api/users/me/push-registrations/$id").delete().build()).close()
        }
    }

    suspend fun markRead(chatId: String, upTo: String? = null) {
        try {
            execute(
                builder("/api/chats/$chatId/read").post(jsonBody(MarkReadRequest(upTo))).build()
            ).requireSuccess("/api/chats/$chatId/read").close()
        } catch (e: ApiException) {
            // best-effort: unread counters refresh on the next list load anyway
        }
    }

    /** #83: отметить тред комментариев под постом прочитанным; best-effort — ошибки не показываем. */
    suspend fun markCommentsRead(chatId: String, postId: String) {
        try {
            execute(
                builder("/api/chats/$chatId/messages/$postId/comments/read")
                    .post(ByteArray(0).toRequestBody(null)).build()
            ).requireSuccess("/api/chats/$chatId/messages/$postId/comments/read").close()
        } catch (e: ApiException) {
            // best-effort: бейдж обновится при следующем перечитывании ленты
        }
    }

    // ---------------- attachments ----------------

    suspend fun uploadAttachment(
        uri: Uri,
        kind: String? = null,
        durationSec: Int? = null,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): AttachmentResponse {
        val (bytes, fileName, mime) = readUri(uri)
        return uploadBytes(bytes, fileName, mime, kind, durationSec, onProgress = onProgress)
    }

    suspend fun uploadFile(
        file: File,
        kind: String? = null,
        durationSec: Int? = null,
        waveform: String? = null,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): AttachmentResponse {
        val mime = context.contentResolver.getType(Uri.fromFile(file))
            ?: guessMimeType(file.name)
        return uploadBytes(file.readBytes(), file.name, mime, kind, durationSec, waveform, onProgress = onProgress)
    }

    suspend fun uploadAttachmentBytes(
        bytes: ByteArray,
        fileName: String,
        mime: String,
        kind: String? = null,
        durationSec: Int? = null,
        waveform: String? = null
    ): AttachmentResponse = uploadBytes(bytes, fileName, mime, kind, durationSec, waveform)

    // ---------------- #84: дозагрузка файла частями ----------------

    /** Размер чанка дозагрузки: 512 КБ. */
    companion object { private const val CHUNK_SIZE = 512 * 1024 }

    private suspend fun startUpload(
        fileName: String, mime: String, sizeBytes: Long,
        kind: String?, durationSec: Int?, waveform: String?
    ): UploadStatusResponse =
        requestJson(
            builder("/api/attachments/uploads")
                .post(jsonBody(StartUploadRequest(fileName, mime, sizeBytes, kind, durationSec, waveform))).build(),
            "/api/attachments/uploads"
        )

    /** Текущее состояние дозагрузки (смещение для продолжения после обрыва). */
    suspend fun uploadStatus(uploadId: String): UploadStatusResponse =
        requestJson(builder("/api/attachments/uploads/$uploadId").get().build(), "/api/attachments/uploads/$uploadId")

    private suspend fun uploadChunk(uploadId: String, offset: Long, chunk: ByteArray): UploadStatusResponse =
        requestJson(
            builder("/api/attachments/uploads/$uploadId?offset=$offset")
                .put(chunk.toRequestBody("application/octet-stream".toMediaType())).build(),
            "/api/attachments/uploads/$uploadId"
        )

    private suspend fun completeUpload(uploadId: String): AttachmentResponse =
        requestJson(
            builder("/api/attachments/uploads/$uploadId/complete").post(ByteArray(0).toRequestBody(null)).build(),
            "/api/attachments/uploads/$uploadId/complete"
        )

    suspend fun cancelUpload(uploadId: String) {
        runCatching { execute(builder("/api/attachments/uploads/$uploadId").delete().build()).close() }
    }

    /**
     * Загрузка файла частями из кэша: файл читается по 512 КБ (не целиком в память),
     * чанк ретраится, при обрыве продолжает с серверного receivedSize.
     * onProgress(written, total) вызывается после каждого принятого чанка.
     */
    suspend fun uploadFileChunked(
        file: File,
        kind: String? = null,
        durationSec: Int? = null,
        waveform: String? = null,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): AttachmentResponse {
        val mime = context.contentResolver.getType(Uri.fromFile(file)) ?: guessMimeType(file.name)
        val session = try {
            startUpload(file.name, mime, file.length(), kind, durationSec, waveform)
        } catch (e: ApiException) {
            // Старый сервер без resumable-загрузки (404/405): грузим как раньше одним запросом.
            if (e.status == 404 || e.status == 405) return uploadFile(file, kind, durationSec, waveform)
            throw e
        }
        var offset = session.receivedSize
        try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(CHUNK_SIZE)
                while (offset < session.totalSize) {
                    raf.seek(offset)
                    val available = session.totalSize - offset
                    val readSize = minOf(CHUNK_SIZE.toLong(), available).toInt()
                    val n = raf.read(buf, 0, readSize).takeIf { it > 0 } ?: 1
                    // n > 0 гарантированно thanks to takeIf; копируем ровно прочитанные байты
                    val data = buf.copyOfRange(0, n)
                    var attempt = 0
                    while (true) {
                        try {
                            offset = uploadChunk(session.uploadId, offset, data).receivedSize
                            onProgress?.invoke(offset, session.totalSize)
                            break
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            if (++attempt >= 3) throw e
                            kotlinx.coroutines.delay(500L * attempt)
                            // #421: сервер мог принять кусок, а ответ потеряться. Тогда его смещение уже другое — и данные
                            // надо перечитать с него, а не слать старый кусок по новому смещению (дубль → битый файл).
                            val server = runCatching { uploadStatus(session.uploadId).receivedSize }.getOrDefault(offset)
                            if (server != offset) { offset = server; onProgress?.invoke(offset, session.totalSize); break }
                        }
                    }
                }
            }
            val att = completeUpload(session.uploadId)
            return att
        } catch (e: Exception) {
            runCatching { cancelUpload(session.uploadId) }
            throw e
        }
    }

    private suspend fun uploadBytes(
        bytes: ByteArray,
        fileName: String,
        mime: String,
        kind: String?,
        durationSec: Int?,
        waveform: String? = null,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): AttachmentResponse {
        val mediaType = mime.toMediaType()
        val body = if (onProgress == null) bytes.toRequestBody(mediaType)
                   else ProgressRequestBody(bytes, mediaType, onProgress)
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, body)
        if (!kind.isNullOrBlank()) multipart.addFormDataPart("kind", kind)
        if (durationSec != null) multipart.addFormDataPart("durationSec", durationSec.toString())
        if (!waveform.isNullOrBlank()) multipart.addFormDataPart("waveform", waveform)
        return requestJson(
            builder("/api/attachments").post(multipart.build()).build(),
            "/api/attachments"
        )
    }

    /**
     * Потоковое скачивание вложения с прогрессом и паузой: [appendFrom] > 0 шлёт Range —
     * сервер отвечает 206 и мы дописываем в тот же файл (200 — сервер проигнорировал,
     * начинаем заново). [onProgress] вызывается не чаще раза в 256 КБ; отмена корутины
     * обрывает поток, частичный файл остаётся для продолжения.
     */
    suspend fun downloadAttachmentTo(
        id: String,
        dest: File,
        appendFrom: Long = 0L,
        onProgress: ((read: Long, total: Long) -> Unit)? = null
    ) {
        withContext(Dispatchers.IO) {
            val requestBuilder = builder("/api/attachments/$id/content").get()
            if (appendFrom > 0) requestBuilder.header("Range", "bytes=$appendFrom-")
            val response = try {
                baseClient.newCall(requestBuilder.build()).execute()
            } catch (e: IOException) {
                throw ApiException(0, "err_network", e.message ?: "Network error")
            }
            response.use { resp ->
                if (!resp.isSuccessful) {
                    val raw = try { resp.body?.string() } catch (e: Exception) { null }
                    val err = raw?.let { runCatching { json.decodeFromString<ErrorResponse>(it) }.getOrNull() }
                    throw ApiException(resp.code, err?.code ?: "err_http_${resp.code}", err?.message ?: "HTTP ${resp.code}")
                }
                // 206 на наш Range — продолжаем с того же байта; иначе пишем файл заново.
                val resumed = appendFrom > 0 && resp.code == 206
                val base = if (resumed) appendFrom else 0L
                val bodyLength = resp.body?.contentLength() ?: -1L
                val total = if (bodyLength >= 0) base + bodyLength else -1L
                dest.parentFile?.mkdirs()
                val input = resp.body?.byteStream()
                    ?: throw ApiException(resp.code, "err_empty_body", "Empty body")
                val out = java.io.FileOutputStream(dest, resumed)
                try {
                    var read = base
                    var lastReport = base
                    val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive() // пауза/отмена — обрываем сразу
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (onProgress != null && read - lastReport >= 262_144L) {
                            lastReport = read
                            onProgress(read, total)
                        }
                    }
                    out.flush()
                    onProgress?.invoke(read, total)
                } finally {
                    out.close()
                }
            }
        }
    }

    suspend fun downloadBytes(pathOrUrl: String, authenticated: Boolean = true): ByteArray =
        withContext(Dispatchers.IO) {
            val url = absoluteUrl(pathOrUrl)
            val req = Request.Builder().url(url).get().build()
            val response = if (authenticated) {
                baseClient.newCall(req).execute()
            } else {
                probeClient.newCall(req).execute()
            }
            response.use {
                if (!it.isSuccessful) throw ApiException(it.code, "err_http_${it.code}", "HTTP ${it.code}")
                it.body?.bytes() ?: ByteArray(0)
            }
        }

    suspend fun deleteAttachment(id: String) {
        execute(builder("/api/attachments/$id").delete().build())
            .requireSuccess("/api/attachments/$id").close()
    }

    // ---------------- sticker packs ----------------

    suspend fun stickerPacksCatalog(search: String? = null, kind: String? = null): List<StickerPackResponse> {
        val q = buildList {
            if (!search.isNullOrBlank()) add("search=${java.net.URLEncoder.encode(search, "UTF-8")}")
            if (!kind.isNullOrBlank()) add("kind=${java.net.URLEncoder.encode(kind, "UTF-8")}")
        }
        val path = if (q.isEmpty()) "/api/sticker-packs" else "/api/sticker-packs?" + q.joinToString("&")
        val resp = execute(builder(path).get().build()).requireSuccess(path)
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    suspend fun myStickerPacks(kind: String? = null): List<StickerPackResponse> {
        val path = if (kind.isNullOrBlank()) "/api/users/me/sticker-packs"
        else "/api/users/me/sticker-packs?kind=${java.net.URLEncoder.encode(kind, "UTF-8")}"
        val resp = execute(builder(path).get().build()).requireSuccess(path)
        return json.decodeFromString(resp.body?.string() ?: "[]")
    }

    /** Порядок установленных паков вида [kind] (STICKER|EMOJI): 204, 400 при неверном наборе. */
    suspend fun reorderStickerPacks(kind: String, packIds: List<String>) {
        val path = "/api/sticker-packs/order?kind=${java.net.URLEncoder.encode(kind, "UTF-8")}"
        execute(builder(path).put(jsonBody(ReorderPacksRequest(packIds))).build()).requireSuccess(path).close()
    }

    suspend fun stickerPackDetail(packId: String): StickerPackDetailResponse =
        requestJson(builder("/api/sticker-packs/$packId").get().build(), "/api/sticker-packs/$packId")

    suspend fun createStickerPack(title: String, description: String?, isPublic: Boolean, kind: String? = null): StickerPackResponse =
        requestJson(
            builder("/api/sticker-packs")
                .post(jsonBody(CreateStickerPackRequest(title, description, isPublic, kind))).build(),
            "/api/sticker-packs"
        )

    suspend fun updateStickerPack(
        packId: String,
        title: String?,
        description: String?,
        previewStickerId: String?,
        isPublic: Boolean?
    ): StickerPackResponse =
        requestJson(
            builder("/api/sticker-packs/$packId")
                .patch(jsonBody(UpdateStickerPackRequest(title, description, previewStickerId, isPublic))).build(),
            "/api/sticker-packs/$packId"
        )

    suspend fun deleteStickerPack(packId: String) {
        execute(builder("/api/sticker-packs/$packId").delete().build())
            .requireSuccess("/api/sticker-packs/$packId").close()
    }

    suspend fun addStickerBytes(
        packId: String, bytes: ByteArray, fileName: String, mime: String, emoji: String? = null,
        name: String? = null, emojis: List<String>? = null, keywords: List<String>? = null
    ): StickerResponse {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaType()))
            .apply { if (!emoji.isNullOrBlank()) addFormDataPart("emoji", emoji.trim().take(32)) }
            .apply { if (!name.isNullOrBlank()) addFormDataPart("name", name.trim()) }
            .apply { emojis?.forEach { addFormDataPart("emojis", it) } }
            .apply { keywords?.forEach { addFormDataPart("keywords", it) } }
            .build()
        return requestJson(
            builder("/api/sticker-packs/$packId/stickers").post(multipart).build(),
            "/api/sticker-packs/$packId/stickers"
        )
    }

    suspend fun updateSticker(
        packId: String, stickerId: String, name: String?, emojis: List<String>?, keywords: List<String>?
    ): StickerResponse =
        requestJson(
            builder("/api/sticker-packs/$packId/stickers/$stickerId")
                .patch(jsonBody(UpdateStickerRequest(name, emojis, keywords))).build(),
            "/api/sticker-packs/$packId/stickers/$stickerId"
        )

    /** #603: порядок стикеров своего пака (PUT …/stickers/order → 204). */
    suspend fun reorderStickers(packId: String, stickerIds: List<String>) {
        val path = "/api/sticker-packs/$packId/stickers/order"
        execute(builder(path).put(jsonBody(ReorderStickersRequest(stickerIds))).build()).requireSuccess(path).close()
    }

    /** #603: замена картинки готового стикера (rev+1). */
    suspend fun replaceStickerBytes(packId: String, stickerId: String, bytes: ByteArray, fileName: String, mime: String): StickerResponse {
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaType()))
            .build()
        val path = "/api/sticker-packs/$packId/stickers/$stickerId/content"
        return requestJson(builder(path).put(multipart).build(), path)
    }

    suspend fun deleteSticker(packId: String, stickerId: String) {
        execute(builder("/api/sticker-packs/$packId/stickers/$stickerId").delete().build())
            .requireSuccess("/api/sticker-packs/$packId/stickers/$stickerId").close()
    }

    suspend fun installStickerPack(packId: String): StickerPackResponse =
        requestJson(
            builder("/api/sticker-packs/$packId/install").post("{}".toRequestBody("application/json".toMediaType())).build(),
            "/api/sticker-packs/$packId/install"
        )

    suspend fun uninstallStickerPack(packId: String) {
        execute(builder("/api/users/me/sticker-packs/$packId").delete().build())
            .requireSuccess("/api/users/me/sticker-packs/$packId").close()
    }

    suspend fun downloadStickerTo(packId: String, stickerId: String, dest: File, rev: Int = 0) {
        val q = if (rev > 0) "?v=$rev" else ""
        val response = execute(
            builder("/api/sticker-packs/$packId/stickers/$stickerId/content$q").get().build()
        ).requireSuccess("/api/sticker-packs/$packId/stickers/$stickerId/content")
        withContext(Dispatchers.IO) {
            dest.parentFile?.mkdirs()
            response.body?.byteStream()?.use { input -> dest.outputStream().use { input.copyTo(it) } }
            response.close()
        }
    }

    // ---------------- admin ----------------

    suspend fun adminSettings(): AdminSettingsResponse =
        requestJson(builder("/api/admin/settings").get().build(), "/api/admin/settings")

    suspend fun updateAdminSettings(maxUploadSizeMb: Int): AdminSettingsResponse =
        requestJson(
            builder("/api/admin/settings").put(jsonBody(UpdateAdminSettingsRequest(maxUploadSizeMb))).build(),
            "/api/admin/settings"
        )

    // ---------------- probe ----------------

    /** Reachability + certificate check for a candidate server URL (no auth). */
    suspend fun probe(apiUrl: String): Boolean = withContext(Dispatchers.IO) {
        val url = (apiUrl.trimEnd('/') + "/api/users/me").toHttpUrlOrNull() ?: return@withContext false
        val req = Request.Builder().url(url).get().build()
        try {
            probeClient.newCall(req).execute().use { it.code < 600 }
        } catch (e: Exception) {
            false
        }
    }

    // ---------------- helpers ----------------

    private fun readUri(uri: Uri): Triple<ByteArray, String, String> {
        var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var mime: String? = null
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) fileName = c.getString(idx) ?: fileName
            }
        }
        mime = context.contentResolver.getType(uri)
        val bytes = if (uri.scheme == "file") {
            runCatching { uri.toFile().readBytes() }.getOrElse { context.contentResolver.openInputStream(uri)?.readBytes() ?: ByteArray(0) }
        } else {
            context.contentResolver.openInputStream(uri)?.readBytes() ?: ByteArray(0)
        }
        if (mime.isNullOrBlank()) mime = guessMimeType(fileName)
        return Triple(bytes, fileName, mime)
    }

    private fun guessMimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "webm" -> "video/webm"
            "m4a", "aac" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    /**
     * Persists the httpOnly refresh cookie (and any others the server sets)
     * between restarts, encrypted via [SessionStore].
     */
    private class PersistentCookieJar(
        private val sessions: SessionStore,
        private val serverProvider: () -> ServerConfig?,
        private val accountProvider: () -> String?
    ) : CookieJar {
        private val lock = Any()
        private var cookies: List<Cookie> = emptyList()

        fun load() {
            val server = serverProvider() ?: synchronized(lock) { cookies = emptyList(); return }
            val raw = sessions.cookies(server.id, accountProvider())
            val url = (server.apiUrl.trimEnd('/') + "/").toHttpUrlOrNull()
            synchronized(lock) {
                cookies = if (raw.isNullOrBlank() || url == null) {
                    emptyList()
                } else {
                    val headers = okhttp3.Headers.Builder().apply {
                        raw.lines().filter { it.isNotBlank() }.forEach { line -> add("Set-Cookie", line) }
                    }.build()
                    runCatching { Cookie.parseAll(url, headers) }.getOrDefault(emptyList())
                }
            }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val server = serverProvider() ?: return
            synchronized(lock) {
                val merged = (this.cookies.filter { old ->
                    cookies.none { it.name == old.name }
                } + cookies).filter { it.expiresAt > System.currentTimeMillis() }
                this.cookies = merged
                sessions.saveCookies(server.id, merged.joinToString("\n") { it.toString() }, accountProvider())
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
            cookies.filter { it.matches(url) }
        }
    }
}

/** #73: тело запроса с отчётом о прогрессе загрузки в UI (файл уже в памяти). */
private class ProgressRequestBody(
    private val bytes: ByteArray,
    private val mediaType: okhttp3.MediaType?,
    private val onProgress: (written: Long, total: Long) -> Unit
) : okhttp3.RequestBody() {
    override fun contentType() = mediaType
    override fun contentLength() = bytes.size.toLong()
    override fun writeTo(sink: okio.BufferedSink) {
        val total = bytes.size.toLong()
        var offset = 0
        val chunk = 16 * 1024
        while (offset < bytes.size) {
            val len = minOf(chunk, bytes.size - offset)
            sink.write(bytes, offset, len)
            offset += len
            onProgress(offset.toLong(), total)
        }
    }
}

/** Путь запроса истории (#424: `topicId` — лента темы). */
internal fun historyPath(chatId: String, before: String?, after: String?, type: String?, limit: Int, topicId: String?): String =
    buildString {
        append("/api/chats/$chatId/messages?limit=$limit")
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        if (before != null) append("&before=${enc(before)}")
        if (after != null) append("&after=${enc(after)}")
        if (!type.isNullOrBlank()) append("&type=$type")
        if (!topicId.isNullOrBlank()) append("&topicId=${enc(topicId)}")
    }
