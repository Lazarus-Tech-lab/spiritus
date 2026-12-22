package ru.spiritus.android.ui

import ru.spiritus.android.ui.kit.Screen
import ru.spiritus.android.ui.kit.ScreenHost

/** Экран приложения: знает своё место назначения (для сохранения стека) и общий [MainViewModel]. */
abstract class AppScreen : Screen() {
    /** Место назначения для восстановления стека; null — экран не восстанавливается. */
    abstract val dest: Dest?

    val app: AppHost get() = host as AppHost
    val vm: MainViewModel get() = app.vm

    /** Открыть место назначения поверх этого экрана (на планшете — в подходящей колонке). */
    fun open(d: Dest) = app.openDest(d, this)
}

/** Возможности приложения для экранов (реализует [App]). */
interface AppHost : ScreenHost {
    val vm: MainViewModel
    fun openDest(dest: Dest, from: Screen?)
    /** Сбросить навигацию к главному экрану и открыть [dest] поверх. */
    fun replaceRoot(dest: Dest)
    fun clearToMain()
    /** Заменить [screen] экраном [dest] (поиск по чату → чат с подсветкой). */
    fun replace(screen: Screen, dest: Dest)
    fun showCertDetails()
    fun checkUpdates()
    /** Показать экран в модальном окне (планшет) или обычным экраном (телефон). */
    fun openModal(dest: Dest, from: Screen?)
}

/** Экран для места назначения: перенесённый на View или временный мост на Compose. */
fun screenFor(dest: Dest): AppScreen =
    viewScreen(dest) ?: ru.spiritus.android.legacy.legacyScreen(dest)
        ?: error("Нет экрана для $dest")

/** Экраны, уже перенесённые на View (#253). */
fun viewScreen(dest: Dest): AppScreen? = when (dest) {
    Dest.Main -> HomeScreen()
    else -> null
}
