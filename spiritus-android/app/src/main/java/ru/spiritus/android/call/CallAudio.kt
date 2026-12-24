package ru.spiritus.android.call

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.call.AudioRoute
import ru.spiritus.android.core.call.AudioRouteLogic
import ru.spiritus.android.core.call.AudioRouteState

/**
 * #467: платформенная часть звука звонка — режим `MODE_IN_COMMUNICATION`, аудиофокус, маршруты
 * (выбор — в [AudioRouteLogic]), датчик приближения у разговорного динамика.
 * Фокус с USAGE_VOICE_COMMUNICATION заодно ставит на паузу мини-плеер голосовых (#330, [ru.spiritus.android.core.MediaAudioFocus]).
 * Все методы — на главном потоке.
 */
class CallAudio(
    context: Context,
    private val onRoute: (AudioRouteState) -> Unit,
    /** true — звук перехвачен (обычный GSM-звонок и т. п.), false — фокус вернулся. */
    private val onInterrupted: (Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val handler = Handler(Looper.getMainLooper())
    private var state: AudioRouteState = AudioRouteLogic.initial(setOf(AudioRoute.SPEAKER))
    private var focus: AudioFocusRequest? = null
    private var proximity: PowerManager.WakeLock? = null
    private var savedMode = AudioManager.MODE_NORMAL
    private var started = false

    val route: AudioRouteState get() = state

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refreshDevices()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refreshDevices()
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onInterrupted(true)
            AudioManager.AUDIOFOCUS_GAIN -> onInterrupted(false)
        }
    }

    fun start() {
        if (started) return
        started = true
        savedMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
        focus = req
        runCatching { am.requestAudioFocus(req) }
        am.registerAudioDeviceCallback(deviceCallback, handler)
        state = AudioRouteLogic.initial(currentRoutes())
        applyRoute(state.selected)
        onRoute(state)
    }

    fun select(route: AudioRoute) {
        val next = AudioRouteLogic.select(state, route)
        if (next == state) return
        state = next
        applyRoute(next.selected)
        onRoute(next)
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { am.unregisterAudioDeviceCallback(deviceCallback) }
        releaseProximity()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { am.clearCommunicationDevice() }
        else legacyReset()
        focus?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        focus = null
        am.mode = savedMode
    }

    private fun refreshDevices() {
        if (!started) return
        val next = AudioRouteLogic.onDevicesChanged(state, currentRoutes())
        if (next == state) return
        val routeChanged = next.selected != state.selected
        state = next
        if (routeChanged) applyRoute(next.selected)
        onRoute(next)
    }

    private fun currentRoutes(): Set<AudioRoute> {
        val out = HashSet<AudioRoute>()
        for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> out += AudioRoute.EARPIECE
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> out += AudioRoute.SPEAKER
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET -> out += AudioRoute.WIRED
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> out += AudioRoute.BLUETOOTH
                else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) out += AudioRoute.BLUETOOTH
            }
        }
        // Разговорный динамик есть только у телефонов.
        if (!appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) out -= AudioRoute.EARPIECE
        return out
    }

    private fun applyRoute(route: AudioRoute) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val types = when (route) {
                    AudioRoute.EARPIECE -> listOf(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
                    AudioRoute.SPEAKER -> listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
                    AudioRoute.WIRED -> listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)
                    AudioRoute.BLUETOOTH -> listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
                }
                val dev = am.availableCommunicationDevices.firstOrNull { it.type in types }
                if (dev != null) am.setCommunicationDevice(dev) else AppLog.i("call", "нет устройства для $route")
            } else {
                legacyApply(route)
            }
        }.onFailure { AppLog.i("call", "маршрут $route не применён: ${it.message}") }
        setProximity(route == AudioRoute.EARPIECE)
    }

    @Suppress("DEPRECATION")
    private fun legacyApply(route: AudioRoute) {
        when (route) {
            AudioRoute.BLUETOOTH -> { am.isSpeakerphoneOn = false; am.startBluetoothSco(); am.isBluetoothScoOn = true }
            AudioRoute.SPEAKER -> { stopSco(); am.isSpeakerphoneOn = true }
            else -> { stopSco(); am.isSpeakerphoneOn = false }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopSco() {
        if (am.isBluetoothScoOn) { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
    }

    @Suppress("DEPRECATION")
    private fun legacyReset() {
        runCatching { stopSco(); am.isSpeakerphoneOn = false }
    }

    /** Экран гаснет у уха только при разговорном динамике. */
    private fun setProximity(on: Boolean) {
        if (!on) { releaseProximity(); return }
        if (proximity?.isHeld == true) return
        if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "spiritus:call").apply {
            setReferenceCounted(false)
            runCatching { acquire(4 * 60 * 60 * 1000L) }
        }
    }

    private fun releaseProximity() {
        proximity?.let { if (it.isHeld) runCatching { it.release() } }
        proximity = null
    }
}
