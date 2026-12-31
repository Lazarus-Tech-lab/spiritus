package ru.spiritus.android.call

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.webrtc.EglBase
import org.webrtc.VideoTrack
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.SessionStore
import ru.spiritus.android.core.call.AudioRoute
import ru.spiritus.android.core.call.AudioRouteLogic
import ru.spiritus.android.core.call.AudioRouteState
import ru.spiritus.android.core.call.ActiveCallInfo
import ru.spiritus.android.core.call.CallReconcile
import ru.spiritus.android.core.call.ReconcileAction
import ru.spiritus.android.core.call.CallEffect
import ru.spiritus.android.core.call.CallEndReason
import ru.spiritus.android.core.call.CallInput
import ru.spiritus.android.core.call.CallNotifyLogic
import ru.spiritus.android.core.call.CallPhase
import ru.spiritus.android.core.call.CallState
import ru.spiritus.android.core.call.CallStateMachine
import ru.spiritus.android.core.call.PeerCam
import ru.spiritus.android.core.call.mapIceServers
import ru.spiritus.android.data.ApiClient
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.data.CallEvent
import ru.spiritus.android.service.CallForegroundService

/** Что показывает UI звонка (экран, полоска, уведомление). */
data class CallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val chatId: String? = null,
    val peerUserId: String? = null,
    val peerName: String = "",
    val peerPhoto: String? = null,
    val isCaller: Boolean = false,
    val endReason: CallEndReason? = null,
    /** Код ошибки сервера при старте (`err_call_privacy`…); null — нет. */
    val errorCode: String? = null,
    /** [SystemClock.elapsedRealtime] момента, когда пошёл разговор; null — ещё не ACTIVE. */
    val activeSinceMs: Long? = null,
    val muted: Boolean = false,
    /** #584: звук собеседника выключен. */
    val peerMuted: Boolean = false,
    val route: AudioRoute = AudioRoute.SPEAKER,
    val availableRoutes: Set<AudioRoute> = setOf(AudioRoute.SPEAKER),
    /** #469: своя камера включена (при [camPaused] захват остановлен на время сворачивания). */
    val camOn: Boolean = false,
    val camPaused: Boolean = false,
    val frontCam: Boolean = true,
    val peerCam: PeerCam = PeerCam.UNKNOWN,
    /** #469: своё видео — на весь экран, собеседник — в миниатюре. */
    val localBig: Boolean = false,
    /** #469: DataChannel `ctl` открыт — собеседник умеет видео (у старого клиента его нет). */
    val peerVideoCapable: Boolean = false,
    /** #470: 4 эмодзи защиты звонка (из DTLS-отпечатков обеих сторон); пусто — ещё не известны. */
    val securityEmoji: List<String> = emptyList(),
) {
    /** Идёт видео (своё или собеседника) — экран рисует видео-слой, «Домой» уходит в PiP. */
    val hasVideo: Boolean get() = camOn || peerCam == PeerCam.ON || peerCam == PeerCam.PAUSED
    val isLive: Boolean get() = phase != CallPhase.IDLE && phase != CallPhase.ENDED
}

/** #469: треки для рендеринга; живут в [CallManager], а не в экране — переживают поворот. */
data class VideoTracks(val local: VideoTrack? = null, val remote: VideoTrack? = null)

/**
 * #467: звонок 1:1 — единственный на процесс. Склеивает чистую машину [CallStateMachine], REST-сигналинг,
 * [WebRtcSession], [CallAudio] и foreground-сервис. Всё состояние меняется на главном потоке.
 * Сигналы SSE приходят сюда напрямую из `SseDaemonService` (общий буфер `SseHub` теряет пачку ICE).
 */
