package ru.spiritus.android.core

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build

/**
 * #350: какой микрофон писать голосовые — «авто» (решает система), микрофон телефона или гарнитуры
 * (проводной, USB или Bluetooth). Bluetooth-гарнитура пишет только через канал связи: на Android 12+ —
 * setCommunicationDevice, раньше — SCO; после записи канал освобождается ([release]).
 */
object MicSource {
    const val AUTO = "auto"
    const val PHONE = "phone"
    const val HEADSET = "headset"
    private const val PREFS = "voice_settings"

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mic", AUTO)?.takeIf { it in listOf(AUTO, PHONE, HEADSET) } ?: AUTO

    fun set(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mic", value).apply()

    private val HEADSET_TYPES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO) +
        (if (Build.VERSION.SDK_INT >= 31) setOf(AudioDeviceInfo.TYPE_BLE_HEADSET) else emptySet())

    private fun isBluetooth(d: AudioDeviceInfo) =
        d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    /** Микрофон гарнитуры, если подключена (проводная/USB важнее Bluetooth). */
    fun headsetMic(context: Context): AudioDeviceInfo? {
        val am = context.getSystemService(AudioManager::class.java) ?: return null
        val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type in HEADSET_TYPES }
        return inputs.firstOrNull { !isBluetooth(it) } ?: inputs.firstOrNull()
    }

    private fun builtinMic(context: Context): AudioDeviceInfo? =
        context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_INPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

    /** Подключена ли гарнитура с микрофоном (для подписи в настройках). */
    fun headsetConnected(context: Context) = headsetMic(context) != null

    /** Что нужно сделать после записи (освободить канал Bluetooth); пустое — ничего. */
    class Route(private val release: () -> Unit) { fun release() = runCatching { release.invoke() }.let { } }

    /**
     * Настроить [rec] до prepare(): источник звука и предпочтительное устройство. Вызывать вместо setAudioSource.
     * Для Bluetooth включает канал связи — вызвать [Route.release] после остановки записи.
     */
    fun configure(context: Context, rec: MediaRecorder): Route {
        val choice = get(context)
        val device = when (choice) {
            HEADSET -> headsetMic(context)
            PHONE -> builtinMic(context)
            else -> null
        }
        val am = context.getSystemService(AudioManager::class.java)
        if (device != null && isBluetooth(device) && am != null) {
            rec.setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            val release: () -> Unit = if (Build.VERSION.SDK_INT >= 31) {
                am.setCommunicationDevice(device)
                ({ am.clearCommunicationDevice() })
            } else {
                @Suppress("DEPRECATION") am.startBluetoothSco()
                @Suppress("DEPRECATION") am.isBluetoothScoOn = true
                ({ @Suppress("DEPRECATION") am.stopBluetoothSco(); @Suppress("DEPRECATION") am.isBluetoothScoOn = false })
            }
            if (Build.VERSION.SDK_INT >= 28) rec.setPreferredDevice(device)
            return Route(release)
        }
        rec.setAudioSource(MediaRecorder.AudioSource.MIC)
        if (device != null && Build.VERSION.SDK_INT >= 28) rec.setPreferredDevice(device)
        return Route {}
    }
}
