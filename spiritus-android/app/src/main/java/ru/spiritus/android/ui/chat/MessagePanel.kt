package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.EmojiCategories
import ru.spiritus.android.ui.EmojiDict
import ru.spiritus.android.ui.GIF_PACK_TITLE
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.PANEL_TABS
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.customEmojiMatches
import ru.spiritus.android.ui.emojiSectionOrder
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.normalizePanelTab
import ru.spiritus.android.ui.stickerSectionAt
import ru.spiritus.android.ui.categoryIcon
import ru.spiritus.android.ui.headerIndices
import ru.spiritus.android.ui.stickerSectionStarts
import ru.spiritus.android.ui.stickers.bindSticker

/** Действия панели — их выполняет экран чата. */
interface PanelActions {
    fun emoji(e: String)
    fun sticker(packId: String, stickerId: String)
    /** #319: вставить свой смайлик в текст. */
    fun customEmoji(packId: String, stickerId: String, emoji: String) {}
    fun openPack(packId: String)
    /** #460: раздел «Смайлики» из секции своих смайликов. */
    fun openEmojis() {}
    fun pickGif(onPicked: (android.net.Uri) -> Unit)
    fun toast(text: CharSequence)
}

/**
 * Панель под полем ввода (перенос `MessagePanel`, #253). #459: три вкладки «Эмодзи | GIF | Стикеры»,
 * между ними — горизонтальный свайп (RecyclerView + PagerSnapHelper) и тап; индикатор следует за жестом.
 * «Эмодзи» — недавние, стандартные категории, затем секции своих смайликов (#319); «Стикеры» — паки не-EMOJI
 * (#170); «GIF» — личный пак (#174). Поиск под вкладками — по текущей вкладке, на GIF скрыт, при смене сбрасывается.
 */
