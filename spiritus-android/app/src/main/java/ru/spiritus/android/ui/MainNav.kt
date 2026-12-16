package ru.spiritus.android.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class BackResult { POPPED, TAB_RESET, AT_ROOT }

class MainNavState {
    val backstack = mutableStateListOf<Dest>(Dest.Main)
    var tab by mutableStateOf(0)

    val current: Dest get() = backstack.last()

    fun push(dest: Dest) { backstack.add(dest) }
    fun pop() { if (backstack.size > 1) backstack.removeAt(backstack.lastIndex) }
    fun replaceRoot(dest: Dest) {
        backstack.clear()
        backstack.add(Dest.Main)
        if (dest != Dest.Main) backstack.add(dest)
    }

    fun selectTab(index: Int) { tab = index }

    fun clearToMain() {
        backstack.clear()
        backstack.add(Dest.Main)
    }

    fun handleBack(): BackResult = when {
        backstack.size > 1 -> { pop(); BackResult.POPPED }
        tab != 0 -> { tab = 0; BackResult.TAB_RESET }
        else -> BackResult.AT_ROOT
    }
}
