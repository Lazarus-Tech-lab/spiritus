package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.stickerSectionAt
import ru.spiritus.android.ui.stickerSectionStarts
import ru.spiritus.android.ui.widgets.ChipRow
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.onTextChanged
import ru.spiritus.android.ui.widgets.startForResult

/** Название личного пака, в котором хранятся GIF пользователя (#174). */
internal const val GIF_PACK_TITLE = "GIF"

/** Панель вместо клавиатуры: эмодзи, стикеры, GIF; открывается на последней вкладке. */
@SuppressLint("ViewConstructor")
class MessagePanel(private val screen: AppScreen, private val onEmoji: (String) -> Unit, private val onSticker: (StickerResponse) -> Unit) : LinearLayout(screen.context) {
    private val prefs = context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)
    private val ids = listOf("emoji", "stickers", "gif")
    private val body = FrameLayout(context)
    private val views = arrayOfNulls<View>(3)

    init {
        orientation = VERTICAL
        bg { it.surf }
        val start = ids.indexOf(prefs.getString("panel_tab", "emoji")).coerceAtLeast(0)
        add(ChipRow(context, listOf(R.string.emoji_smileys, R.string.stickers_title, R.string.gif_title).map { context.getString(it) }, start) { show(it) }, MATCH, WRAP) {
            margins(16.dp, 8.dp, 8.dp, 0)
        }
        add(body, MATCH, 0) { weight = 1f }
        show(start)
    }

    private fun show(i: Int) {
        prefs.edit().putString("panel_tab", ids[i]).apply()
        val v = views[i] ?: when (i) {
            0 -> EmojiGrid(screen, onEmoji)
            1 -> StickerGrid(screen, 4, onSticker)
            else -> GifGrid(screen, onSticker)
        }.also { views[i] = it }
        body.removeAllViews()
        body.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        Theme.apply(v)
    }
}

private fun LinearLayout.searchRow(hint: Int, onChange: (String) -> Unit) = add(textField(context, context.getString(hint)), MATCH, 44.dp) {
    minHeight = 44.dp
    singleLine()
    margins(16.dp, 4.dp, 16.dp, 6.dp)
    onTextChanged { onChange(it.trim()) }
}

private class CellHolder(v: View) : RecyclerView.ViewHolder(v)

/** Сетка эмодзи: недавние, категории, поиск по словам. */
@SuppressLint("ViewConstructor")
private class EmojiGrid(private val screen: AppScreen, private val onEmoji: (String) -> Unit) : LinearLayout(screen.context) {
    /** Строка — эмодзи, Int — заголовок категории. */
    private var items: List<Any> = emptyList()
    private var recents: List<String> = emptyList()
    private var query = ""

    private val adapter = object : RecyclerView.Adapter<CellHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Int) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
            val tv = TextView(context).apply { includeFontPadding = false }
            tv.layoutParams = RecyclerView.LayoutParams(MATCH, if (viewType == 0) WRAP else 44.dp)
            val h = CellHolder(tv)
            if (viewType == 0) { tv.pad(8.dp, 8.dp); tv.textSize = 13f }
            else {
                tv.gravity = Gravity.CENTER
                tv.textSize = 25f
                tv.setOnClickListener {
                    val e = items.getOrNull(h.bindingAdapterPosition) as? String ?: return@setOnClickListener
                    onEmoji(e)
                    screen.launch { screen.vm.settings.pushEmojiRecent(e) }
                }
            }
            return h
        }
        override fun onBindViewHolder(holder: CellHolder, position: Int) {
            val tv = holder.itemView as TextView
            when (val it = items[position]) {
                is Int -> { tv.setText(it); tv.setTextColor(Theme.palette.link) }
                is String -> { tv.text = it; tv.setTextColor(Theme.palette.text); tv.background = rippleBg(null, 12f.dp, Theme.palette.ripple) }
            }
        }
    }

    init {
        orientation = VERTICAL
        searchRow(R.string.global_search_hint) { query = it.lowercase(); render() }
        add(RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 8).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (items.getOrNull(position) is Int) 8 else 1 }
            }
            itemAnimator = null
            adapter = this@EmojiGrid.adapter
            clipToPadding = false
            pad(12.dp, 0, 12.dp, 12.dp)
        }, MATCH, 0) { weight = 1f }
        screen.launch { recents = screen.vm.settings.emojiRecents.first(); render() }
        render()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        items = if (query.isEmpty()) buildList {
            if (recents.isNotEmpty()) { add(R.string.stickers_recent); addAll(recents) }
            for ((title, list) in EmojiCategories) { add(title); addAll(list) }
        } else (EmojiCategories.flatMap { it.second } + EmojiKeywords.keys).distinct().filter { it.contains(query) || EmojiKeywords[it]?.contains(query) == true }
        adapter.notifyDataSetChanged()
    }
}

