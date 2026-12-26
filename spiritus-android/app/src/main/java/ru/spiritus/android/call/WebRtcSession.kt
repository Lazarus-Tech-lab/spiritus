package ru.spiritus.android.call

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.call.IceServerSpec
import ru.spiritus.android.core.call.PeerCam
import ru.spiritus.android.core.call.encodeCam
import ru.spiritus.android.core.call.parseCam
import ru.spiritus.android.core.call.videoEncodingTuning
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Состояние ICE-канала в терминах приложения (без типов org.webrtc наружу). */
enum class IceLinkState { CONNECTED, DISCONNECTED, FAILED }

/**
 * #467: один звонок поверх libwebrtc; #469 — плюс видео. Создаётся, когда звонок принят;
 * сигналинг (offer/answer/ICE через REST) делает [ru.spiritus.android.call.CallManager].
 * Колбэки [Listener] приходят из потоков libwebrtc — получатель сам переходит на нужный поток.
 */
class WebRtcSession(
    context: Context,
    private val egl: EglBase,
    iceServers: List<IceServerSpec>,
    private val listener: Listener,
) {
    interface Listener {
        fun onLocalIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onLinkState(state: IceLinkState)
        /** #469: собеседник сообщил состояние камеры по DataChannel `ctl`. */
        fun onPeerCam(state: PeerCam)
        /** #469: DataChannel `ctl` открылся/закрылся; не открылся — у собеседника нет видео (старый клиент). */
        fun onCtlState(open: Boolean)
    }

    private val appContext = context.applicationContext
    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val track: AudioTrack
    private val pc: PeerConnection
    private val videoSource: VideoSource
    /** #469: свой видеотрек (`video0`); пока камера выключена — disabled. */
    val localVideo: VideoTrack
    private val videoSender: org.webrtc.RtpSender
    /**
     * #469: видео собеседника. Трансивер заведён через addTrack (libwebrtc при входящем offer переиспользует
     * только такие); трек приходит в [PeerConnection.Observer.onTrack] при применении remote description — см. [CallManager].
     *
     * #604: **не вызывать `pc.transceivers` / `pc.receivers` / `pc.senders`.** Каждый такой вызов делает `dispose()`
     * Java-обёрткам, выданным прошлым вызовом, вместе с их треками: у `VideoTrack` при этом снимаются все sink'и,
     * и рендерер собеседника гаснет (видео «не воспроизводится»). Удалённые треки держим сами — из `onTrack`.
     */
    val remoteVideo: VideoTrack?
        get() = if (closed) null else remoteVideoTrack
    @Volatile private var remoteVideoTrack: VideoTrack? = null
    /** #584/#604: входящие audio-треки (из `onTrack`) для «Выключить звук собеседника». */
    private val remoteAudio = java.util.concurrent.CopyOnWriteArrayList<AudioTrack>()
    @Volatile private var remoteAudioMuted = false
    /** Обёртки из `onTrack` — освобождаем сами в [close] (PeerConnection их не отслеживает). */
    private val trackTransceivers = java.util.concurrent.CopyOnWriteArrayList<RtpTransceiver>()
    private val ctl: DataChannel
    private var capturer: CameraVideoCapturer? = null
    private var captureHelper: SurfaceTextureHelper? = null
    @Volatile private var localCam = PeerCam.OFF
    @Volatile var frontCamera = true
        private set
    private val negotiation = Mutex()
    private val pendingIce = ArrayList<IceCandidate>()
    @Volatile private var remoteSet = false
    @Volatile private var closed = false
    private var awaitingAnswer = false
    private var offerSentAt = 0L

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            AppLog.i("call", "ice $state")
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                    tuneVideo()
                    startStats()
                    listener.onLinkState(IceLinkState.CONNECTED)
                }
                PeerConnection.IceConnectionState.DISCONNECTED -> listener.onLinkState(IceLinkState.DISCONNECTED)
                PeerConnection.IceConnectionState.FAILED -> listener.onLinkState(IceLinkState.FAILED)
                else -> {}
            }
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onIceCandidate(candidate: IceCandidate) {
            if (!closed) listener.onLocalIce(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        }
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onTrack(transceiver: RtpTransceiver) {
            if (closed) return
            trackTransceivers += transceiver
            when (val t = runCatching { transceiver.receiver.track() }.getOrNull()) {
                is VideoTrack -> remoteVideoTrack = t
                is AudioTrack -> { remoteAudio += t; runCatching { t.setEnabled(!remoteAudioMuted) } }
                else -> {}
            }
        }
    }

    init {
        initGlobals(appContext)
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
        val servers = iceServers.map { spec ->
            val builder = PeerConnection.IceServer.builder(spec.urls)
            spec.username?.let { builder.setUsername(it) }
            spec.credential?.let { builder.setPassword(it) }
            // turns: на самоподписанном сертификате сервера (правило 4 CLAUDE.md) — без проверки цепочки.
            if (spec.insecureTls) builder.setTlsCertPolicy(PeerConnection.TlsCertPolicy.TLS_CERT_POLICY_INSECURE_NO_CHECK)
            builder.createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        pc = factory.createPeerConnection(config, observer)
            ?: throw IllegalStateException("createPeerConnection вернул null")
        source = factory.createAudioSource(MediaConstraints())
        track = factory.createAudioTrack("audio0", source)
        pc.addTrack(track, listOf("spiritus"))
        // #469: видео m-line и negotiated DataChannel — в первом offer (бэкенд пускает offer только от звонящего).
        videoSource = factory.createVideoSource(false)
        localVideo = factory.createVideoTrack("video0", videoSource).also { it.setEnabled(false) }
        videoSender = pc.addTrack(localVideo, listOf("spiritus"))
        ctl = pc.createDataChannel("ctl", DataChannel.Init().apply { negotiated = true; id = 0 })
        ctl.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (closed) return
                val open = ctl.state() == DataChannel.State.OPEN
                if (open) sendCam()
                listener.onCtlState(open)
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (closed) return
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                parseCam(String(bytes, Charsets.UTF_8))?.let { listener.onPeerCam(it) }
            }
        })
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var statsOn = false
    private var lastBytes = 0L
    private var lastStatsAt = 0L

    /** #584/#604: только потолок битрейта видео и 30 к/с. Пол битрейта и setBitrate убраны (#604): на слабом канале
     *  энкодер переполнял его, у собеседника видео было чёрным/замёрзшим. Оценку полосы ведёт libwebrtc. */
    private fun tuneVideo() {
        if (closed) return
        val t = videoEncodingTuning()
        runCatching {
            val p = videoSender.parameters
            p.degradationPreference = RtpParameters.DegradationPreference.BALANCED
            for (e in p.encodings) {
                e.maxBitrateBps = t.maxBitrateBps
                e.maxFramerate = t.maxFramerate
            }
            videoSender.parameters = p
        }.onFailure { AppLog.i("call", "tuneVideo: $it") }
    }

    /** #584/#604: раз в 5 с пишет в лог разрешение и битрейт исходящего видео и счётчики входящего (кадры, потери, кодек). */
    private fun startStats() {
        if (statsOn || closed) return
        statsOn = true
        mainHandler.postDelayed(object : Runnable {
            override fun run() {
                if (closed) return
                runCatching {
                    pc.getStats { report ->
                        if (closed) return@getStats
                        runCatching {
                            val out = report.statsMap.values.firstOrNull { it.type == "outbound-rtp" && it.members["kind"] == "video" }
                            val inc = report.statsMap.values.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "video" }
                            if (inc != null) {
                                val codec = (inc.members["codecId"] as? String)?.let { report.statsMap[it]?.members?.get("mimeType") }
                                AppLog.i("call", "video in recv=${inc.members["framesReceived"]} dec=${inc.members["framesDecoded"]} " +
                                    "lost=${inc.members["packetsLost"]} codec=$codec impl=${inc.members["decoderImplementation"]}")
                            }
                            if (out != null) {
                                val bytes = (out.members["bytesSent"] as? Number)?.toLong() ?: 0L
                                val now = System.currentTimeMillis()
                                val kbps = if (lastStatsAt > 0 && now > lastStatsAt) (bytes - lastBytes) * 8 / (now - lastStatsAt) else 0
                                lastBytes = bytes; lastStatsAt = now
                                AppLog.i("call", "video out ${out.members["frameWidth"]}x${out.members["frameHeight"]} " +
                                    "${out.members["framesPerSecond"]}fps ${kbps}kbps")
                            }
                        }
                    }
                }
                if (!closed) mainHandler.postDelayed(this, 5000)
            }
        }, 5000)
    }

    private fun sendCam() {
        if (closed || ctl.state() != DataChannel.State.OPEN) return
        val data = java.nio.ByteBuffer.wrap(encodeCam(localCam).toByteArray(Charsets.UTF_8))
        runCatching { ctl.send(DataChannel.Buffer(data, false)) }
    }

    /** Сообщить собеседнику состояние своей камеры (при открытии канала отправится текущее). */
    fun setCamState(state: PeerCam) {
        localCam = state
        sendCam()
    }

    /** Включить захват камеры; false — камеры нет или не открылась. Вызывать с главного потока. */
    fun startCamera(front: Boolean): Boolean {
        if (closed) return false
        stopCamera()
        return runCatching {
            val enumerator = Camera2Enumerator(appContext)
            val name = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) == front }
                ?: enumerator.deviceNames.firstOrNull() ?: return false
            val cap = enumerator.createCapturer(name, null) ?: return false
            val helper = SurfaceTextureHelper.create("call-capture", egl.eglBaseContext)
            cap.initialize(helper, appContext, videoSource.capturerObserver)
            cap.startCapture(1280, 720, 30)
            capturer = cap; captureHelper = helper
            frontCamera = enumerator.isFrontFacing(name)
            localVideo.setEnabled(true)
            true
        }.getOrElse { AppLog.i("call", "camera: ${it.message}"); stopCamera(); false }
    }

    /** Остановить захват и освободить камеру (кружки/CameraX ей пользуются). */
    fun stopCamera() {
        localVideo.setEnabled(false)
        capturer?.let { c ->
            runCatching { c.stopCapture() }
            runCatching { c.dispose() }
        }
        capturer = null
        captureHelper?.let { runCatching { it.dispose() } }
        captureHelper = null
    }

    /** Фронтальная/задняя; [onDone] — с актуальным признаком «фронтальная». */
    fun switchCamera(onDone: (Boolean) -> Unit) {
        val c = capturer ?: return
        c.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) { frontCamera = isFront; onDone(isFront) }
            override fun onCameraSwitchError(error: String?) { AppLog.i("call", "switch: $error") }
        })
    }

    /** Микрофон выключен — собеседник слышит тишину. */
    fun setMuted(muted: Boolean) {
        if (!closed) track.setEnabled(!muted)
    }

    /** #584: не слышать собеседника — отключаем входящие audio-треки (пришедшие позже — в `onTrack`). */
    fun setRemoteAudioMuted(muted: Boolean) {
        if (closed) return
        remoteAudioMuted = muted
        remoteAudio.forEach { runCatching { it.setEnabled(!muted) } }
    }

    /** Звонящий: offer (при [iceRestart] — с перезапуском ICE); возвращает SDP для отправки. */
    suspend fun createOffer(iceRestart: Boolean): String? = negotiation.withLock {
        // Прошлый offer ещё ждёт answer — повторный не шлём (пока не истёк срок: answer мог потеряться).
        val now = android.os.SystemClock.elapsedRealtime()
        if (iceRestart && awaitingAnswer && now - offerSentAt < OFFER_REPEAT_MS) return@withLock null
        if (iceRestart) {
            // До нового remote description кандидаты собеседника копим: они относятся к новым ICE-параметрам.
            synchronized(pendingIce) { remoteSet = false }
            pc.restartIce()
        }
        awaitingAnswer = true
        offerSentAt = now
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            if (iceRestart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
        }
        val offer = createDescription { pc.createOffer(it, constraints) }
        setLocal(offer)
        offer.description
    }

    /** #470: эмодзи защиты по DTLS-отпечаткам local/remote SDP; пусто, пока обмен SDP не завершён. */
    fun securityEmoji(): List<String> {
        if (closed) return emptyList()
        return runCatching {
            ru.spiritus.android.core.call.CallSecurity.emojiFromSdp(
                pc.localDescription?.description, pc.remoteDescription?.description,
            )
        }.getOrDefault(emptyList())
    }

    /** Звонящий: ответ получателя. */
    suspend fun onRemoteAnswer(sdp: String) = negotiation.withLock {
        // Answer не в have-local-offer (дубль или опоздавший) — игнорируем.
        if (pc.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return@withLock
        setRemote(SessionDescription(SessionDescription.Type.ANSWER, sdp))
        awaitingAnswer = false
        drainIce()
    }

    /** Получатель: offer (в т.ч. повторный при ICE restart); возвращает SDP ответа. */
    suspend fun onRemoteOffer(sdp: String): String = negotiation.withLock {
        // Новый offer (в т.ч. ICE restart): кандидаты копим до установки remote description.
        synchronized(pendingIce) { remoteSet = false }
        setRemote(SessionDescription(SessionDescription.Type.OFFER, sdp))
        drainIce()
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        }
        val answer = createDescription { pc.createAnswer(it, constraints) }
        setLocal(answer)
        answer.description
    }

    /** Кандидат собеседника; до установки remote description копится. */
    fun addRemoteIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int?) {
        if (closed) return
        val ice = IceCandidate(sdpMid ?: "0", sdpMLineIndex ?: 0, candidate)
        synchronized(pendingIce) {
            if (!remoteSet) { pendingIce += ice; return }
        }
        pc.addIceCandidate(ice)
    }

    private fun drainIce() {
        val list = synchronized(pendingIce) {
            remoteSet = true
            ArrayList(pendingIce).also { pendingIce.clear() }
        }
        list.forEach { pc.addIceCandidate(it) }
    }

    fun close() {
        if (closed) return
        closed = true
        mainHandler.removeCallbacksAndMessages(null) // таймер статистики — до pc.dispose()
        runCatching { track.setEnabled(false) }
        runCatching { stopCamera() }
        runCatching { ctl.unregisterObserver() }
        runCatching { ctl.close() }
        runCatching { pc.close() }
        remoteVideoTrack = null
        remoteAudio.clear()
        trackTransceivers.forEach { runCatching { it.dispose() } }
        trackTransceivers.clear()
        runCatching { pc.dispose() }
        runCatching { ctl.dispose() }
        runCatching { localVideo.dispose() }
        runCatching { videoSource.dispose() }
        runCatching { track.dispose() }
        runCatching { source.dispose() }
        runCatching { factory.dispose() }
        runCatching { audioModule.release() }
    }

    // ---------- обёртки над SdpObserver ----------

    private suspend fun createDescription(start: (SdpObserver) -> Unit): SessionDescription = suspendCoroutine { cont ->
        start(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) = cont.resume(desc)
            override fun onCreateFailure(error: String?) = cont.resumeWithException(IllegalStateException("sdp create: $error"))
            override fun onSetSuccess() {}
            override fun onSetFailure(error: String?) {}
        })
    }

    private suspend fun setLocal(desc: SessionDescription) = suspendCoroutine<Unit> { cont ->
        pc.setLocalDescription(setObserver(cont), desc)
    }

    private suspend fun setRemote(desc: SessionDescription) = suspendCoroutine<Unit> { cont ->
        pc.setRemoteDescription(setObserver(cont), desc)
    }

    private fun setObserver(cont: kotlin.coroutines.Continuation<Unit>) = object : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription) {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetSuccess() = cont.resume(Unit)
        override fun onSetFailure(error: String?) = cont.resumeWithException(IllegalStateException("sdp set: $error"))
    }

    private companion object {
        /** Не повторять offer, пока предыдущий ждёт answer меньше этого срока. */
        private const val OFFER_REPEAT_MS = 5_000L
        private var initialized = false

        @Synchronized
        fun initGlobals(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions(),
            )
            initialized = true
        }
    }
}
