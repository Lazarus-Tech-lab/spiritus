package ru.spiritus.android.ui.kit

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.launch
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * Минимальный реактивный слой UI на View (#253): замена `mutableStateOf` из Compose.
 *
 * Держатель состояния наследует [Reactive] и объявляет поля через [state]:
 * ```
 * class ChatTimelineState : Reactive() {
 *     var loading by state(true)
 * }
 * ```
 * Экран подписывается [observe] и перерисовывается. Изменения нескольких полей подряд
 * склеиваются в один вызов наблюдателей (через `post` на главный поток), поэтому писать
 * поля можно в любом порядке и с любого потока — наблюдатели всегда вызываются на главном.
 */
open class Reactive {
    private val listeners = ArrayList<() -> Unit>()
    @Volatile private var scheduled = false
    private val notifier = Runnable {
        scheduled = false
        changeCount++
        for (l in listeners.toTypedArray()) l()
    }

    /** Растёт при каждой доставке изменений — для дешёвой мемоизации ([derived]). */
    var changeCount: Long = 0; private set

    /** Подписка; возвращает функцию отписки. Вызывать на главном потоке. */
    fun observe(listener: () -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    /** Сообщить наблюдателям, что состояние изменилось (поля [state] делают это сами). */
    fun notifyChanged() {
        if (scheduled) return
        scheduled = true
        MAIN.post(notifier)
    }

    protected fun <T> state(initial: T): ReadWriteProperty<Any?, T> = StateProperty(initial)

    /**
     * Производное значение: пересчитывается, только если изменилась хотя бы одна из
     * зависимостей ([deps] сравниваются по `==`). Аналог `derivedStateOf`.
     */
    protected fun <T> derived(deps: () -> List<Any?>, compute: () -> T): Lazy<T> = object : Lazy<T> {
        private var lastDeps: List<Any?>? = null
        private var cached: Any? = null
        override val value: T
            get() {
                val d = deps()
                if (lastDeps == null || !sameDeps(lastDeps!!, d)) {
                    cached = compute()
                    lastDeps = d
                }
                @Suppress("UNCHECKED_CAST")
                return cached as T
            }
        override fun isInitialized() = lastDeps != null
    }

    private fun sameDeps(a: List<Any?>, b: List<Any?>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            val x = a[i]; val y = b[i]
            // Массивы и списки сообщений сравниваем по ссылке: equals по большим спискам дорогой.
            if (x is List<*> || x is ByteArray) { if (x !== y) return false } else if (x != y) return false
        }
        return true
    }

    private inner class StateProperty<T>(private var value: T) : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            if (this.value === value) return
            if (value !is List<*> && this.value == value) return
            this.value = value
            notifyChanged()
        }
    }

    companion object {
        val MAIN = Handler(Looper.getMainLooper())
    }
}

/**
 * Аналог `LaunchedEffect(key)`: [block] запускается в [scope] сразу и перезапускается
 * (предыдущий отменяется), когда меняется значение [key] после изменений держателя.
 * Возвращает отписку.
 */
fun Reactive.effect(scope: kotlinx.coroutines.CoroutineScope, key: () -> Any?, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit): () -> Unit {
    var last: Any? = Any()
    var job: kotlinx.coroutines.Job? = null
    fun check() {
        val k = key()
        if (k == last) return
        last = k
        job?.cancel()
        job = scope.launch(block = block)
    }
    check()
    val off = observe { check() }
    return { off(); job?.cancel() }
}

/** Отдельное наблюдаемое значение — когда держатель целиком заводить незачем. */
class Cell<T>(initial: T) : Reactive() {
    var value: T by state(initial)
}
