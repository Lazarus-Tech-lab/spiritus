package ru.spiritus.android.ui.call

import android.Manifest
import android.content.Context
import android.content.res.ColorStateList
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.call.CallManager
import ru.spiritus.android.call.CallUiState
import ru.spiritus.android.core.call.AudioRoute
import ru.spiritus.android.core.call.CallEndReason
import ru.spiritus.android.core.call.CallPhase
import ru.spiritus.android.core.call.PeerCam
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.spacer
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.AvatarView

/** Время разговора м:сс (с часами — ч:мм:сс). */
fun callClock(elapsedMs: Long): String {
    val total = (elapsedMs / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Строка статуса звонка (экран и полоска): фаза, таймер или причина завершения. */
fun callStatusText(context: Context, st: CallUiState): String = when (st.phase) {
    CallPhase.OUTGOING -> context.getString(R.string.call_status_calling)
    CallPhase.INCOMING -> context.getString(R.string.call_status_incoming)
    CallPhase.CONNECTING -> context.getString(R.string.call_status_connecting)
    CallPhase.RECONNECTING -> context.getString(R.string.call_status_reconnecting)
    CallPhase.ACTIVE -> st.activeSinceMs?.let { callClock(SystemClock.elapsedRealtime() - it) } ?: context.getString(R.string.call_status_ongoing)
    CallPhase.ENDED -> when {
        st.errorCode == "err_call_privacy" -> context.getString(R.string.call_err_privacy)
        st.errorCode == "err_call_not_direct" -> context.getString(R.string.call_err_not_direct)
        else -> context.getString(
            when (st.endReason) {
                CallEndReason.COMPLETED -> R.string.call_end_completed
                CallEndReason.DECLINED -> R.string.call_end_declined
                CallEndReason.CANCELLED -> R.string.call_end_cancelled
                CallEndReason.MISSED -> R.string.call_end_missed
                CallEndReason.BUSY -> R.string.call_end_busy
                CallEndReason.FAILED -> R.string.call_end_failed
                CallEndReason.ANSWERED_ELSEWHERE -> R.string.call_end_elsewhere
                else -> R.string.call_end_unknown
            },
        )
    }
    CallPhase.IDLE -> ""
}

/**
 * #467: экран голосового звонка — аватар, имя, статус/таймер, кнопки. Исходящий и активный режим: микрофон,
 * сброс, звук; входящий (минимальный, полный UX — #468): «Ответить»/«Сбросить». Сам звонок живёт в [CallManager],
 * экран закрывается «Назад» без разрыва звонка (в приложении остаётся полоска [CallReturnBar]).
 */
class CallScreen : AppScreen() {
    override val dest: Dest get() = Dest.Call

    private val calls: CallManager get() = (context.applicationContext as SpiritusApp).container.calls

    private lateinit var avatar: AvatarView
    private lateinit var secure: TextView
    private lateinit var name: TextView
    private lateinit var status: TextView
    private lateinit var muteBtn: FrameLayout
    private lateinit var muteIcon: ImageView
    private lateinit var peerMuteBtn: FrameLayout
    private lateinit var peerMuteIcon: ImageView
    private lateinit var soundBtn: FrameLayout
    private lateinit var hangupBtn: FrameLayout
    private lateinit var acceptBtn: FrameLayout
    private lateinit var declineBtn: FrameLayout
    private lateinit var camBtn: FrameLayout
    private lateinit var switchBtn: FrameLayout
    private lateinit var camIcon: ImageView
    private lateinit var content: LinearLayout
    private lateinit var video: CallVideoLayer
    private lateinit var peerPaused: TextView
    private var pip = false
    private var last = CallUiState()
    private var avatarKey: String? = null

    override fun build(): View {
        calls.screenOpen = true
        val root = context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            insetsPadding(top = true, bottom = true)
        }
        content = root
        // #470: эмодзи защиты звонка вверху; нажатие — пояснение.
        secure = root.text("", Type.Screen) {
            color { it.text }; gravity = Gravity.CENTER; visibility = View.GONE; margins(top = 16.dp)
            setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt())
            setOnClickListener {
                app.overlays.confirm(context, context.getString(R.string.call_security_title),
                    context.getString(R.string.call_security_info), context.getString(R.string.common_close)) {}
            }
        }
        root.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        avatar = AvatarView(context, 128.dp)
        root.addView(avatar, LinearLayout.LayoutParams(128.dp, 128.dp))
        name = root.text("", Type.Screen) { color { it.text }; gravity = Gravity.CENTER; margins(top = 24.dp, start = 24.dp, end = 24.dp) }
        status = root.text("", Type.Body) { color { it.muted }; gravity = Gravity.CENTER; margins(top = 8.dp) }
        root.addView(View(context), LinearLayout.LayoutParams(0, 0, 1.4f))

        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        muteBtn = roundButton(row, R.drawable.ic_mic, context.getString(R.string.call_mute)) { calls.toggleMute() }
        muteIcon = muteBtn.getChildAt(0) as ImageView
        camBtn = roundButton(row, R.drawable.ic_videocam, context.getString(R.string.call_camera_on)) { toggleCamera() }
        camIcon = camBtn.getChildAt(0) as ImageView
        switchBtn = roundButton(row, R.drawable.ic_cameraswitch, context.getString(R.string.call_camera_switch)) { calls.switchCamera() }
        hangupBtn = roundButton(row, R.drawable.ic_call_end, context.getString(R.string.call_hangup)) { calls.hangup() }
        soundBtn = roundButton(row, R.drawable.ic_volume, context.getString(R.string.call_sound)) { chooseRoute() }
        peerMuteBtn = roundButton(row, R.drawable.ic_hearing, context.getString(R.string.call_peer_mute)) { calls.togglePeerMute() }
        peerMuteIcon = peerMuteBtn.getChildAt(0) as ImageView
        declineBtn = roundButton(row, R.drawable.ic_call_end, context.getString(R.string.call_decline)) { calls.hangup() }
        acceptBtn = roundButton(row, R.drawable.ic_call, context.getString(R.string.call_accept)) { accept() }
        // #598: на узком экране (360dp и меньше) ряд кнопок прокручивается, а не обрезается.
        val rowScroll = callRowScroll(context, row)
        root.addView(rowScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 40.dp })
        peerPaused = TextView(context).apply {
            text = context.getString(R.string.call_peer_cam_paused)
            setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; visibility = View.GONE
            setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt())
        }
        root.addView(peerPaused, 4, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = 8.dp })

        // #469: видео под кнопками, миниатюра — над ними (касания проходят к ней).
        val frame = FrameLayout(context).apply { bg { it.bg } }
        video = CallVideoLayer(context, calls, (context.applicationContext as SpiritusApp).container.settings, scope, 150.dp, app.isTablet) { calls.swapVideo() }
        frame.addView(video.big, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(video.thumb)
        frame.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob -> if (r - l != orr - ol || b - t != ob - ot) video.relayout() }
        val pipFlow = (context as? ru.spiritus.android.MainActivity)?.inPip
        if (pipFlow != null) pipFlow.watch { p -> pip = p; refresh() }
        calls.videoTracks.watch { refresh() }

        calls.ui.watch { render(it) }
        calls.answerRequested.watch { req ->
            if (req) {
                calls.answerRequested.value = false
                if (calls.ui.value.phase == CallPhase.INCOMING) accept()
            }
        }
        launch {
            while (true) { delay(1000); if (last.phase == CallPhase.ACTIVE) status.text = callStatusText(context, last) }
        }
        return frame
    }

    override fun onShown() {
        // Экран звонка на вершине (только телефон: на планшете звонок в панели — PiP не нужен).
        calls.screenOnTop = !app.isTablet
        // Признак «экран звонка на виду» — на обоих устройствах, для возобновления камеры в onStart.
        calls.screenVisible = true
        if (!pip) calls.resumeCamera()
    }

    override fun onHidden() {
        calls.screenOnTop = false
        calls.screenVisible = false
        // Ушли с экрана (не в PiP): камеру отпускаем, иначе CameraX кружков получит «камера занята».
        if (!pip) calls.pauseCamera()
    }

    override fun onDestroy() { calls.screenOpen = false; calls.screenOnTop = false; calls.screenVisible = false; video.release() }

    private fun toggleCamera() {
        if (last.camOn) { calls.toggleCamera(); return }
        val cam = Manifest.permission.CAMERA
        app.requestPermissions(arrayOf(cam), R.string.perm_camera_call_denied, { AppPermissions.has(context, cam) }) { ok ->
            if (ok) calls.toggleCamera()
        }
    }

    private fun roundButton(row: LinearLayout, icon: Int, description: String, onClick: () -> Unit): FrameLayout =
        callRoundButton(context, row, icon, description, onClick)

    private fun paint(b: FrameLayout, fill: Int, tint: Int) {
        b.background = oval(fill)
        (b.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(tint)
    }

    private fun refresh() { if (last.phase != CallPhase.IDLE) render(last) }

    private fun render(st: CallUiState) {
        last = st
        if (st.phase == CallPhase.IDLE) { view.post { if (!isDestroyed) close() }; return }
        val p = Theme.palette
        name.text = st.peerName
        secure.text = st.securityEmoji.joinToString(" ")
        secure.visibility = if (st.securityEmoji.isEmpty()) View.GONE else View.VISIBLE
        status.text = callStatusText(context, st)
        val key = st.peerUserId + "|" + st.peerPhoto
        if (key != avatarKey) {
            avatarKey = key
            avatar.set(st.peerName, st.peerUserId ?: "", st.peerPhoto, scope)
        }
        val incoming = st.phase == CallPhase.INCOMING
        val ended = st.phase == CallPhase.ENDED
        // #469: видео
        video.bind(calls.videoTracks.value, st, pip)
        content.visibility = if (pip) View.INVISIBLE else View.VISIBLE
        val bigVideo = video.bigShown
        avatar.visibility = if (bigVideo) View.INVISIBLE else View.VISIBLE
        name.setShadowLayer(if (bigVideo) 6f else 0f, 0f, 0f, 0xFF000000.toInt())
        status.setShadowLayer(if (bigVideo) 6f else 0f, 0f, 0f, 0xFF000000.toInt())
        peerPaused.visibility = if (!bigVideo && st.peerCam == PeerCam.PAUSED && !st.localBig) View.VISIBLE else View.GONE
        val live = st.phase == CallPhase.CONNECTING || st.phase == CallPhase.ACTIVE || st.phase == CallPhase.RECONNECTING
        camBtn.visibility = if (live && (st.peerVideoCapable || st.camOn)) View.VISIBLE else View.GONE
        switchBtn.visibility = if (live && st.camOn && !st.camPaused) View.VISIBLE else View.GONE
        camIcon.setImageResource(if (st.camOn) R.drawable.ic_videocam_off else R.drawable.ic_videocam)
        camBtn.contentDescription = context.getString(if (st.camOn) R.string.call_camera_off else R.string.call_camera_on)
        paint(camBtn, if (st.camOn) p.text else p.soft, if (st.camOn) p.bg else p.text)
        paint(switchBtn, p.soft, p.text)
        muteBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        soundBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        hangupBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        acceptBtn.visibility = if (incoming) View.VISIBLE else View.GONE
        declineBtn.visibility = if (incoming) View.VISIBLE else View.GONE
        muteIcon.setImageResource(if (st.muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        muteBtn.contentDescription = context.getString(if (st.muted) R.string.call_unmute else R.string.call_mute)
        paint(muteBtn, if (st.muted) p.text else p.soft, if (st.muted) p.bg else p.text)
        peerMuteBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        peerMuteIcon.setImageResource(if (st.peerMuted) R.drawable.ic_hearing_off else R.drawable.ic_hearing)
        peerMuteBtn.contentDescription = context.getString(if (st.peerMuted) R.string.call_peer_unmute else R.string.call_peer_mute)
        paint(peerMuteBtn, if (st.peerMuted) p.text else p.soft, if (st.peerMuted) p.bg else p.text)
        paint(soundBtn, if (st.route == AudioRoute.SPEAKER) p.text else p.soft, if (st.route == AudioRoute.SPEAKER) p.bg else p.text)
        paint(hangupBtn, p.danger, 0xFFFFFFFF.toInt())
        paint(declineBtn, p.danger, 0xFFFFFFFF.toInt())
        paint(acceptBtn, p.online, 0xFFFFFFFF.toInt())
    }

    private fun accept() {
        val mic = Manifest.permission.RECORD_AUDIO
        app.requestPermissions(arrayOf(mic), R.string.perm_mic_denied, { AppPermissions.has(context, mic) }) { ok ->
            if (ok) calls.accept()
        }
    }

    private fun routeLabel(r: AudioRoute): Int = when (r) {
        AudioRoute.EARPIECE -> R.string.call_route_earpiece
        AudioRoute.SPEAKER -> R.string.call_route_speaker
        AudioRoute.WIRED -> R.string.call_route_wired
        AudioRoute.BLUETOOTH -> R.string.call_route_bluetooth
    }

    private fun chooseRoute() {
        val routes = AudioRoute.values().filter { it in last.availableRoutes }
        app.overlays.choose(context, context.getString(R.string.call_sound), routes.map { context.getString(routeLabel(it)) }, routes.indexOf(last.route)) { i ->
            val r = routes[i]
            if (r == AudioRoute.BLUETOOTH && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // BLUETOOTH_CONNECT — в момент выбора гарнитуры.
                val perm = Manifest.permission.BLUETOOTH_CONNECT
                app.requestPermissions(arrayOf(perm), R.string.perm_bt_denied, { AppPermissions.has(context, perm) }) { ok ->
                    if (ok) calls.selectRoute(r)
                }
            } else calls.selectRoute(r)
        }
    }
}

/** #584/#598: круглая кнопка ряда звонка 48dp (6 видимых = 306dp, влезают в 360dp). */
internal fun callRoundButton(context: android.content.Context, row: LinearLayout, icon: Int, description: String, onClick: () -> Unit): FrameLayout {
    val b = FrameLayout(context)
    val img = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = description
    }
    b.addView(img, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
    b.isClickable = true
    b.isFocusable = true
    b.contentDescription = description
    b.setOnClickListener { onClick() }
    row.addView(b, LinearLayout.LayoutParams(48.dp, 48.dp).apply { marginStart = 3.dp; marginEnd = 3.dp })
    return b
}

/** #598: на узком экране ряд кнопок прокручивается, а не обрезается. */
internal fun callRowScroll(context: android.content.Context, row: LinearLayout): android.widget.HorizontalScrollView =
    android.widget.HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false; isFillViewport = true
        addView(row, FrameLayout.LayoutParams(MATCH, WRAP))
    }