@SuppressLint("ViewConstructor")
class MessagePanel(
    context: Context,
    private val vm: MainViewModel,
    private val scope: CoroutineScope,
    private val overlays: OverlayHost,
    private val actions: PanelActions,
) : LinearLayout(context) {
    private val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
    private var tab = normalizePanelTab(prefs.getString("panel_tab", "emoji"))
    private val tabs = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val indicatorBox = FrameLayout(context)
    private val indicator = View(context)
    private val search: EditText = textField(context, context.getString(R.string.common_search))
    private val pager = RecyclerView(context)
    private val pagerLm = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
    private val pages = arrayOfNulls<FrameLayout>(PANEL_TABS.size)
    private var query = ""
    private var muteSearch = false
    private var recentsEmoji: List<String> = emptyList()
    private var recentsLoaded = false

    /** Запрос действует только на текущую вкладку. */
    private fun qFor(key: String) = if (key == tab) query else ""

    init {
        orientation = VERTICAL
        setBackgroundColor(Theme.palette.bg)
        addView(tabs, LayoutParams(MATCH, WRAP).apply { topMargin = 4.dp })
        indicatorBox.addView(indicator, FrameLayout.LayoutParams(0, 3.dp))
        indicatorBox.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = (r - l) / PANEL_TABS.size
            val lp = indicator.layoutParams
            if (lp.width != w) { lp.width = w; indicator.layoutParams = lp }
            updateIndicator()
        }
        addView(indicatorBox, LayoutParams(MATCH, 3.dp))
        search.minHeight = 40.dp
        addView(search, LayoutParams(MATCH, 40.dp).apply { setMargins(8.dp, 6.dp, 8.dp, 4.dp) })
        addView(pager, LayoutParams(MATCH, 0, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) {
                if (muteSearch) return
                query = e.toString().trim().lowercase(); renderPage(PANEL_TABS.indexOf(tab))
            }
        })
        pager.layoutManager = pagerLm
        pager.setItemViewCacheSize(PANEL_TABS.size)
        pager.overScrollMode = OVER_SCROLL_NEVER
        PagerSnapHelper().attachToRecyclerView(pager)
        pager.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = PANEL_TABS.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
            }) {}
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                val page = h.itemView as FrameLayout
                pages[position] = page
                if (page.tag != position) { page.tag = position; renderPage(position) }
            }
        }
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = updateIndicator()
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val p = pagerLm.findFirstCompletelyVisibleItemPosition()
                if (p >= 0) selectTab(PANEL_TABS[p])
            }
        })
        pagerLm.scrollToPosition(PANEL_TABS.indexOf(tab))
        scope.launch {
            vm.settings.emojiRecents.collect {
                recentsEmoji = it
                // повторно не перерисовываем: тап по эмодзи не должен сбрасывать прокрутку списка
                if (!recentsLoaded) { recentsLoaded = true; renderPage(0) }
            }
        }
        scope.launch {
            var first = true
            vm.stickerPacksChanged.collect {
                if (first) { first = false; return@collect }
                loadPacks(force = true)
            }
        }
        renderTabs()
    }

    private fun updateIndicator() {
        val w = pager.width
        val iw = indicator.layoutParams.width
        indicator.translationX = if (w <= 0) PANEL_TABS.indexOf(tab) * iw.toFloat() else pager.computeHorizontalScrollOffset().toFloat() / w * iw
    }

    private fun selectTab(key: String) {
        if (key == tab) return
        val old = PANEL_TABS.indexOf(tab)
        tab = key
        prefs.edit().putString("panel_tab", key).apply()
        if (query.isNotEmpty() || search.text.isNotEmpty()) {
            query = ""
            muteSearch = true; search.setText(""); muteSearch = false
            renderPage(old)
        }
        renderTabs()
    }

    private fun renderTabs() {
        tabs.removeAllViews()
        val p = Theme.palette
        val labels = mapOf("emoji" to R.string.panel_tab_emoji, "gif" to R.string.gif_title, "stickers" to R.string.stickers_title)
        for (key in PANEL_TABS) {
            tabs.addView(context.textView(context.getString(labels.getValue(key)), Type.Tab).apply {
                gravity = Gravity.CENTER
                setPadding(12.dp, 8.dp, 12.dp, 8.dp)
                background = rippleBg(null, 0f.dp)
                setTextColor(if (key == tab) p.link else p.muted)
                setOnClickListener { selectTab(key); pager.smoothScrollToPosition(PANEL_TABS.indexOf(key)) }
            }, LayoutParams(0, WRAP, 1f))
        }
        indicator.setBackgroundColor(p.link)
        search.visibility = if (tab == "gif") View.GONE else View.VISIBLE
        search.hint = context.getString(if (tab == "emoji") R.string.global_search_hint else R.string.stickers_search_hint)
        updateIndicator()
    }

    private fun renderPage(i: Int) {
        val page = pages.getOrNull(i) ?: return
        page.removeAllViews()
        page.addView(when (PANEL_TABS[i]) {
            "emoji" -> emojiTab()
            "stickers" -> stickersTab()
            else -> gifTab()
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        Theme.apply(page)
    }

    // ---------- Паки (общие для «Эмодзи» и «Стикеры») ----------

    private var packs: List<StickerPackResponse>? = null
    private var details: Map<String, List<StickerResponse>> = emptyMap()
    private var loadingPacks = false

    /** Паки грузим один раз; после загрузки перерисовываем страницы, которым они нужны. */
    private fun loadPacks(force: Boolean = false) {
        if ((packs != null && !force) || loadingPacks) return
        loadingPacks = true
        scope.launch {
            try {
                val mine = vm.api.myStickerPacks()
                val map = HashMap<String, List<StickerResponse>>()
                for (p in mine) runCatching { vm.api.stickerPackDetail(p.id) }.onSuccess { map[p.id] = it.stickers.sortedBy { s -> s.sortOrder ?: 0 } }
                details = map
                packs = mine.filter { it.title != GIF_PACK_TITLE }
            } catch (e: Exception) { packs = emptyList(); actions.toast(apiErrorText(context, e)) }
            loadingPacks = false
            renderPage(0); renderPage(2)
        }
    }

    // ---------- Эмодзи ----------

    private sealed class ECell {
        class Header(val title: String) : ECell()
        class Emoji(val e: String) : ECell()
        class Custom(val packId: String, val s: StickerResponse) : ECell()
    }

    private fun emojiTab(): View {
        val q = qFor("emoji")
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        loadPacks()
        val customPacks = packs?.filter { it.kind == "EMOJI" }.orEmpty()
        val cells = ArrayList<ECell>()
        var sectionStarts: List<Int> = emptyList()
        val stripItems = ArrayList<PackStrip.Item>()
        if (q.isEmpty()) {
            // секции: недавние, стандартные категории, затем свои паки
            val sections = ArrayList<Pair<String, List<ECell>>>()
            if (recentsEmoji.isNotEmpty()) {
                sections += "🕑" to recentsEmoji.map { ECell.Emoji(it) }
                stripItems += PackStrip.Item(context.getString(R.string.stickers_recent), "🕑")
            }
            val standard = EmojiCategories.map { context.getString(it.first) to it.second.map<String, ECell> { e -> ECell.Emoji(e) } }
            EmojiCategories.forEach { stripItems += PackStrip.Item(context.getString(it.first), categoryIcon(it.second)) }
            val custom = customPacks.mapNotNull { p ->
                details[p.id].orEmpty().takeIf { it.isNotEmpty() }?.let { list -> p.title to list.map<StickerResponse, ECell> { ECell.Custom(p.id, it) } }
            }
            sections += emojiSectionOrder(standard, custom)
            // #497: обложка своего пака — его первый смайлик (порядок = порядок секций)
            customPacks.forEach { p ->
                val cover = details[p.id].orEmpty().firstOrNull() ?: return@forEach
                stripItems += PackStrip.Item(p.title, bindCover = { iv -> bindSticker(iv, p.id, cover.id, cover.rev) })
            }
            sectionStarts = stickerSectionStarts(sections.map { it.second.size })
            for ((title, items) in sections) { cells += ECell.Header(title); cells += items }
        } else {
            val hasEmoji = ru.spiritus.android.core.EmojiMatch.hasEmoji(q)
            val dict = EmojiDict.search(context, q, 200).map { it.emoji }
            val found = ((if (hasEmoji) EmojiCategories.flatMap { it.second }.filter { it.contains(q) } else emptyList()) + dict).distinct()
            val queryEmojis = if (hasEmoji) ru.spiritus.android.core.EmojiMatch.split(q) else dict
            cells += found.map { ECell.Emoji(it) }
            for (p in customPacks) for (s in details[p.id].orEmpty()) {
                if (customEmojiMatches(q, queryEmojis, s.name, s.keywords, s.emoji, s.emojis)) cells += ECell.Custom(p.id, s)
            }
        }
        if (cells.isEmpty()) { col.addView(context.emptyState(context.getString(R.string.chat_no_results))); return col }
        val span = 8
        val glm = GridLayoutManager(context, span)
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (cells[position] is ECell.Header) span else 1 }
        val rv = RecyclerView(context)
        if (stripItems.isNotEmpty() && stripItems.size == sectionStarts.size) {
            val strip = PackStrip(context)
            strip.setItems(stripItems) { i -> glm.scrollToPositionWithOffset(sectionStarts[i], 0) }
            var lastMark = 0
            rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                    val cur = stickerSectionAt(glm.findFirstVisibleItemPosition(), sectionStarts)
                    if (cur >= 0 && cur != lastMark) { lastMark = cur; strip.mark(cur) }
                }
            })
            col.addView(strip, LayoutParams(MATCH, WRAP))
        }
        rv.apply {
            layoutManager = glm
            setPadding(6.dp, 4.dp, 6.dp, 8.dp)
            clipToPadding = false
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = cells.size
                override fun getItemViewType(position: Int) = when (cells[position]) { is ECell.Header -> 0; is ECell.Emoji -> 1; is ECell.Custom -> 2 }
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val v: View = when (viewType) {
                        0 -> context.textView(null, Type.Section).apply { setTextColor(Theme.palette.muted); setPadding(6.dp, 10.dp, 6.dp, 4.dp); layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
                        1 -> context.textView(null, Type.Body).apply {
                            textSize = 26f; gravity = Gravity.CENTER
                            layoutParams = RecyclerView.LayoutParams(MATCH, 46.dp)
                            background = rippleBg(null, 12f.dp)
                        }
                        else -> ImageView(context).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(6.dp, 6.dp, 6.dp, 6.dp)
                            layoutParams = RecyclerView.LayoutParams(MATCH, 46.dp)
                            background = rippleBg(null, 12f.dp)
                        }
                    }
                    return object : RecyclerView.ViewHolder(v) {}
                }
                override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                    when (val c = cells[position]) {
                        is ECell.Header -> (h.itemView as TextView).text = c.title
                        is ECell.Emoji -> {
                            (h.itemView as TextView).text = c.e
                            h.itemView.contentDescription = c.e
                            h.itemView.setOnClickListener { scope.launch { vm.settings.pushEmojiRecent(c.e) }; actions.emoji(c.e) }
                        }
                        is ECell.Custom -> {
                            val iv = h.itemView as ImageView
                            bindSticker(iv, c.packId, c.s.id, c.s.rev) // анимированные анимируются
                            iv.contentDescription = c.s.emoji ?: context.getString(R.string.chat_preview_sticker)
                            iv.setOnClickListener { actions.customEmoji(c.packId, c.s.id, c.s.emoji ?: "🙂") } // #319
                        }
                    }
                }
            }
        }
        col.addView(rv, LayoutParams(MATCH, 0, 1f))
        if (q.isEmpty()) col.addView(emojiConfigureLink(), LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END }) // #460
        return col
    }

    // ---------- Стикеры ----------

    /** #460: «Настроить» — вход в раздел «Смайлики» из секции своих смайликов. */
    private fun emojiConfigureLink(): View = context.textView(context.getString(R.string.emoji_configure), Type.Section).apply {
        setTextColor(Theme.palette.link); setPadding(12.dp, 8.dp, 12.dp, 8.dp)
        setOnClickListener { actions.openEmojis() }
    }

    private sealed class Cell { class Header(val title: String) : Cell(); class Sticker(val packId: String, val s: StickerResponse) : Cell() }

    /** Стикеры — паки не-EMOJI (свои смайлики теперь на вкладке «Эмодзи»). */
    private fun stickersTab(): View {
        val box = FrameLayout(context)
        val q = qFor("stickers")
        val loaded = packs?.filter { it.kind != "EMOJI" }
        if (loaded == null) {
            box.addView(context.progress(), FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
            loadPacks()
            return box
        }
        scope.launch {
            val recents = vm.settings.stickerRecents.first()
            val cells = ArrayList<Cell>()
            if (q.isEmpty()) {
                val rec = recents.mapNotNull { pair -> pair.split(":").takeIf { it.size == 2 }?.let { (pid, sid) -> details[pid]?.firstOrNull { it.id == sid }?.let { Cell.Sticker(pid, it) } } }
                if (rec.isNotEmpty()) { cells += Cell.Header(context.getString(R.string.stickers_recent)); cells += rec }
            }
            val queryEmojis: List<String> = when {
                q.isEmpty() -> emptyList()
                ru.spiritus.android.core.EmojiMatch.hasEmoji(q) -> ru.spiritus.android.core.EmojiMatch.split(q)
                else -> EmojiDict.search(context, q, 200).map { it.emoji }
            }
            for (p in loaded) {
                val all = details[p.id].orEmpty()
                val shown = when {
                    q.isEmpty() || p.title.contains(q, ignoreCase = true) -> all
                    // #317: поиск по смайлику — эмодзи в запросе или слово из ключевых слов эмодзи («сердце» → ❤️).
                    else -> all.filter { st -> queryEmojis.any { ru.spiritus.android.core.EmojiMatch.stickerMatches(st.emoji, it) } }
                }
                if (shown.isEmpty()) continue
                cells += Cell.Header(p.title)
                cells += shown.map { Cell.Sticker(p.id, it) }
            }
            box.removeAllViews()
            if (cells.isEmpty()) { box.addView(context.emptyState(context.getString(R.string.stickers_empty_mine))); Theme.apply(box); return@launch }
            val span = 4
            val glm = GridLayoutManager(context, span)
            glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (cells[position] is Cell.Header) span else 1 }
            val rv = RecyclerView(context).apply {
                layoutManager = glm
                setPadding(8.dp, 0, 8.dp, 8.dp)
                clipToPadding = false
                adapter = StickerAdapter(cells)
            }
            // #497: полоса иконок паков (🕑 + обложка каждого пака) в порядке секций; при поиске скрыта
            val starts = headerIndices(cells.map { it is Cell.Header })
            val items = ArrayList<PackStrip.Item>()
            if (q.isEmpty()) {
                val first = cells.firstOrNull()
                if (first is Cell.Header && first.title == context.getString(R.string.stickers_recent)) items += PackStrip.Item(first.title, "🕑")
                for (p in loaded) {
                    val cover = details[p.id].orEmpty().firstOrNull() ?: continue
                    items += PackStrip.Item(p.title, bindCover = { iv -> bindSticker(iv, p.id, cover.id, cover.rev) })
                }
            }
            if (items.isNotEmpty() && items.size == starts.size) {
                val strip = PackStrip(context)
                strip.setItems(items) { i -> glm.scrollToPositionWithOffset(starts[i], 0) }
                var lastMark = 0
                rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(r: RecyclerView, dx: Int, dy: Int) {
                        val cur = stickerSectionAt(glm.findFirstVisibleItemPosition(), starts)
                        if (cur >= 0 && cur != lastMark) { lastMark = cur; strip.mark(cur) }
                    }
                })
                val colv = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                colv.addView(strip, LinearLayout.LayoutParams(MATCH, WRAP))
                colv.addView(rv, LinearLayout.LayoutParams(MATCH, 0, 1f))
                box.addView(colv, FrameLayout.LayoutParams(MATCH, MATCH))
            } else box.addView(rv, FrameLayout.LayoutParams(MATCH, MATCH))
            Theme.apply(box)
        }
        return box
    }

    private inner class StickerAdapter(private val cells: List<Cell>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = cells.size
        override fun getItemViewType(position: Int) = if (cells[position] is Cell.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) context.textView(null, Type.Section).apply { setTextColor(Theme.palette.muted); setPadding(6.dp, 12.dp, 6.dp, 6.dp) }
            else ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(4.dp, 4.dp, 4.dp, 4.dp); background = rippleBg(null, 12f.dp) }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, if (viewType == 0) WRAP else 84.dp)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val c = cells[position]) {
                is Cell.Header -> (h.itemView as TextView).text = c.title
                is Cell.Sticker -> {
                    val iv = h.itemView as ImageView
                    bindSticker(iv, c.packId, c.s.id, c.s.rev)
                    iv.contentDescription = c.s.emoji ?: context.getString(R.string.chat_preview_sticker)
                    iv.setOnClickListener {
                        scope.launch { vm.settings.pushStickerRecent("${c.packId}:${c.s.id}") }
                        actions.sticker(c.packId, c.s.id)
                    }
                    iv.setOnLongClickListener {
                        scope.launch {
                            val fav = "${c.packId}:${c.s.id}" in vm.settings.stickerFavorites.first()
                            overlays.show(Sheet(context, c.s.emoji, listOf(
                                MenuItem(context.getString(R.string.common_send), R.drawable.ic_send) { actions.sticker(c.packId, c.s.id) },
                                MenuItem(if (fav) context.getString(R.string.stickers_uninstall) else "★ " + context.getString(R.string.stickers_title), R.drawable.ic_star) {
                                    scope.launch { vm.settings.toggleStickerFavorite("${c.packId}:${c.s.id}") }
                                },
                                MenuItem(context.getString(R.string.stickers_catalog), R.drawable.ic_sticker) { actions.openPack(c.packId) },
                            )))
                        }
                        true
                    }
                }
            }
        }
    }

    private fun bindSticker(iv: ImageView, packId: String, stickerId: String, rev: Int = 0) = iv.bindSticker(scope, vm, packId, stickerId, rev)

    // ---------- GIF ----------

    private fun gifTab(): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL; setPadding(8.dp, 4.dp, 8.dp, 8.dp) }
        val add = context.textView(context.getString(R.string.gif_add), Type.Tab).apply {
            setTextColor(Theme.palette.link); gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp)
            background = rippleBg(roundRect(Theme.palette.soft, 20f.dp), 20f.dp)
        }
        col.addView(add, LayoutParams(MATCH, WRAP))
        val grid = FrameLayout(context)
        col.addView(grid, LayoutParams(MATCH, 0, 1f).apply { topMargin = 8.dp })
        grid.addView(context.progress(), FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
        var pack: StickerPackResponse? = null
        suspend fun reload() {
            val self = vm.selfUser.value?.id
            pack = runCatching { vm.api.myStickerPacks().firstOrNull { it.title == GIF_PACK_TITLE && it.ownerId == self } }.getOrNull()
            val gifs = pack?.let { p -> runCatching { vm.api.stickerPackDetail(p.id).stickers.sortedByDescending { it.sortOrder ?: 0 } }.getOrDefault(emptyList()) }.orEmpty()
            grid.removeAllViews()
            if (gifs.isEmpty()) { grid.addView(context.emptyState(context.getString(R.string.gif_empty))); Theme.apply(grid); return }
            val pid = pack!!.id
            grid.addView(RecyclerView(context).apply {
                layoutManager = GridLayoutManager(context, 3)
                adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    override fun getItemCount() = gifs.size
                    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        layoutParams = RecyclerView.LayoutParams(MATCH, 110.dp).apply { setMargins(2.dp, 2.dp, 2.dp, 2.dp) }
                        background = roundRect(Theme.palette.surf, 8f.dp); clipToOutline = true
                    }) {}
                    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                        val g = gifs[position]
                        bindSticker(h.itemView as ImageView, pid, g.id, g.rev)
                        h.itemView.setOnClickListener { actions.sticker(pid, g.id) }
                        h.itemView.setOnLongClickListener {
                            overlays.confirm(context, context.getString(R.string.gif_delete_title), null, context.getString(R.string.gif_delete), danger = true) {
                                scope.launch { runCatching { vm.api.deleteSticker(pid, g.id) }; vm.notifyStickerPacksChanged(); reload() }
                            }
                            true
                        }
                    }
                }
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        add.setOnClickListener {
            actions.pickGif { uri ->
                scope.launch {
                    try {
                        val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: error("empty")
                        val target = pack ?: vm.api.createStickerPack(GIF_PACK_TITLE, null, false).also { pack = it }
                        vm.api.addStickerBytes(target.id, bytes, "gif.gif", "image/gif")
                        vm.notifyStickerPacksChanged()
                        reload()
                    } catch (e: Exception) { actions.toast(apiErrorText(context, e)) }
                }
            }
        }
        scope.launch { reload() }
        return col
    }
}
