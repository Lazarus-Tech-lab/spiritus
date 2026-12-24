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
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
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
    private lateinit var name: TextView
    private lateinit var status: TextView
    private lateinit var muteBtn: FrameLayout
    private lateinit var muteIcon: ImageView
    private lateinit var soundBtn: FrameLayout
    private lateinit var hangupBtn: FrameLayout
    private lateinit var acceptBtn: FrameLayout
    private lateinit var declineBtn: FrameLayout
    private var last = CallUiState()
    private var avatarKey: String? = null

    override fun build(): View {
        calls.screenOpen = true
        val root = context.vbox {
            gravity = Gravity.CENTER_HORIZONTAL
            bg { it.bg }
            insetsPadding(top = true, bottom = true)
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
        hangupBtn = roundButton(row, R.drawable.ic_call_end, context.getString(R.string.call_hangup)) { calls.hangup() }
        soundBtn = roundButton(row, R.drawable.ic_volume, context.getString(R.string.call_sound)) { chooseRoute() }
        declineBtn = roundButton(row, R.drawable.ic_call_end, context.getString(R.string.call_decline)) { calls.hangup() }
        acceptBtn = roundButton(row, R.drawable.ic_call, context.getString(R.string.call_accept)) { accept() }
        root.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 40.dp })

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
        return root
    }

    override fun onDestroy() { calls.screenOpen = false }

    private fun roundButton(row: LinearLayout, icon: Int, description: String, onClick: () -> Unit): FrameLayout {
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
        row.addView(b, LinearLayout.LayoutParams(68.dp, 68.dp).apply { marginStart = 16.dp; marginEnd = 16.dp })
        return b
    }

    private fun paint(b: FrameLayout, fill: Int, tint: Int) {
        b.background = oval(fill)
        (b.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(tint)
    }

    private fun render(st: CallUiState) {
        last = st
        if (st.phase == CallPhase.IDLE) { view.post { if (!isDestroyed) close() }; return }
        val p = Theme.palette
        name.text = st.peerName
        status.text = callStatusText(context, st)
        val key = st.peerUserId + "|" + st.peerPhoto
        if (key != avatarKey) {
            avatarKey = key
            avatar.set(st.peerName, st.peerUserId ?: "", st.peerPhoto, scope)
        }
        val incoming = st.phase == CallPhase.INCOMING
        val ended = st.phase == CallPhase.ENDED
        muteBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        soundBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        hangupBtn.visibility = if (incoming || ended) View.GONE else View.VISIBLE
        acceptBtn.visibility = if (incoming) View.VISIBLE else View.GONE
        declineBtn.visibility = if (incoming) View.VISIBLE else View.GONE
        muteIcon.setImageResource(if (st.muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        muteBtn.contentDescription = context.getString(if (st.muted) R.string.call_unmute else R.string.call_mute)
        paint(muteBtn, if (st.muted) p.text else p.soft, if (st.muted) p.bg else p.text)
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
