package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.R
import ru.spiritus.android.core.InlineItem
import ru.spiritus.android.data.InlineResult
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.loadRemote

/** Высота панели результатов не больше этого (над полем ввода). */
private const val INLINE_PANEL_MAX_DP = 280

/** #709: панель inline-результатов над полем ввода: article, photo/gif/sticker (превью), document. */
class InlinePanelView(context: Context) : ScrollView(context) {
    private val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        isVerticalScrollBarEnabled = false
        visibility = View.GONE
        addView(col, LayoutParams(MATCH, WRAP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(INLINE_PANEL_MAX_DP.dp, MeasureSpec.AT_MOST))
    }

    /**
     * @param previewUrl путь превью результата (null — без картинки)
     * @param onPick выбор результата; @param onMore «Ещё»; @param onSwitchPm кнопка switchPm
     */
    fun render(
        ui: InlineUi, scope: CoroutineScope, previewUrl: (InlineItem) -> String?,
        onPick: (InlineItem) -> Unit, onMore: () -> Unit, onSwitchPm: (String?) -> Unit,
    ) {
        col.removeAllViews()
        visibility = if (ui.visible) View.VISIBLE else View.GONE
        if (!ui.visible) return
        val c = context
        ui.switchPm?.let { pm ->
            col.hbox {
                minimumHeight = 48.dp; pad(16.dp, 4.dp, 16.dp, 4.dp); gravity = Gravity.CENTER_VERTICAL
                text(pm.text, Type.Tab) { singleLine(); color { it.link } }
                clickable { onSwitchPm(pm.startParameter) }
            }
        }
        if (ui.query.isEmpty() && !ui.placeholder.isNullOrBlank()) {
            col.text(ui.placeholder, Type.Subtitle) { pad(16.dp, 10.dp, 16.dp, 10.dp); color { it.muted } }
        }
        if (ui.items.isEmpty()) {
            when {
                ui.loading -> col.text(c.getString(R.string.inline_loading), Type.Subtitle) { pad(16.dp, 10.dp, 16.dp, 10.dp); color { it.muted } }
                ui.done && ui.query.isNotEmpty() -> col.text(c.getString(R.string.inline_empty), Type.Subtitle) { pad(16.dp, 10.dp, 16.dp, 10.dp); color { it.muted } }
            }
        }
        for (item in ui.items) {
            val r = item.result
            col.hbox {
                minimumHeight = 56.dp; pad(16.dp, 6.dp, 16.dp, 6.dp); gravity = Gravity.CENTER_VERTICAL
                val thumb = previewUrl(item)
                if (thumb != null || r.type != "article") {
                    val iv = ImageView(c).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = roundRect(Theme.palette.soft, 8f.dp)
                        clipToOutline = true
                    }
                    add(iv, 44.dp, 44.dp)
                    iv.loadRemote(scope, thumb)
                }
                vbox(0, WRAP) {
                    weight = 1f
                    if (thumb != null || r.type != "article") margins(start = 12.dp)
                    text(inlineTitle(r), Type.Tab) { singleLine() }
                    inlineSubtitle(r)?.let { sub -> text(sub, Type.Subtitle) { singleLine(); color { it.muted } } }
                }
                clickable { onPick(item) }
            }
        }
        if (ui.nextOffset != null) {
            col.hbox {
                minimumHeight = 48.dp; gravity = Gravity.CENTER
                text(c.getString(if (ui.loadingMore) R.string.inline_loading else R.string.inline_more), Type.Tab) { color { it.link } }
                if (!ui.loadingMore) clickable { onMore() }
            }
        }
        Theme.apply(col)
    }
}

internal fun inlineTitle(r: InlineResult): String =
    (r.title ?: r.fileName ?: r.caption)?.takeIf { it.isNotBlank() } ?: r.type

internal fun inlineSubtitle(r: InlineResult): String? = when (r.type) {
    "document" -> listOfNotNull(r.sizeBytes?.takeIf { it > 0 }?.let { formatFileSize(it) }, r.mimeType?.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null }
    "article" -> r.description?.takeIf { it.isNotBlank() }
    else -> r.description?.takeIf { it.isNotBlank() }
}