class CallManager(
    context: Context,
    private val api: ApiClient,
    private val sessions: SessionStore,
    settings: ru.spiritus.android.core.SettingsStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }

    private var machine = CallState()
    private val _ui = MutableStateFlow(CallUiState())
    val ui: StateFlow<CallUiState> = _ui.asStateFlow()

    /** Нажатие на уведомление звонка: App откроет экран и сбросит флаг. */
    val openScreenRequested = MutableStateFlow(false)
    /** #468: «Ответить» из уведомления — экран звонка примет звонок (после запроса микрофона). */
    val answerRequested = MutableStateFlow(false)
    /** Экран звонка сейчас открыт (App не открывает второй). */
    val screenOpenFlow = MutableStateFlow(false)
    /** #469: экран звонка сейчас на вершине стека (не закрыт другим экраном, не в панели планшета) — только тогда PiP. */
    val screenOnTopFlow = MutableStateFlow(false)
    var screenOnTop: Boolean
        get() = screenOnTopFlow.value
        set(v) { screenOnTopFlow.value = v }
    /** #469: экран звонка на виду (телефон и планшет) — камеру можно возобновлять при возврате в приложение. */
    @Volatile var screenVisible: Boolean = false
    var screenOpen: Boolean
        get() = screenOpenFlow.value
        set(v) { screenOpenFlow.value = v }

    /** #468: callId входящих, которые этот процесс видел в фазе INCOMING (бабл такого звонка не дублируем уведомлением). */
    private val seenIncoming = LinkedHashSet<String>()
    fun sawIncoming(callId: String?): Boolean = callId != null && callId in seenIncoming

    private var starting = false
    private var cancelStarting = false
    private var peerName = ""
    private var peerPhoto: String? = null
    /** #470: эмодзи защиты звонка (DTLS-отпечатки); пусто до обмена SDP. */
    private var securityEmoji: List<String> = emptyList()
    private var peerUserId: String? = null
    private var chatId: String? = null
    private var errorCode: String? = null
    private var muted = false
    /** #584: звук собеседника выключен (входящие audio-треки disabled). */
    private var peerMuted = false
    /** Глушение от потери аудиофокуса и от системного hold (#473) — раздельно, чтобы одно не снимало другое. */
    private var focusLost = false
    private var heldBySystem = false
    private val interrupted: Boolean get() = focusLost || heldBySystem
    /** #473: звонок завершён нами (hangup/decline); нужен Telecom для LOCAL/REMOTE. */
    @Volatile var endedLocally = false
        private set
    private var camOn = false
    private var camPaused = false
    private var frontCam = true
    private var peerCam = PeerCam.UNKNOWN
    private var localBig = false
    private var ctlOpen = false
    /** #598: исходящий видео-звонок — включить камеру, как только откроется канал `ctl` (разрешение CAMERA уже выдано). */
    private val pendingVideo = ru.spiritus.android.core.call.PendingVideoCall()
    private var camTimeout: Job? = null
    private var videoMarkedFor: String? = null
    private var routeState: AudioRouteState = AudioRouteLogic.initial(setOf(AudioRoute.SPEAKER))

    /** #469: общий EGL для кодеков и рендереров (живёт весь процесс, дёшево). */
    val egl: EglBase by lazy { EglBase.create() }
    private val _videoTracks = MutableStateFlow(VideoTracks())
    val videoTracks: StateFlow<VideoTracks> = _videoTracks.asStateFlow()

    private var session: CompletableDeferred<WebRtcSession?>? = null
    private var webrtc: WebRtcSession? = null
    private var audio: CallAudio? = null
    private var signals: Channel<CallEvent>? = null
    private var ticker: Job? = null
    private var resetJob: Job? = null

    /** #522: когда машина получила текущий звонок (для отсечения устаревших ответов `/active`). */
    private var callCreatedMs: Long? = null
    /** #522: «Ответить» из уведомления до получения звонка — применить, пока не истекло. */
    private var pendingAnswer: ru.spiritus.android.core.call.PendingAnswer? = null

    /** «Ответить» из уведомления: сразу, если звонок уже входящий, иначе запомнить на [PENDING_ANSWER_MS]. */
    fun requestAnswer(callId: String?) {
        if (callId == null) return // #533: без id не запоминаем — можно принять чужой звонок
        if (machine.phase == CallPhase.INCOMING) {
            if (machine.callId == callId) { openScreenRequested.value = true; answerRequested.value = true }
        } else pendingAnswer = ru.spiritus.android.core.call.PendingAnswer(callId, SystemClock.elapsedRealtime() + PENDING_ANSWER_MS)
    }

    fun isBusy(): Boolean = starting || machine.isLive

    // ---------- команды UI ----------

    fun startOutgoing(chatId: String, peerUserId: String, name: String, photo: String?, video: Boolean = false) {
        if (isBusy()) return
        resetJob?.cancel()
        machine = CallState()
        endedLocally = false
        this.chatId = chatId; this.peerUserId = peerUserId; peerName = name; peerPhoto = photo
        errorCode = null; muted = false; peerMuted = false; focusLost = false; heldBySystem = false
        starting = true; cancelStarting = false
        pendingVideo.clear(); camTimeout?.cancel()
        if (video) pendingVideo.arm()
        publish()
        scope.launch {
            // Видео-флаг на сервер уйдёт из markVideoOnce, когда камера реально включится.
            val resp = runCatching { api.startCall(chatId, false) }
            starting = false
            resp.onFailure {
                AppLog.i("call", "start: ${it.message}")
                errorCode = (it as? ApiException)?.code ?: "err_generic"
                dispatch(CallInput.StartOutgoing("", "ENDED", "FAILED"))
                scheduleReset(3_000)
            }.onSuccess { r ->
                pendingVideo.bind(r.id)
                dispatch(CallInput.StartOutgoing(r.id, r.state, r.reason, SystemClock.elapsedRealtime()))
                if (r.state.equals("ENDED", true)) scheduleReset(3_000)
                else if (cancelStarting) dispatch(CallInput.LocalHangup)
                else startService()
            }
        }
    }

    fun accept() {
        if (machine.phase != CallPhase.INCOMING) return
        startService()
        dispatch(CallInput.LocalAccept(SystemClock.elapsedRealtime()))
    }

    /** «Сбросить»: отклонить входящий, отменить исходящий или завершить разговор. */
    fun hangup() {
        if (starting) { cancelStarting = true; return }
        dispatch(CallInput.LocalHangup)
    }

    /** #468: «Сбросить» из уведомления — только входящий. */
    fun decline() {
        if (machine.phase == CallPhase.INCOMING) dispatch(CallInput.LocalHangup)
    }

    /** #584: «Выключить звук собеседника». */
    fun togglePeerMute() {
        peerMuted = !peerMuted
        applyMute()
        publish()
    }

    fun toggleMute() {
        muted = !muted
        applyMute()
        publish()
    }

    /** #469: камера вкл/выкл без ренеготиации (разрешение CAMERA проверяет экран). */
    fun toggleCamera() {
        val w = webrtc ?: return
        if (!machine.isLive) return
        if (!camOn && !ctlOpen) return // у собеседника нет канала `ctl` (старый клиент) — видео не включаем
        if (camOn) {
            w.stopCamera()
            camOn = false; camPaused = false
            w.setCamState(PeerCam.OFF)
        } else {
            if (!w.startCamera(frontCam)) return
            frontCam = w.frontCamera
            camOn = true; camPaused = false
            w.setCamState(PeerCam.ON)
            markVideoOnce()
        }
        publish()
    }

    fun switchCamera() {
        val w = webrtc ?: return
        if (!camOn || camPaused) return
        w.switchCamera { front -> scope.launch { frontCam = front; publish() } }
    }

    /** Сворачивание/PiP: камера освобождается, собеседник видит «Камера на паузе». */
    fun pauseCamera() {
        val w = webrtc ?: return
        if (!camOn || camPaused) return
        w.stopCamera()
        camPaused = true
        w.setCamState(PeerCam.PAUSED)
        publish()
    }

    fun resumeCamera() {
        val w = webrtc ?: return
        if (!camOn || !camPaused) return
        camPaused = false
        if (w.startCamera(frontCam)) w.setCamState(PeerCam.ON)
        else { camOn = false; w.setCamState(PeerCam.OFF) }
        publish()
    }

    /** Поменять местами своё видео и собеседника. */
    fun swapVideo() {
        localBig = !localBig
        publish()
    }

    private val videoDetachHooks = LinkedHashSet<() -> Unit>()

    /** Рендереры регистрируют отписку от треков: она вызывается синхронно до освобождения сессии. */
    fun registerVideoDetach(hook: () -> Unit): () -> Unit {
        videoDetachHooks += hook
        return { videoDetachHooks -= hook }
    }

    private fun publishTracks(w: WebRtcSession) {
        if (webrtc === w) _videoTracks.value = VideoTracks(w.localVideo, w.remoteVideo)
    }

    private fun markVideoOnce() {
        val id = machine.callId ?: return
        if (videoMarkedFor == id) return
        videoMarkedFor = id
        scope.launch { runCatching { api.markCallVideo(id) }.onFailure { AppLog.i("call", "video: ${it.message}") } }
    }

    fun selectRoute(route: AudioRoute) {
        audio?.select(route)
    }

    /** Экран закрыт после завершения. */
    fun dismiss() {
        resetJob?.cancel()
        dispatch(CallInput.Reset)
    }

    // ---------- SSE ----------

    fun onSseCall(ev: CallEvent) {
        scope.launch { handleSse(ev) }
    }

    private fun handleSse(ev: CallEvent) {
        when (ev.type) {
            "call.incoming" -> {
                if (isBusy() || machine.phase != CallPhase.IDLE && machine.phase != CallPhase.ENDED) return
                resetJob?.cancel()
                machine = CallState()
                chatId = ev.chatId; peerUserId = ev.fromUserId
                peerName = ""; peerPhoto = null; errorCode = null; muted = false; peerMuted = false; focusLost = false; heldBySystem = false
                answerRequested.value = false
                dispatch(CallInput.Incoming(ev.callId, SystemClock.elapsedRealtime()))
                loadPeer(ev.callId)
            }
            "call.accepted" -> {
                if (ev.callId != machine.callId) return
                if (CallReconcile.ignoreAccepted(machine, ev.acceptedSessionId, mySessionId())) return
                dispatch(CallInput.Accepted(SystemClock.elapsedRealtime()))
                if (machine.phase == CallPhase.ENDED) scheduleReset(2_500)
            }
            "call.ended" -> {
                if (ev.callId != machine.callId) return
                dispatch(CallInput.RemoteEnded(ev.reason))
            }
            "call.signal" -> {
                if (ev.callId != machine.callId) return
                signals?.trySend(ev)
            }
        }
    }

    /** SSE (пере)подключился: события могли потеряться — сверяемся с сервером. */
    fun onSseConnected() {
        scope.launch {
            if (starting) return@launch
            val requestedAt = SystemClock.elapsedRealtime()
            val act = runCatching { api.activeCall() }.getOrElse { return@launch }
            if (starting) return@launch
            // #522: звонок начался после запроса — ответ устарел, локальный звонок не закрываем.
            if (CallReconcile.isStale(requestedAt, callCreatedMs)) return@launch
            // /active отдаёт звонок пользователя (может идти на другом устройстве) — чужие не трогаем.
            val info = act?.let { ActiveCallInfo(it.id, it.direction, it.state) }
            when (CallReconcile.decide(machine, info)) {
                ReconcileAction.IGNORE -> {}
                ReconcileAction.END_LOCAL -> dispatch(CallInput.Snapshot(false))
                ReconcileAction.MARK_ACCEPTED -> {
                    dispatch(CallInput.Accepted(SystemClock.elapsedRealtime()))
                    if (machine.phase == CallPhase.ENDED) scheduleReset(2_500)
                }
                ReconcileAction.SHOW_INCOMING -> if (act != null) {
                    chatId = act.chatId; peerUserId = act.peerUserId
                    peerName = act.peer?.displayName ?: ""; peerPhoto = null; errorCode = null
                    resetJob?.cancel()
                    machine = CallState()
                    answerRequested.value = false
                    dispatch(CallInput.Incoming(act.id, SystemClock.elapsedRealtime()))
                    loadPeer(act.id)
                }
            }
        }
    }

    private fun loadPeer(callId: String) {
        scope.launch {
            val c = runCatching { api.getCall(callId) }.getOrNull() ?: return@launch
            if (machine.callId != callId) return@launch
            peerName = c.peer?.displayName ?: peerName
            peerPhoto = c.peer?.avatarUrl?.let { api.absoluteUrl(it) }
            peerUserId = c.peerUserId
            chatId = c.chatId
            publish()
        }
    }

    /** `sid` из access JWT — идентификатор моей сессии (для «принято на другом устройстве»). */
    private fun mySessionId(): String? = runCatching {
        val token = sessions.accessToken(api.server?.id ?: return null) ?: return null
        val payload = String(Base64.decode(token.split('.')[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        json.parseToJsonElement(payload).jsonObject["sid"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    // ---------- машина состояний ----------

    private fun armCamTimeout() {
        camTimeout?.cancel()
        camTimeout = scope.launch {
            delay(20_000)
            if (pendingVideo.isArmed) { pendingVideo.clear(); cameraUnavailable() }
        }
    }

    private fun cameraUnavailable() {
        android.widget.Toast.makeText(appContext, ru.spiritus.android.R.string.call_camera_unavailable, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun dispatch(input: CallInput) {
        if (input is CallInput.LocalHangup) { if (machine.isLive) endedLocally = true }
        else if (input is CallInput.Incoming) endedLocally = false
        val step = CallStateMachine.reduce(machine, input)
        if (step.state.callId != machine.callId && step.state.callId != null) callCreatedMs = SystemClock.elapsedRealtime()
        machine = step.state
        when (pendingVideo.onTransition(machine.phase, machine.callId)) {
            ru.spiritus.android.core.call.PendingVideoCall.Action.START_TIMER -> armCamTimeout()
            ru.spiritus.android.core.call.PendingVideoCall.Action.CANCEL_TIMER -> camTimeout?.cancel()
            else -> {}
        }
        publish()
        for (e in step.effects) run(e)
    }

    private fun run(effect: CallEffect) {
        val id = machine.callId
        when (effect) {
            CallEffect.SendAccept -> {
                ensureSession()
                if (id != null) scope.launch {
                    runCatching { api.acceptCall(id) }.onFailure {
                        val elsewhere = (it as? ApiException)?.let { e -> e.status == 409 } ?: false
                        dispatch(CallInput.AcceptFailed(elsewhere))
                    }
                }
            }
            CallEffect.SendDecline -> if (id != null) scope.launch { runCatching { api.declineCall(id) } }
            is CallEffect.SendHangup -> if (id != null) scope.launch { runCatching { api.hangupCall(id, effect.failed) } }
            CallEffect.CreateAndSendOffer -> {
                val s = ensureSession()
                if (id != null) scope.launch { sendOffer(id, s, restart = false) }
            }
            CallEffect.IceRestart -> {
                val s = session
                if (id != null && s != null) scope.launch { sendOffer(id, s, restart = true) }
            }
            CallEffect.StartTicker -> {
                if (ticker?.isActive != true) ticker = scope.launch {
                    while (true) {
                        delay(1_000)
                        dispatch(CallInput.Tick(SystemClock.elapsedRealtime()))
                    }
                }
            }
            CallEffect.StopTicker -> { ticker?.cancel(); ticker = null }
            CallEffect.CloseSession -> {
                closeSession()
                CallForegroundService.stop(appContext)
                if (machine.phase == CallPhase.ENDED) scheduleReset(3_000)
            }
        }
    }

    private suspend fun sendOffer(id: String, s: CompletableDeferred<WebRtcSession?>, restart: Boolean) {
        val w = s.await() ?: return
        runCatching {
            val sdp = w.createOffer(restart) ?: return
            api.sendCallOffer(id, sdp)
        }.onFailure { AppLog.i("call", "offer: ${it.message}") }
    }

    /** Создаёт PeerConnection, аудио и очередь входящих сигналов (по порядку). Повторно — возвращает текущую. */
    private fun ensureSession(): CompletableDeferred<WebRtcSession?> {
        session?.let { return it }
        val d = CompletableDeferred<WebRtcSession?>()
        session = d
        val id = machine.callId
        val queue = Channel<CallEvent>(Channel.UNLIMITED)
        signals = queue
        val a = CallAudio(appContext, onRoute = { r -> routeState = r; publish() }, onInterrupted = { v -> focusLost = v; applyMute() })
        audio = a
        a.start()
        scope.launch {
            val w = runCatching {
                val servers = mapIceServers(runCatching { api.iceServers().iceServers }.getOrDefault(emptyList()))
                WebRtcSession(appContext, egl, servers, listener)
            }.onFailure { AppLog.i("call", "session: ${it.message}") }.getOrNull()
            if (session !== d) {
                // Звонок закончился, пока грузились ICE-серверы: сессия никому не нужна — закрываем, не присваиваем.
                w?.close()
                d.complete(null)
                return@launch
            }
            webrtc = w
            if (w != null) _videoTracks.value = VideoTracks(w.localVideo, null)
            d.complete(w)
            if (w == null) { if (machine.isLive) { dispatch(CallInput.LocalHangup) }; return@launch }
            applyMute()
            for (ev in queue) {
                if (id != machine.callId) break
                runCatching { handleSignal(id, w, ev) }.onFailure { AppLog.i("call", "signal ${ev.kind}: ${it.message}") }
            }
        }
        return d
    }

    private suspend fun handleSignal(id: String?, w: WebRtcSession, ev: CallEvent) {
        id ?: return
        when (ev.kind?.uppercase()) {
            "OFFER" -> if (!machine.isCaller) {
                val sdp = ev.sdp ?: return
                val answer = w.onRemoteOffer(sdp)
                scope.launch { publishTracks(w) } // трансивер сопоставлен после remote description
                securityEmoji = w.securityEmoji(); publish()
                api.sendCallAnswer(id, answer)
            }
            "ANSWER" -> if (machine.isCaller) ev.sdp?.let {
                w.onRemoteAnswer(it); scope.launch { publishTracks(w) }
                securityEmoji = w.securityEmoji(); publish()
            }
            "ICE" -> ev.candidate?.let { w.addRemoteIce(it, ev.sdpMid, ev.sdpMLineIndex) }
        }
    }

    private val listener = object : WebRtcSession.Listener {
        override fun onLocalIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int) {
            val id = machine.callId ?: return
            scope.launch { runCatching { api.sendCallIce(id, candidate, sdpMid, sdpMLineIndex) } }
        }

        override fun onCtlState(open: Boolean) {
            scope.launch {
                if (webrtc != null) {
                    ctlOpen = open; publish()
                    if (open && pendingVideo.take(machine.callId)) {
                        camTimeout?.cancel()
                        toggleCamera()
                        if (!camOn) cameraUnavailable()
                    }
                }
            }
        }

        override fun onRemoteVideo() {
            scope.launch { webrtc?.let { publishTracks(it) } }
        }

        override fun onPeerCam(state: PeerCam) {
            scope.launch { if (webrtc != null) { peerCam = state; publish() } }
        }

        override fun onLinkState(state: IceLinkState) {
            val now = SystemClock.elapsedRealtime()
            scope.launch {
                when (state) {
                    IceLinkState.CONNECTED -> { applyMute(); dispatch(CallInput.IceConnected(now)) }
                    IceLinkState.DISCONNECTED -> dispatch(CallInput.IceLost(now, failed = false))
                    IceLinkState.FAILED -> dispatch(CallInput.IceLost(now, failed = true))
                }
            }
        }
    }

    private fun closeSession() {
        // Рендереры отписываем синхронно: к webrtc.close() у них не должно остаться sink'ов на освобождаемых треках.
        videoDetachHooks.toList().forEach { runCatching { it() } }
        _videoTracks.value = VideoTracks()
        camOn = false; camPaused = false; peerCam = PeerCam.UNKNOWN; localBig = false; ctlOpen = false; frontCam = true
        pendingVideo.clear(); camTimeout?.cancel()
        securityEmoji = emptyList()
        signals?.close(); signals = null
        audio?.stop(); audio = null
        webrtc?.close(); webrtc = null
        session?.let { if (!it.isCompleted) it.complete(null) }
        session = null
    }

    /** #473: система удержала/вернула звонок (входящий GSM) — глушим микрофон и звук так же, как при потере фокуса. */
    fun onSystemHold(held: Boolean) {
        if (heldBySystem == held) return
        heldBySystem = held
        applyMute()
    }

    private fun applyMute() {
        webrtc?.setMuted(muted || interrupted)
        webrtc?.setRemoteAudioMuted(peerMuted)
    }

    private fun scheduleReset(afterMs: Long) {
        resetJob?.cancel()
        resetJob = scope.launch {
            delay(afterMs)
            // Экран, если открыт, закроется сам по IDLE; без него просто чистим состояние.
            dispatch(CallInput.Reset)
        }
    }

    private fun startService() {
        CallForegroundService.start(appContext)
    }

    /** #468: рингтон/уведомления входящего и «пропущенного»; подписан на [ui] всю жизнь процесса. */
    @Suppress("unused")
    private val notifier = IncomingCallNotifier(appContext, this, settings, scope)

    /** #473: self-managed Telecom поверх текущего пути; выключен в настройках по умолчанию. */
    @Suppress("unused")
    private val telecom = TelecomBridge(appContext, this, settings, scope)

    private fun publish() {
        val phase = if (starting && machine.phase == CallPhase.IDLE) CallPhase.OUTGOING else machine.phase
        val idle = phase == CallPhase.IDLE
        if (phase == CallPhase.ENDED || phase == CallPhase.IDLE) answerRequested.value = false
        pendingAnswer = CallNotifyLogic.clearPendingOnPhase(pendingAnswer, phase, machine.callId) // #533
        if (CallNotifyLogic.shouldApplyPendingAnswer(phase, machine.callId, pendingAnswer, SystemClock.elapsedRealtime())) {
            pendingAnswer = null
            openScreenRequested.value = true; answerRequested.value = true
        }
        if (phase == CallPhase.INCOMING) machine.callId?.let { if (seenIncoming.add(it) && seenIncoming.size > 30) seenIncoming.remove(seenIncoming.first()) }
        _ui.value = CallUiState(
            phase = phase,
            callId = machine.callId,
            chatId = chatId.takeUnless { idle },
            peerUserId = peerUserId.takeUnless { idle },
            peerName = if (idle) "" else peerName,
            peerPhoto = peerPhoto.takeUnless { idle },
            isCaller = if (starting) true else machine.isCaller,
            endReason = machine.endReason,
            errorCode = errorCode.takeUnless { idle },
            activeSinceMs = machine.activeSinceMs,
            muted = muted,
            peerMuted = peerMuted,
            route = routeState.selected,
            availableRoutes = routeState.available,
            camOn = camOn,
            camPaused = camPaused,
            frontCam = frontCam,
            peerCam = peerCam,
            localBig = localBig,
            peerVideoCapable = ctlOpen,
            securityEmoji = securityEmoji.takeUnless { idle } ?: emptyList(),
        )
    }
}

private const val PENDING_ANSWER_MS = 15_000L
