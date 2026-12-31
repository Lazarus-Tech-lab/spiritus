package ru.spiritus.android.ui

/** Что показывать в колонке ленты планшета (#580). */
enum class ListColumnMode { FULL, COLLAPSED, HIDDEN }

/**
 * Чистая логика ширины планшета: при открытой правой панели вложений колонка ленты сворачивается
 * (340 → 76 dp, затем скрывается), чтобы чат не был уже [MIN_CHAT_DP]. [userCollapsed] — выбор пользователя.
 * Без правой панели (и в горизонтали) — как раньше.
 */
object TabletLayout {
    const val RAIL_DP = 88
    const val LIST_FULL_DP = 340
    const val LIST_COLLAPSED_DP = 76
    const val SIDE_PANEL_DP = 320
    const val MIN_CHAT_DP = 360

    fun listMode(windowWidthDp: Int, sidePanelOpen: Boolean, userCollapsed: Boolean): ListColumnMode {
        val base = if (userCollapsed) ListColumnMode.COLLAPSED else ListColumnMode.FULL
        if (!sidePanelOpen) return base
        fun fits(listDp: Int) = windowWidthDp - RAIL_DP - listDp - SIDE_PANEL_DP >= MIN_CHAT_DP
        return when {
            base == ListColumnMode.FULL && fits(LIST_FULL_DP) -> ListColumnMode.FULL
            fits(LIST_COLLAPSED_DP) -> ListColumnMode.COLLAPSED
            else -> ListColumnMode.HIDDEN
        }
    }
}
