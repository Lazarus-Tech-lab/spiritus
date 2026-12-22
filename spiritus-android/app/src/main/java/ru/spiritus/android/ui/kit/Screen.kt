package ru.spiritus.android.ui.kit

import android.content.Context
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Экран UI на View (#253) — замена `@Composable`-экрана.
 *
 * Жизненный цикл: [attach] → [build] (один раз) → [onShown]/[onHidden] (стал верхним / ушёл вниз
 * или приложение свернули) → [destroy]. Состояние держится в полях экрана и в держателях
 * [Reactive]; View можно перекрасить ([Theme]) без пересоздания.
 */
abstract class Screen {
    lateinit var host: ScreenHost
        private set
    /** Навигатор, в стеке которого живёт экран (на планшете их несколько). */
    lateinit var navigator: Navigator
        internal set

    val context: Context get() = host.context

    private val job = SupervisorJob()
    /** Корутины экрана; отменяются в [destroy]. */
    val scope = CoroutineScope(Dispatchers.Main.immediate + job)

    private var _view: View? = null
    val view: View get() = _view ?: build().also { _view = it; it.setTag(ru.spiritus.android.R.id.kit_screen, this) }
    val isBuilt: Boolean get() = _view != null

    var isShown: Boolean = false
        private set
    var isDestroyed: Boolean = false
        private set

    private val disposers = ArrayList<() -> Unit>()

    /** Можно ли закрыть экран свайпом вправо. */
    open val swipeBack: Boolean get() = true

    internal fun attach(host: ScreenHost, navigator: Navigator) {
        this.host = host
        this.navigator = navigator
    }

    /** Построить View экрана. Вызывается один раз. */
    protected abstract fun build(): View

    internal fun dispatchShown() { if (!isShown && !isDestroyed) { isShown = true; onShown() } }
    internal fun dispatchHidden() { if (isShown) { isShown = false; onHidden() } }

    protected open fun onShown() {}
    protected open fun onHidden() {}

    /** Системная «Назад»: true — экран обработал сам (закрыл панель, снял выделение…). */
    open fun onBack(): Boolean = false

    /** Результат от экрана выше по стеку (выбор контакта, файла и т.п.). */
    open fun onResult(key: String, value: Any?) {}

    internal fun destroy() {
        if (isDestroyed) return
        dispatchHidden()
        isDestroyed = true
        disposers.forEach { it() }
        disposers.clear()
        onDestroy()
        job.cancel()
        scope.cancel()
    }

    protected open fun onDestroy() {}

    /** Выполнить при уничтожении экрана. */
    fun onDispose(block: () -> Unit) { disposers += block }

    /** Подписаться на держатель: [render] вызывается сразу и после каждого изменения. */
    fun watch(r: Reactive, render: () -> Unit) {
        render()
        onDispose(r.observe(render))
    }

    /** Собирать поток в корутинах экрана. */
    fun <T> Flow<T>.watch(block: suspend (T) -> Unit): Job = scope.launch { collect { block(it) } }

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = block)

    fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** Закрыть этот экран. */
    fun close() = navigator.remove(this)
}

/** То, что экраны получают от приложения (реализует корневой контроллер Activity). */
interface ScreenHost {
    val context: Context
    /** Открыть экран по месту назначения (телефон — в общий стек; планшет — в нужную колонку). */
    fun open(screen: Screen, from: Screen?)
    fun toast(text: CharSequence)
    /** Модальные слои (листы, диалоги, меню). */
    val overlays: OverlayHost
    val isTablet: Boolean
}
