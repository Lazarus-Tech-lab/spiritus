package ru.spiritus.android.core.call

/** #468: режим звонка устройства (AudioManager.ringerMode без Android-зависимости). */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/** Что делать при входящем: играть мелодию и/или вибрировать. */
data class RingDecision(val sound: Boolean, val vibrate: Boolean)

object RingPolicy {
    /**
     * [ringtone]: null — системный по умолчанию, "" — «Без звука» (мелодии нет, вибрация по настройке).
     * Режим «Без звука» устройства глушит всё; «Вибро» — только вибрация, если она включена.
     */
    fun decide(mode: RingerMode, vibrateEnabled: Boolean, ringtone: String?): RingDecision = RingDecision(
        sound = mode == RingerMode.NORMAL && ringtone != "",
        vibrate = vibrateEnabled && mode != RingerMode.SILENT,
    )
}
