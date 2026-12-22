package ru.spiritus.android.ui

import android.view.View
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Navigator
import ru.spiritus.android.ui.kit.Screen

/**
 * Раскладка главной части приложения (после входа): телефон — один стек экранов,
 * планшет — полоса разделов + лента + чат + правая панель ([TabletShell]).
 */
interface Shell {
    val view: View
    fun open(screen: AppScreen, from: Screen?)
    fun openModal(screen: AppScreen, from: Screen?)
    fun replaceRoot(dest: Dest)
    fun clearToMain()
    fun handleBack(): Boolean
    /** Открытый сейчас чат (для подавления уведомлений). */
    fun openChatId(): String?
    /** Стек для восстановления после пересоздания Activity. */
    fun saveState(): ArrayList<String>
    fun restoreState(keys: List<String>)
    /** Экран, который сейчас видит пользователь (на планшете — верхний в разделе или в окне). */
    val visibleScreen: AppScreen?
    fun setActive(active: Boolean)
    fun destroy()
    /** Последний перенесённый экран-держатель главного раздела (лента/профиль/настройки). */
    val home: HomeHost?
}

/** Главный экран с разделами «Чаты / Профиль / Настройки». */
interface HomeHost {
    var section: Int
}

/** Телефон: один стек, корень — [HomeScreen] с нижней панелью. */
class PhoneShell(private val app: App) : Shell {
    private val nav = Navigator(app.context, app).apply {
        layoutParams = android.view.ViewGroup.LayoutParams(MATCH, MATCH)
        onChanged = { app.onNavigationChanged() }
    }
    override val view: View get() = nav

    init { nav.push(HomeScreen(), animate = false) }

    override val home: HomeHost? get() = nav.screens.firstOrNull() as? HomeHost

    override fun open(screen: AppScreen, from: Screen?) {
        val target = from?.takeIf { it.isBuilt }?.navigator ?: nav
        target.push(screen)
    }

    override fun openModal(screen: AppScreen, from: Screen?) = open(screen, from)

    override fun replaceRoot(dest: Dest) = nav.resetTo(if (dest == Dest.Main) null else screenFor(dest))

    override fun clearToMain() = nav.resetTo(null)

    override fun handleBack(): Boolean {
        if (nav.handleBack()) return true
        val h = home
        if (h != null && h.section != 0) { h.section = 0; return true }
        return false
    }

    override fun openChatId(): String? = (nav.top as? AppScreen)?.dest.let { (it as? Dest.Chat)?.chatId }

    override fun saveState(): ArrayList<String> = encodeNav(nav.screens.drop(1).mapNotNull { (it as? AppScreen)?.dest }, home?.section ?: 0)

    override fun restoreState(keys: List<String>) {
        val (dests, tab) = decodeNav(keys)
        val screens = dests.map { screenFor(it) }
        val homeScreen = HomeScreen()
        nav.replaceAll(listOf<Screen>(homeScreen) + screens)
        homeScreen.section = tab
    }

    override val visibleScreen: AppScreen? get() = nav.top as? AppScreen

    override fun setActive(active: Boolean) { nav.active = active }

    override fun destroy() = nav.destroyAll()
}
