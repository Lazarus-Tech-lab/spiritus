package ru.spiritus.android.core.call

/** #467: куда выводится звук звонка. */
enum class AudioRoute { EARPIECE, SPEAKER, WIRED, BLUETOOTH }

/**
 * [available] — только реально доступные маршруты; [selected] — текущий; [base] — последний ручной выбор
 * между разговорным и громким динамиком: на него возвращаемся, когда проводная/BT-гарнитура отключилась.
 */
data class AudioRouteState(
    val available: Set<AudioRoute>,
    val selected: AudioRoute,
    val base: AudioRoute = AudioRoute.EARPIECE,
)

/** Чистая логика выбора маршрута (без Android API — платформенную часть делает CallAudio). */
object AudioRouteLogic {
    /** Старт звонка: проводная > Bluetooth > разговорный динамик > громкий. */
    fun initial(available: Set<AudioRoute>): AudioRouteState {
        val avail = normalize(available)
        val base = if (AudioRoute.EARPIECE in avail) AudioRoute.EARPIECE else AudioRoute.SPEAKER
        return AudioRouteState(avail, best(avail, base), base)
    }

    /** Пользователь выбрал маршрут; недоступный — игнорируется. */
    fun select(s: AudioRouteState, route: AudioRoute): AudioRouteState {
        if (route !in s.available) return s
        val base = if (route == AudioRoute.EARPIECE || route == AudioRoute.SPEAKER) route else s.base
        return s.copy(selected = route, base = base)
    }

    /**
     * Список устройств изменился: новая проводная/BT-гарнитура перехватывает звук (проводная приоритетнее),
     * пропавший выбранный маршрут заменяется лучшим из оставшихся (с возвратом на [AudioRouteState.base]).
     */
    fun onDevicesChanged(s: AudioRouteState, newAvailable: Set<AudioRoute>): AudioRouteState {
        val avail = normalize(newAvailable)
        val added = avail - s.available
        val selected = when {
            AudioRoute.WIRED in added -> AudioRoute.WIRED
            AudioRoute.BLUETOOTH in added -> AudioRoute.BLUETOOTH
            s.selected in avail -> s.selected
            else -> best(avail, s.base)
        }
        val base = if (s.base in avail) s.base else if (AudioRoute.EARPIECE in avail) AudioRoute.EARPIECE else AudioRoute.SPEAKER
        return AudioRouteState(avail, selected, base)
    }

    /** Громкий динамик есть всегда — иначе звук некуда вывести. */
    private fun normalize(available: Set<AudioRoute>): Set<AudioRoute> = available + AudioRoute.SPEAKER

    private fun best(avail: Set<AudioRoute>, base: AudioRoute): AudioRoute = when {
        AudioRoute.WIRED in avail -> AudioRoute.WIRED
        AudioRoute.BLUETOOTH in avail -> AudioRoute.BLUETOOTH
        base in avail -> base
        AudioRoute.EARPIECE in avail -> AudioRoute.EARPIECE
        else -> AudioRoute.SPEAKER
    }
}
