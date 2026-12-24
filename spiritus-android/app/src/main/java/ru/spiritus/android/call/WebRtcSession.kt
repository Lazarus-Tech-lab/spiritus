package ru.spiritus.android.call

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.call.IceServerSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Состояние ICE-канала в терминах приложения (без типов org.webrtc наружу). */
enum class IceLinkState { CONNECTED, DISCONNECTED, FAILED }

/**
 * #467: один звонок поверх libwebrtc — только аудио (видео — #469). Создаётся, когда звонок принят;
 * сигналинг (offer/answer/ICE через REST) делает [ru.spiritus.android.call.CallManager].
 * Колбэки [Listener] приходят из потоков libwebrtc — получатель сам переходит на нужный поток.
 */
class WebRtcSession(
    context: Context,
    iceServers: List<IceServerSpec>,
    private val listener: Listener,
) {
    interface Listener {
        fun onLocalIce(candidate: String, sdpMid: String?, sdpMLineIndex: Int)
        fun onLinkState(state: IceLinkState)
    }

    private val appContext = context.applicationContext
    private val audioModule: JavaAudioDeviceModule
    private val factory: PeerConnectionFactory
    private val source: AudioSource
    private val track: AudioTrack
    private val pc: PeerConnection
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
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED ->
                    listener.onLinkState(IceLinkState.CONNECTED)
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
    }

    init {
        initGlobals(appContext)
        audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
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
    }

    /** Микрофон выключен — собеседник слышит тишину. */
    fun setMuted(muted: Boolean) {
        if (!closed) track.setEnabled(!muted)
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
        runCatching { track.setEnabled(false) }
        runCatching { pc.close() }
        runCatching { pc.dispose() }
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