/**
 * Лента стикеров всех моих паков (#170): недавние, избранные, секции паков и нижняя полоса паков.
 * Долгое нажатие — предпросмотр с действиями. Используется в панели чата и на правой панели планшета.
 */
@SuppressLint("ViewConstructor")
class StickerGrid(private val screen: AppScreen, private val columns: Int, private val onSticker: (StickerResponse) -> Unit) : LinearLayout(screen.context) {
    private class Section(val id: String, val title: String, val stickers: List<StickerResponse>, val preview: StickerResponse?)

    private val vm = screen.vm
    private val prefs = context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)
    private var all: List<Section> = emptyList()
    private var sections: List<Section> = emptyList()
    private var flat: List<Any> = emptyList()
    private var starts: List<Int> = emptyList()
    private var query = ""
    private var current = -1
    private var job: Job? = null
    private val strip = LinearLayout(context)
    private val lm = GridLayoutManager(context, columns)
    private val state: StateFrame

    private val adapter = object : RecyclerView.Adapter<CellHolder>() {
        override fun getItemCount() = flat.size
        override fun getItemViewType(position: Int) = if (flat[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
            if (viewType == 0) return CellHolder(TextView(context).apply {
                includeFontPadding = false
                textSize = 13f
                singleLine()
                pad(4.dp, 8.dp)
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            })
            val cell = SquareFrame(context)
            cell.pad(5.dp)
            cell.addView(StickerView(context, vm, screen.scope, animate = false), FrameLayout.LayoutParams(MATCH, MATCH))
            cell.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            val h = CellHolder(cell)
            fun item() = flat.getOrNull(h.bindingAdapterPosition) as? StickerResponse
            cell.setOnClickListener { item()?.let { if ((cell.getChildAt(0) as StickerView).failed) (cell.getChildAt(0) as StickerView).retryLoad() else pick(it) } }
            cell.setOnLongClickListener { item()?.let { preview(it) }; true }
            cell.contentDescription = context.getString(R.string.sticker_send_desc)
            return h
        }
        override fun onBindViewHolder(holder: CellHolder, position: Int) = when (val it = flat[position]) {
            is String -> (holder.itemView as TextView).run { text = it; setTextColor(Theme.palette.link) }
            else -> {
                holder.itemView.background = rippleBg(null, 12f.dp, Theme.palette.ripple)
                ((holder.itemView as FrameLayout).getChildAt(0) as StickerView).bind(it as StickerResponse)
            }
        }
    }

    init {
        orientation = VERTICAL
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (flat.getOrNull(position) is String) columns else 1 }
        val list = RecyclerView(context).apply {
            layoutManager = lm
            itemAnimator = null
            adapter = this@StickerGrid.adapter
            pad(12.dp, 0, 12.dp, 8.dp)
            clipToPadding = false
            addOnScrollListener(object : RecyclerView.OnScrollListener() { override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = markCurrent(user = dy != 0) })
        }
        searchRow(R.string.stickers_search_hint) { query = it.lowercase(); rebuild() }
        state = add(StateFrame(context, list), MATCH, 0) { weight = 1f }
        add(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(strip) }, MATCH, 48.dp)
        state.loading()
        screen.launch { vm.stickerPacksChanged.collect { reload() } }
        reload()
    }

    private fun reload() {
        job?.cancel()
        job = screen.launch {
            try {
                val details = coroutineScope {
                    vm.api.myStickerPacks().filter { it.title != GIF_PACK_TITLE }
                        .map { p -> async { runCatching { vm.api.stickerPackDetail(p.id) }.getOrNull() } }.awaitAll().filterNotNull()
                }
                val byPair = details.flatMap { it.stickers }.associateBy { "${it.packId}:${it.id}" }
                fun pick(ids: List<String>) = ids.mapNotNull { byPair[it] }
                val recents = pick(vm.settings.stickerRecents.first())
                val favs = pick(vm.settings.stickerFavorites.first())
                all = buildList {
                    if (recents.isNotEmpty()) add(Section(RECENTS, context.getString(R.string.stickers_recent), recents, null))
                    if (favs.isNotEmpty()) add(Section(FAVORITES, context.getString(R.string.redesign_favorites), favs, null))
                    for (d in details) if (d.stickers.isNotEmpty())
                        add(Section(d.pack.id, d.pack.title, d.stickers, d.stickers.firstOrNull { it.id == d.pack.previewStickerId } ?: d.stickers.first()))
                }
                val first = current < 0
                rebuild()
                // Открываемся на паке, который смотрели в прошлый раз.
                if (first) sections.indexOfFirst { it.id == prefs.getString("sticker_panel_pack", null) }.takeIf { it > 0 }?.let { lm.scrollToPositionWithOffset(starts[it], 0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (all.isEmpty()) state.error(apiErrorText(context, e)) { state.loading(); reload() }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun rebuild() {
        sections = if (query.isEmpty()) all else all.filter { it.id != RECENTS && it.id != FAVORITES && (it.title.lowercase().contains(query) || it.stickers.any { s -> s.emoji?.contains(query) == true }) }
        starts = stickerSectionStarts(sections.map { it.stickers.size })
        flat = sections.flatMap { listOf<Any>(it.title) + it.stickers }
        adapter.notifyDataSetChanged()
        if (flat.isEmpty()) state.empty(context.getString(if (query.isEmpty()) R.string.stickers_empty_mine else R.string.chat_no_results), context.getString(R.string.stickers_catalog)) { screen.open(Dest.Stickers) }
        else state.content()
        buildStrip()
    }

    private fun buildStrip() {
        strip.removeAllViews()
        current = -1
        sections.forEachIndexed { i, s ->
            val cell = FrameLayout(context).apply {
                contentDescription = s.title
                pad(6.dp)
                setOnClickListener { lm.scrollToPositionWithOffset(starts[i], 0) }
            }
            if (s.preview != null) cell.addView(StickerView(context, vm, screen.scope, animate = false).apply { bind(s.preview) }, FrameLayout.LayoutParams(MATCH, MATCH))
            else cell.icon(if (s.id == RECENTS) R.drawable.ic_clock else R.drawable.ic_star, 24.dp).also { (it.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER }
            strip.addView(cell, LayoutParams(48.dp, 48.dp))
        }
        val more = FrameLayout(context).apply { contentDescription = context.getString(R.string.stickers_catalog); setOnClickListener { screen.open(Dest.Stickers) } }
        more.icon(R.drawable.ic_plus, 24.dp).also { (it.layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER }
        strip.addView(more, LayoutParams(48.dp, 48.dp))
        Theme.apply(strip)
        markCurrent(user = false)
    }

    private fun markCurrent(user: Boolean) {
        val i = stickerSectionAt(lm.findFirstVisibleItemPosition().coerceAtLeast(0), starts)
        if (i == current) return
        current = i
        for (k in 0 until strip.childCount) strip.getChildAt(k).background = if (k == i) roundRect(Theme.palette.soft, 12f.dp) else null
        if (user && query.isEmpty()) sections.getOrNull(i)?.let { prefs.edit().putString("sticker_panel_pack", it.id).apply() }
    }

    private fun pick(s: StickerResponse) {
        onSticker(s)
        screen.launch { vm.settings.pushStickerRecent("${s.packId}:${s.id}") }
    }

    private fun preview(s: StickerResponse) {
        val pair = "${s.packId}:${s.id}"
        screen.launch {
            val fav = pair in vm.settings.stickerFavorites.first()
            screen.app.overlays.show(object : Sheet(context, null, listOf(
                MenuItem(context.getString(R.string.common_send), R.drawable.ic_send) { pick(s) },
                MenuItem(context.getString(if (fav) R.string.redesign_unfavorite else R.string.redesign_favorite), R.drawable.ic_star) { screen.launch { vm.settings.toggleStickerFavorite(pair); reload() } },
                MenuItem(context.getString(R.string.sticker_pack_open), R.drawable.ic_sticker) { screen.open(Dest.StickerPack(s.packId)) },
            )) {
                override fun buildBody(column: LinearLayout) {
                    column.add(StickerView(context, vm, screen.scope), 220.dp, 220.dp) { (layoutParams as LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(0, 8.dp, 0, 12.dp); bind(s) }
                    super.buildBody(column)
                }
            })
        }
    }

    private companion object { const val RECENTS = "__recents__"; const val FAVORITES = "__favorites__" }
}

/** Свои GIF (#174): личный приватный пак «GIF», отправка — обычным путём стикеров. */
@SuppressLint("ViewConstructor")
private class GifGrid(private val screen: AppScreen, private val onSticker: (StickerResponse) -> Unit) : LinearLayout(screen.context) {
    private val vm = screen.vm
    private var pack: StickerPackResponse? = null
    private var gifs: List<StickerResponse> = emptyList()
    private var busy = false
    private val addButton: TextView
    private val state: StateFrame

    private val adapter = object : RecyclerView.Adapter<CellHolder>() {
        override fun getItemCount() = gifs.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CellHolder {
            val cell = SquareFrame(context).apply { pad(4.dp); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
            cell.addView(StickerView(context, vm, screen.scope), FrameLayout.LayoutParams(MATCH, MATCH))
            val h = CellHolder(cell)
            cell.contentDescription = context.getString(R.string.gif_title)
            cell.setOnClickListener { gifs.getOrNull(h.bindingAdapterPosition)?.let(onSticker) }
            cell.setOnLongClickListener { gifs.getOrNull(h.bindingAdapterPosition)?.let { askDelete(it) }; true }
            return h
        }
        override fun onBindViewHolder(holder: CellHolder, position: Int) = ((holder.itemView as FrameLayout).getChildAt(0) as StickerView).bind(gifs[position])
    }

    init {
        orientation = VERTICAL
        addButton = button(context.getString(R.string.gif_add)) { pickGif() }
        addButton.layoutParams = LayoutParams(MATCH, WRAP).apply { setMargins(16.dp, 6.dp, 16.dp, 6.dp) }
        state = add(StateFrame(context, RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 3)
            itemAnimator = null
            adapter = this@GifGrid.adapter
            pad(12.dp, 0, 12.dp, 12.dp)
            clipToPadding = false
        }), MATCH, 0) { weight = 1f }
        reload()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun reload(): Job = screen.launch {
        try {
            val self = vm.selfUser.value?.id
            pack = vm.api.myStickerPacks().firstOrNull { it.title == GIF_PACK_TITLE && it.ownerId == self }
            gifs = pack?.let { p -> vm.api.stickerPackDetail(p.id).stickers.sortedByDescending { it.sortOrder ?: 0 } }.orEmpty()
            adapter.notifyDataSetChanged()
            if (gifs.isEmpty()) state.empty(context.getString(R.string.gif_empty)) else state.content()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error(apiErrorText(context, e)) { state.loading(); reload() }
        }
    }

    private fun pickGif() {
        if (busy) return
        context.startForResult(ActivityResultContracts.GetContent(), "image/gif") { uri: Uri? -> if (uri != null) upload(uri) }
    }

    private fun upload(uri: Uri) {
        busy = true
        addButton.setText(R.string.common_loading)
        screen.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: error(context.getString(R.string.attach_paste_failed))
                val target = pack ?: vm.api.createStickerPack(GIF_PACK_TITLE, null, false).also { pack = it }
                vm.api.addStickerBytes(target.id, bytes, "gif.gif", "image/gif")
                vm.notifyStickerPacksChanged()
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                screen.app.toast(apiErrorText(context, e))
            } finally {
                busy = false
                addButton.setText(R.string.gif_add)
            }
        }
    }

    private fun askDelete(s: StickerResponse) = screen.app.overlays.confirm(context, context.getString(R.string.gif_delete_title), null, context.getString(R.string.gif_delete), danger = true) {
        screen.launch {
            runCatching { vm.api.deleteSticker(s.packId, s.id) }.onFailure { screen.app.toast(apiErrorText(context, it)) }
            vm.notifyStickerPacksChanged()
            reload()
        }
    }
}
