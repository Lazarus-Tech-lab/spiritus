package ru.spiritus.android.ui


import ru.spiritus.android.data.SseClient
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.core.AccountConfig
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.service.SseDaemonService

/** Как часто клиент на переднем плане продлевает presence (TTL на сервере ~150 с, #93). */
private const val PRESENCE_PING_MS = 60_000L
private const val IN_APP_SSE_GRACE_MS = 30_000L

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val container = (app as SpiritusApp).container
    val api get() = container.api
    val settings get() = container.settings
    val sessions get() = container.sessions
    /** #492: аккаунты на устройстве; активный — один. */
    val accounts get() = container.accounts
    /** #31: слой Repository — cache-first чтение и очередь исходящих. */
    val repo get() = container.repo

    val servers: StateFlow<List<ServerConfig>> =
        settings.servers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** #492: все аккаунты устройства. */
    val accountsList: StateFlow<List<AccountConfig>> =
        accounts.accounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** #492: id активного аккаунта (`serverId:userId`). */
    private val _activeAccountId = MutableStateFlow<String?>(null)
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    /** #492: идёт «добавить аккаунт» (форма входа поверх основной фазы). */
    private val _addAccountMode = MutableStateFlow(false)
    val addAccountMode: StateFlow<Boolean> = _addAccountMode.asStateFlow()
    /** #492: счётчик переключений аккаунта — главный экран пересоздаётся с данными нового аккаунта. */
    private val _switchEpoch = MutableStateFlow(0)
    val switchEpoch: StateFlow<Int> = _switchEpoch.asStateFlow()
    val currentServer = MutableStateFlow<ServerConfig?>(null)
    val themePalette: StateFlow<String> =
        settings.themePalette.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeIds.DYNAMIC)
    val themeMode: StateFlow<ThemeMode> =
        settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val nightSchedule: StateFlow<Pair<Int, Int>> =
        settings.nightSchedule.stateIn(viewModelScope, SharingStarted.Eagerly, ThemePrefs.DEFAULT_NIGHT_FROM to ThemePrefs.DEFAULT_NIGHT_TO)
    val language: StateFlow<String> =
        settings.language.stateIn(viewModelScope, SharingStarted.Eagerly, "system")
    val onboardingDone: StateFlow<Boolean> =
        settings.onboardingDone.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val daemonEnabled: StateFlow<Boolean> =
        settings.daemonEnabled.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val textScale: StateFlow<Float> =
        settings.textScale.stateIn(viewModelScope, SharingStarted.Eagerly, 1.0f)
    val recordMode: StateFlow<String> =
        settings.recordMode.stateIn(viewModelScope, SharingStarted.Eagerly, "voice")

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _selfUser = MutableStateFlow<UserResponse?>(null)
    val selfUser: StateFlow<UserResponse?> = _selfUser.asStateFlow()

    private val _loggedIn = MutableStateFlow(false)
    val isLoggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    val deviceName: String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter { !it.isNullOrBlank() }.joinToString(" ").ifBlank { "Android device" }

    /**
     * #13: стикерпаки/стикеры изменились (редактор, удаление) — экраны списка и пака
     * перезапрашивают данные, а не ждут возврата по ключу из LaunchedEffect.
     */
    private val _stickerPacksChanged = MutableStateFlow(0)
    val stickerPacksChanged: StateFlow<Int> = _stickerPacksChanged.asStateFlow()

    fun notifyStickerPacksChanged() {
        StickerEmojiIndex.invalidate()
        _stickerPacksChanged.value += 1
    }

    // #536: всё состояние, которого касаются корутины из `init`, объявлять ДО `init`.
    // viewModelScope — Main.immediate: корутина идёт синхронно до первой приостановки, и при
    // прогретом DataStore `loadCachedBackgrounds()` доходил до `_backgrounds`, ещё не
    // проинициализированного (поле стояло ниже) → NPE в конструкторе ViewModel сразу после старта.
    // А инициализатор `var` ниже `init` ещё и затирал бы значение, выставленное в `init`.

    /** #93: экран на переднем плане; пинг presence. */
    private var appInForeground = false
    private var presenceJob: Job? = null

    /** #371: сервер умеет расшифровывать голосовые (TRANSCRIBE_API_URL). */
    private val _transcription = MutableStateFlow(false)
    val transcriptionEnabled: StateFlow<Boolean> = _transcription.asStateFlow()
    /** #692: `features.bots` — всё, что про ботов, работает только при true. */
    private val _bots = MutableStateFlow(false)
    val botsEnabled: StateFlow<Boolean> = _bots.asStateFlow()
    private val _featuresLoaded = MutableStateFlow(false)
    val featuresLoaded: StateFlow<Boolean> = _featuresLoaded.asStateFlow()

    /** #318: фоны пользователя: ключ — chatId, null — общий. Кэш в настройках — фон виден сразу, без сети. */
    private val _backgrounds = MutableStateFlow<Map<String?, ru.spiritus.android.core.ChatBackgroundSpec>>(emptyMap())
    val backgrounds: StateFlow<Map<String?, ru.spiritus.android.core.ChatBackgroundSpec>> = _backgrounds.asStateFlow()

    init {
        api.onAuthExpired = {
            viewModelScope.launch {
                _selfUser.value = null
                _loggedIn.value = false
            }
        }
        // #93: presence держим, только пока экран на переднем плане и есть сессия.
        viewModelScope.launch { _loggedIn.collect { syncPresence() } }
        // #318: фоны — сначала из кэша (виден сразу), затем с сервера после входа.
        viewModelScope.launch {
            loadCachedBackgrounds()
            _loggedIn.collect { if (it) { refreshBackgrounds(); refreshFeatures() } }
        }
        viewModelScope.launch {
            val server = settings.currentServerOnce()
            if (server != null) migrateLegacySession(server) // #492: старая сессия → аккаунт
            val account = resolveAccount(server)
            api.switchServer(server, account?.id)
            _activeAccountId.value = account?.id
            currentServer.value = server
            if (server != null) {
                restoreSession(server, account?.id, fetchProfile = true)
            }
            _ready.value = true
            maybeStartDaemon()
        }
        // #48: свой профиль изменился с другого устройства — перечитать /users/me.
        // Чужие profile-события здесь не обрабатываем: они живут внутри ChatResponse участников
        // (список чатов и лента перечитывают их сами по тому же событию).
        viewModelScope.launch {
            SseHub.events.collect { event ->
                if (event is SseHub.SseEvent.Chat &&
                    event.payload.type == ru.spiritus.android.data.ChatEventPayload.USER_UPDATED &&
                    event.payload.actorId == _selfUser.value?.id
                ) {
                    refreshProfile()
                    refreshBackgrounds() // #318: фоны синхронизируются тем же событием
                }
            }
        }
        // #48 (страховка): возврат на передний план — пропущенные SSE-события не дошли, перечитываем профиль.
        viewModelScope.launch {
            var seen = 0L
            SseHub.foregroundTick.collect { tick ->
                if (tick > seen) {
                    val first = seen == 0L
                    seen = tick
                    if (!first && _loggedIn.value) refreshProfile()
                }
            }
        }
    }

    // ---------------- #492: аккаунты ----------------

    /**
     * Миграция сессии до #492: если на сервере нет аккаунтов, но есть старая сессия
     * `s_<serverId>_*` — создаём аккаунт по userId из cachedUser; без профиля сбрасываем
     * (ключи и так удалит SessionStore при первом обращении с accountId).
     */
    private suspend fun migrateLegacySession(server: ServerConfig) {
        if (accounts.forServer(server.id).isNotEmpty()) return
        if (!sessions.hasSession(server.id)) return
        val raw = sessions.cachedUser(server.id)
        val user = raw?.let { runCatching { api.json.decodeFromString<UserResponse>(it) }.getOrNull() }
        if (user != null) {
            val acc = accounts.upsertBy(server.id, user.id, user.displayName, user.username, user.avatarUrl)
            accounts.setActive(acc.id)
        } else {
            sessions.clear(server.id) // без профиля старую сессию не атрибутируем — сброс
        }
    }

    /** #492: активный аккаунт сервера (или первый из добавленных на нём). */
    private suspend fun resolveAccount(server: ServerConfig?): AccountConfig? {
        if (server == null) return null
        return accounts.activeOnce()?.takeIf { it.serverId == server.id }
            ?: accounts.forServer(server.id).firstOrNull()
    }

    /** #492: E2EE-сессия активного аккаунта (ключи — по паре сервер+аккаунт). */
    fun secretSession(): SecretSession? =
        currentServer.value?.let { SecretSession(sessions, it.id, api.accountId) }

    fun beginAddAccount() {
        _addAccountMode.value = true
    }

    fun finishAddAccount() {
        _addAccountMode.value = false
    }

    /** #492: переключиться на другой аккаунт (тот же или другой сервер). */
    suspend fun switchAccount(account: AccountConfig) {
        val server = servers.value.firstOrNull { it.id == account.serverId } ?: return
        // Потоки OkHttp читают server/accountId — переключаем при остановленных SSE/демоне.
        stopDaemon()
        settings.setCurrentServer(server.id)
        currentServer.value = server
        api.switchServer(server, account.id)
        runCatching { accounts.setActive(account.id) }
        runCatching { accounts.upsertBy(account.serverId, account.userId, account.displayName, account.username, account.avatarUrl) }
        _activeAccountId.value = account.id
        _selfUser.value = null
        _loggedIn.value = sessions.hasSession(server.id, account.id)
        _selfUser.value = api.cachedUser()
        if (_loggedIn.value) {
            runCatching { api.me() }.onSuccess {
                _selfUser.value = it
                runCatching { repo.saveSelfUser(it) } // #31
                runCatching { accounts.updateProfile(account.id, it.displayName, it.username, it.avatarUrl) }
            }
            syncPush()
        }
        _switchEpoch.value += 1 // #492: главный экран пересоздать с данными нового аккаунта (ревью)
        restartDaemonForCurrentServer()
    }

    private suspend fun restoreSession(server: ServerConfig, accountId: String?, fetchProfile: Boolean) {
        val hasToken = sessions.hasSession(server.id, accountId)
        _loggedIn.value = hasToken
        _selfUser.value = api.cachedUser()
        if (hasToken && fetchProfile) {
            runCatching { api.me() }.onSuccess {
                _selfUser.value = it
                runCatching { repo.saveSelfUser(it) } // #31: профиль в кэш пользователей
                if (accountId != null) {
                    runCatching { accounts.updateProfile(accountId, it.displayName, it.username, it.avatarUrl) }
                }
            }
                .onFailure { if (it is ApiException && it.isUnauthorized) _loggedIn.value = false }
        }
        if (hasToken) syncPush()
    }

    /** #697: версия клиента — серверу, только при изменении; ошибки не мешают старту. */
    private suspend fun reportAppVersion() {
        runCatching {
            if (!_loggedIn.value) return
            val userId = _selfUser.value?.id
            val version = ru.spiritus.android.BuildConfig.VERSION_NAME
            val last = settings.lastReportedVersion()
            if (!ru.spiritus.android.core.AppVersionReport.shouldReport(userId, version, last)) return
            api.reportAppVersion(version)
            settings.setLastReportedVersion(ru.spiritus.android.core.AppVersionReport.marker(userId!!, version))
        }
    }

    /** #11 (UnifiedPush): перевешиваем известный endpoint на сервере (после переустановки/смены токена). */
    suspend fun syncPush() {
        reportAppVersion()
        runCatching {
            if (!_loggedIn.value) return
            if (!settings.pushEnabled.first()) return
            val endpoint = settings.pushEndpointUrl.first() ?: return
            val distributor = settings.pushDistributor.first()
            val reg = api.registerPushEndpoint(endpoint, distributor)
            settings.setPushRegistrationId(reg.id)
        }
    }

    /** #11: гасим регистрацию пуша на сервере при logout (best-effort; endpoint пере-регистрируется при входе). */
    private suspend fun deletePushRegistrationQuietly() {
        runCatching {
            settings.pushRegistrationId.first()?.let { api.deletePushRegistration(it) }
        }
    }

    fun maybeStartDaemon() {
        val context = getApplication<Application>().applicationContext
        viewModelScope.launch {
            val server = currentServer.value ?: return@launch
            val shouldRun = _loggedIn.value &&
                settings.daemonEnabled.first() &&
                settings.onboardingDone.first()
            if (shouldRun && api.server?.id == server.id) {
                SseDaemonService.start(context)
            }
            syncInAppSse()
        }
    }

    fun stopDaemon() {
        SseDaemonService.stop(getApplication<Application>().applicationContext)
        stopInAppSse()
    }

    // ---- #178: SSE без демона — пока приложение на экране ----
    // Фоновое соединение выключено: поток событий (новые сообщения, «печатает…», прочтения,
    // синхронизация между устройствами) держим в процессе, пока экран впереди, и гасим через
    // 30 с после ухода в фон. В фоне уведомления — через UnifiedPush (если есть дистрибьютор).
    // #533: сам поток — в `AppContainer.inAppSse` (процесс-скоуп); здесь только держатель UI с грейсом.
    private val inAppSse get() = (getApplication<Application>() as ru.spiritus.android.SpiritusApp).container.inAppSse

    private fun syncInAppSse() {
        if (appInForeground && _loggedIn.value) inAppSse.acquire(ru.spiritus.android.data.InAppSse.Holder.UI)
        else if (!appInForeground) inAppSse.releaseAfter(ru.spiritus.android.data.InAppSse.Holder.UI, IN_APP_SSE_GRACE_MS)
        else inAppSse.release(ru.spiritus.android.data.InAppSse.Holder.UI)
    }

    private fun stopInAppSse() = inAppSse.stopAll()

    // ---- presence (#93): online держим, только пока экран на переднем плане ----
    // `appInForeground`/`presenceJob` объявлены выше `init` (#536).

    fun onAppForeground() {
        appInForeground = true
        dismissOpenChatNotifications()
        syncPresence()
        syncInAppSse()
    }

    fun onAppBackground() {
        appInForeground = false
        syncPresence()
        syncInAppSse()
    }

    /** Продлеваем online раз в минуту (TTL на сервере ~150 с), пока впереди экран и есть сессия. */
    private fun syncPresence() {
        val shouldRun = appInForeground && _loggedIn.value
        if (shouldRun && presenceJob == null) {
            presenceJob = viewModelScope.launch {
                while (isActive) {
                    api.touchPresence()
                    delay(PRESENCE_PING_MS)
                }
            }
        } else if (!shouldRun && presenceJob != null) {
            // Ушли в фон: снимаем online (сервер запишет lastSeenAt); демон SSE продолжает слушать.
            presenceJob?.cancel()
            presenceJob = null
            viewModelScope.launch { api.clearPresence() }
        }
    }

    private fun restartDaemonForCurrentServer() {
        stopDaemon()
        if (_loggedIn.value) maybeStartDaemon()
    }

    suspend fun selectServer(server: ServerConfig) {
        val previousId = currentServer.value?.id
        settings.setCurrentServer(server.id)
        if (previousId != server.id) {
            // #492: контекст (сервер+аккаунт) меняем только с остановленными SSE/демоном.
            stopDaemon()
            val account = resolveAccount(server)
            _activeAccountId.value = account?.id
            api.switchServer(server, account?.id)
            currentServer.value = server
            _selfUser.value = null
            _loggedIn.value = sessions.hasSession(server.id, account?.id)
            _selfUser.value = api.cachedUser()
            if (_loggedIn.value) {
                runCatching { api.me() }.onSuccess {
                    _selfUser.value = it
                    runCatching { repo.saveSelfUser(it) } // #31
                }
            }
            restartDaemonForCurrentServer()
        } else {
            currentServer.value = server
        }
    }

    suspend fun upsertServer(server: ServerConfig) {
        settings.upsertServer(server)
    }

    suspend fun deleteServer(server: ServerConfig) {
        sessions.clear(server.id) // #492: ключи всех аккаунтов этого сервера
        runCatching {
            accounts.forServer(server.id).forEach { accounts.remove(it.id) }
        }
        settings.deleteServer(server.id)
        if (currentServer.value?.id == server.id) {
            val next = settings.currentServerOnce()
            // #492: активный аккаунт следующего сервера — из AccountStore, состояние VM синхронно с DataStore.
            val nextAccount = next?.let { srv -> accounts.forServer(srv.id).firstOrNull() }
            currentServer.value = next
            api.switchServer(next, nextAccount?.id)
            runCatching { if (nextAccount != null) accounts.setActive(nextAccount.id) else accounts.clearActive() }
            _activeAccountId.value = nextAccount?.id
            stopDaemon()
            if (next != null && nextAccount != null) restoreSession(next, nextAccount.id, fetchProfile = true)
            else {
                _selfUser.value = null
                _loggedIn.value = false
            }
            if (_loggedIn.value) restartDaemonForCurrentServer()
        }
    }

    suspend fun login(username: String, password: String, deviceName: String = this.deviceName): Result<UserResponse> {
        return try {
            val auth = api.login(username, password, deviceName.ifBlank { this.deviceName })
            // #492: аккаунт создан/обновлён в saveAuth и стал активным.
            _activeAccountId.value = api.accountId
            _loggedIn.value = true
            val me = runCatching { api.me() }.getOrElse {
                UserResponse(auth.id, auth.username, auth.displayName, null, null, false, null, null)
            }
            _selfUser.value = me
            runCatching {
                api.accountId?.let { accounts.updateProfile(it, me.displayName, me.username, me.avatarUrl) }
            }
            _addAccountMode.value = false // #492: вход в режиме «добавить аккаунт» завершён
            restartDaemonForCurrentServer()
            syncPush()
            Result.success(me)
        } catch (e: ApiException) {
            Result.failure(e)
        }
    }

    suspend fun register(username: String, displayName: String, password: String, deviceName: String = this.deviceName): Result<UserResponse> {
        return try {
            val auth = api.register(username, displayName, password, deviceName.ifBlank { this.deviceName })
            _activeAccountId.value = api.accountId
            _loggedIn.value = true
            val me = runCatching { api.me() }.getOrElse {
                UserResponse(auth.id, auth.username, auth.displayName, null, null, false, null, null)
            }
            _selfUser.value = me
            _addAccountMode.value = false // #492
            restartDaemonForCurrentServer()
            syncPush() // #697: версия приложения уходит сразу после регистрации
            Result.success(me)
        } catch (e: ApiException) {
            Result.failure(e)
        }
    }

    suspend fun logout() {
        // #11: сначала гасим пуш-регистрацию (после logout токен уже невалиден).
        deletePushRegistrationQuietly()
        runCatching { api.logout() }
        removeActiveAccount()
        _selfUser.value = null
        _loggedIn.value = false
        stopDaemon()
        resumeNextAccount()
    }

    suspend fun logoutAll() {
        // #11: logoutAll гасит сессию везде — регистрацию пуша тоже.
        deletePushRegistrationQuietly()
        runCatching { api.logoutAll() }
        // #492: сессия отозвана везде — удаляем все аккаунты устройства и их ключи
        // (по серверу КАЖДОГО аккаунта, а не только текущего).
        accounts.accountsOnce().forEach { a ->
            sessions.clear(a.serverId, a.id)
            runCatching { accounts.remove(a.id) }
        }
        _selfUser.value = null
        _loggedIn.value = false
        stopDaemon()
    }

    /** #492: «выйти» = удалить запись активного аккаунта и его ключи. */
    private suspend fun removeActiveAccount() {
        val accId = api.accountId
        val serverId = api.server?.id
        if (accId != null && serverId != null) sessions.clear(serverId, accId)
        if (accId != null) runCatching { accounts.remove(accId) }
    }

    /** #492: если после выхода остались другие аккаунты — переключаемся на первый (тот же сервер). */
    private suspend fun resumeNextAccount() {
        val serverId = api.server?.id
        val remaining = accounts.accountsOnce()
        val next = remaining.firstOrNull { it.serverId == serverId } ?: remaining.firstOrNull()
        if (next != null) switchAccount(next)
    }

    fun onProfileUpdated(user: UserResponse) {
        _selfUser.value = user
    }

    // ---------------- #371: возможности сервера ----------------
    // `_transcription` объявлено выше `init` (#536).

    fun refreshFeatures() {
        viewModelScope.launch {
            runCatching { api.features() }.onSuccess {
                _transcription.value = it.transcription
                _bots.value = botsFeatureOn(it)
                _featuresLoaded.value = true
            }
        }
    }

    // ---------------- #318: фоны чатов ----------------
    // Состояние фонов (`_backgrounds`) объявлено выше `init` (#536).

    /**
     * Фон чата: свой для чата → (#405) фон чата от администратора, если я его не отключил → свой общий
     * (null — фон темы).
     */
    fun backgroundFor(chatId: String?, chat: ru.spiritus.android.data.ChatResponse? = null): ru.spiritus.android.core.ChatBackgroundSpec? =
        resolveBackground(_backgrounds.value, chatId, chat)

    private fun publishBackgrounds(list: List<ru.spiritus.android.data.ChatBackgroundResponse>) {
        _backgrounds.value = list.mapNotNull { r -> ru.spiritus.android.core.ChatBackgroundSpec.fromJson(r.spec)?.let { r.chatId to it } }.toMap()
    }

    fun refreshBackgrounds() {
        viewModelScope.launch {
            runCatching { api.backgrounds() }.onSuccess { list ->
                publishBackgrounds(list)
                settings.setBackgroundsCache(api.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ru.spiritus.android.data.ChatBackgroundResponse.serializer()), list))
            }
        }
    }

    private suspend fun loadCachedBackgrounds() {
        val raw = settings.backgroundsCacheOnce() ?: return
        runCatching { api.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ru.spiritus.android.data.ChatBackgroundResponse.serializer()), raw) }
            .onSuccess { publishBackgrounds(it) }
    }

    /** Задать фон ([chatId] null — общий); локально сразу, на сервер — следом. */
    suspend fun setBackground(chatId: String?, spec: ru.spiritus.android.core.ChatBackgroundSpec): Result<Unit> {
        _backgrounds.value = _backgrounds.value + (chatId to spec)
        return runCatching { api.setBackground(chatId, spec.toJson()); Unit }.also { refreshBackgrounds() }
    }

    suspend fun resetBackground(chatId: String?): Result<Unit> {
        _backgrounds.value = _backgrounds.value - chatId
        return runCatching { api.resetBackground(chatId) }.also { refreshBackgrounds() }
    }

    suspend fun refreshProfile() {
        runCatching { api.me() }.onSuccess {
            _selfUser.value = it
            runCatching { repo.saveSelfUser(it) } // #31: профиль в кэш пользователей
        }
    }

    fun setTextScale(scale: Float) {
        viewModelScope.launch { settings.setTextScale(scale) }
    }

    fun setRecordMode(mode: String) {
        viewModelScope.launch { settings.setRecordMode(mode) }
    }

    fun setThemePalette(palette: String) {
        viewModelScope.launch { settings.setThemePalette(palette) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setNightSchedule(from: Int, to: Int) {
        viewModelScope.launch { settings.setNightSchedule(from, to) }
    }

    fun setLanguage(lang: String) {
        val context = getApplication<Application>().applicationContext
        context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
            .edit().putString("language", lang).apply()
        viewModelScope.launch { settings.setLanguage(lang) }
    }

    fun setDaemonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDaemonEnabled(enabled)
            // #533: выключили фон — гасим только демон; держателей (UI, CALL идущего звонка) не снимаем,
            // in-app поток поднимается сразу. stopAll — только для выхода/смены сервера/аккаунта.
            if (enabled) maybeStartDaemon() else {
                SseDaemonService.stop(getApplication<Application>().applicationContext)
                syncInAppSse()
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settings.setOnboardingDone(true)
            maybeStartDaemon()
        }
    }

    /** Probe a candidate API URL (also records certificate state). */
    suspend fun probeServer(apiUrl: String): Boolean = api.probe(apiUrl)

    fun certInfoFor(url: String) = api.certMonitor.infoForUrl(url)

    fun setOpenChat(chatId: String?) {
        SseHub.openChatId = chatId
        dismissOpenChatNotifications()
    }

    /**
     * Открыли чат (или вернулись в приложение с открытым чатом) — убираем его системные
     * уведомления (tag = chatId, см. SseDaemonService). #428.
     */
    fun dismissOpenChatNotifications() {
        val chatId = SseHub.openChatId ?: return
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(getApplication<Application>())
                .cancel(chatId, chatId.hashCode())
            // #49: если это было последнее уведомление чатов — снять сводное.
            ru.spiritus.android.service.MessageNotificationGroup.refreshSummary(getApplication())
        }
    }
}

/** #405: выбор фона чата — свой для чата → фон от администратора (если не отключён) → свой общий. */
fun resolveBackground(mine: Map<String?, ru.spiritus.android.core.ChatBackgroundSpec>, chatId: String?, chat: ru.spiritus.android.data.ChatResponse?): ru.spiritus.android.core.ChatBackgroundSpec? {
    chatId?.let { mine[it] }?.let { return it }
    if (chat != null && !chat.wallpaperHidden) ru.spiritus.android.core.ChatBackgroundSpec.fromJson(chat.wallpaper)?.let { return it }
    return mine[null]
}
