package ru.spiritus.android.ui

import android.graphics.Rect as AndroidRect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

/**
 * #217: системное плавающее меню выделения в поле ввода + пункты форматирования
 * (Жирный, Курсив, …, Ссылка) — они уходят в «⋮» меню, как в Telegram.
 * Пункты форматирования показываются, только когда есть выделение (доступно «Копировать»).
 */
internal class FormatTextToolbar(
    private val view: View,
    private val items: List<Pair<FormatAction?, String>>,
    private val onFormat: (FormatAction?) -> Unit
) : TextToolbar {
    private var actionMode: ActionMode? = null
    private var rect: Rect = Rect.Zero
    private var onCopy: (() -> Unit)? = null
    private var onPaste: (() -> Unit)? = null
    private var onCut: (() -> Unit)? = null
    private var onSelectAll: (() -> Unit)? = null

    override var status: TextToolbarStatus = TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        this.rect = rect
        onCopy = onCopyRequested
        onPaste = onPasteRequested
        onCut = onCutRequested
        onSelectAll = onSelectAllRequested
        val mode = actionMode
        if (mode == null) {
            status = TextToolbarStatus.Shown
            actionMode = view.startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            mode.invalidate()
            mode.invalidateContentRect()
        }
    }

    override fun hide() {
        status = TextToolbarStatus.Hidden
        actionMode?.finish()
        actionMode = null
    }

    private fun populate(menu: Menu) {
        menu.clear()
        var order = 0
        onCopy?.let { menu.add(0, ID_COPY, order++, android.R.string.copy).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS) }
        onCut?.let { menu.add(0, ID_CUT, order++, android.R.string.cut).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS) }
        onPaste?.let { menu.add(0, ID_PASTE, order++, android.R.string.paste).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS) }
        onSelectAll?.let { menu.add(0, ID_SELECT_ALL, order++, android.R.string.selectAll).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM) }
        // Форматирование — только для выделенного текста.
        if (onCopy != null) {
            items.forEachIndexed { i, (_, label) ->
                menu.add(1, ID_FORMAT_BASE + i, order++, label).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
            }
        }
    }

    private val callback = object : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            populate(menu)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            populate(menu)
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                ID_COPY -> onCopy?.invoke()
                ID_CUT -> onCut?.invoke()
                ID_PASTE -> onPaste?.invoke()
                ID_SELECT_ALL -> {
                    onSelectAll?.invoke()
                    return true // меню остаётся — теперь с форматированием
                }
                else -> {
                    val i = item.itemId - ID_FORMAT_BASE
                    if (i !in items.indices) return false
                    onFormat(items[i].first)
                }
            }
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            actionMode = null
            status = TextToolbarStatus.Hidden
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: AndroidRect) {
            outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    private companion object {
        const val ID_COPY = 1
        const val ID_CUT = 2
        const val ID_PASTE = 3
        const val ID_SELECT_ALL = 4
        const val ID_FORMAT_BASE = 100
    }
}
