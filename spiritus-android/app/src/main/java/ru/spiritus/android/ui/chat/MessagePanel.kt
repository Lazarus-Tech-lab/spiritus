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
import ru.spiritus.android.ui.apiErrorText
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
 * Панель под полем ввода (перенос `MessagePanel`, #253): «Эмодзи» (недавние, категории, поиск по
 * ключевым словам), «Стикеры» (одна лента паков с заголовками, недавние первыми, #170) и «GIF»
 * (личный пак, #174). Последняя вкладка запоминается.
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
    private var tab = prefs.getString("panel_tab", "emoji") ?: "emoji"
    private val tabs = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val search: EditText = textField(context, context.getString(R.string.common_search))
    private val body = FrameLayout(context)
    private var query = ""
    private var emojiCategory = 0
    private var recentsEmoji: List<String> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(Theme.palette.bg)
        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(8.dp, 6.dp, 8.dp, 4.dp) }
        top.addView(tabs, LayoutParams(WRAP, WRAP))
        search.minHeight = 40.dp
        top.addView(search, LayoutParams(0, 40.dp, 1f).apply { marginStart = 8.dp })
        addView(top, LayoutParams(MATCH, WRAP))
        addView(body, LayoutParams(MATCH, 0, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) { query = e.toString().trim().lowercase(); renderBody() }
        })
        scope.launch { vm.settings.emojiRecents.collect { recentsEmoji = it; if (tab == "emoji") renderBody() } }
        renderTabs()
        renderBody()
    }

    private fun renderTabs() {
        tabs.removeAllViews()
        val p = Theme.palette
        for ((key, label) in listOf("emoji" to R.string.emoji_smileys, "custom" to R.string.emoji_custom, "stickers" to R.string.stickers_title, "gif" to R.string.gif_title)) {
            tabs.addView(context.textView(context.getString(label), Type.Tab).apply {
                setPadding(12.dp, 8.dp, 12.dp, 8.dp)
                val on = key == tab
                background = rippleBg(if (on) roundRect(p.soft, 16f.dp) else null, 16f.dp)
                setTextColor(if (on) p.link else p.muted)
                setOnClickListener { tab = key; prefs.edit().putString("panel_tab", key).apply(); renderTabs(); renderBody() }
            })
        }
        search.visibility = if (tab == "gif") View.GONE else View.VISIBLE
        search.hint = context.getString(if (tab == "emoji") R.string.global_search_hint else R.string.stickers_search_hint)
    }

    private fun renderBody() {
        body.removeAllViews()
        when (tab) {
            "emoji" -> body.addView(emojiTab())
            "stickers" -> body.addView(stickersTab(emojiMode = false))
            "custom" -> body.addView(stickersTab(emojiMode = true)) // #319: свои смайлики
            else -> body.addView(gifTab())
        }
        Theme.apply(body)
    }

    // ---------- Эмодзи ----------

    private fun emojiTab(): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        if (query.isEmpty()) {
            val chips = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val row = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(8.dp, 0, 8.dp, 0) }
            chips.addView(row)
            val p = Theme.palette
            val labels = listOf("🕑") + EmojiCategories.map { context.getString(it.first) }
            labels.forEachIndexed { i, label ->
                val idx = i - 1
                row.addView(context.textView(label, Type.CaptionBold).apply {
                    setPadding(12.dp, 6.dp, 12.dp, 6.dp)
                    val on = idx == emojiCategory
                    background = rippleBg(if (on) roundRect(p.soft, 14f.dp) else null, 14f.dp)
                    setTextColor(if (on) p.link else p.muted)
                    setOnClickListener { emojiCategory = idx; renderBody() }
                })
            }
            col.addView(chips, LayoutParams(MATCH, WRAP))
        }
        val list = when {
            query.isNotEmpty() -> ((if (ru.spiritus.android.core.EmojiMatch.hasEmoji(query)) EmojiCategories.flatMap { it.second }.filter { it.contains(query) } else emptyList()) +
                EmojiDict.search(context, query, 200).map { it.emoji }).distinct()
            emojiCategory < 0 -> recentsEmoji
            else -> EmojiCategories.getOrNull(emojiCategory)?.second.orEmpty()
        }
        if (list.isEmpty()) { col.addView(context.emptyState(context.getString(R.string.chat_no_results))); return col }
        val rv = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 8)
            setPadding(6.dp, 4.dp, 6.dp, 8.dp)
            clipToPadding = false
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = list.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(context.textView(null, Type.Body).apply {
                    textSize = 26f; gravity = Gravity.CENTER
                    layoutParams = RecyclerView.LayoutParams(MATCH, 46.dp)
                    background = rippleBg(null, 12f.dp)
                }) {}
                override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                    val e = list[position]
                    (h.itemView as TextView).text = e
                    h.itemView.contentDescription = e
                    h.itemView.setOnClickListener { scope.launch { vm.settings.pushEmojiRecent(e) }; actions.emoji(e) }
                }
            }
        }
        col.addView(rv, LayoutParams(MATCH, 0, 1f))
        return col
    }

    // ---------- Стикеры ----------

    private var packs: List<StickerPackResponse>? = null
    private var details: Map<String, List<StickerResponse>> = emptyMap()

    /** #460: «Настроить» — вход в раздел «Смайлики» из секции своих смайликов. */
    private fun emojiConfigureLink(): View = context.textView(context.getString(R.string.emoji_configure), Type.Section).apply {
        setTextColor(Theme.palette.link); setPadding(12.dp, 8.dp, 12.dp, 8.dp)
        setOnClickListener { actions.openEmojis() }
    }

    private sealed class Cell { class Header(val title: String) : Cell(); class Sticker(val packId: String, val s: StickerResponse) : Cell() }

    /** Стикеры или (#319) свои смайлики — паки нужного вида, у смайликов сетка мельче и тап вставляет в текст. */
    private fun stickersTab(emojiMode: Boolean): View {
        val box = FrameLayout(context)
        val loaded = packs?.filter { (it.kind == "EMOJI") == emojiMode }
        if (loaded == null) {
            box.addView(context.progress(), FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER))
            scope.launch {
                try {
                    val mine = vm.api.myStickerPacks()
                    val map = HashMap<String, List<StickerResponse>>()
                    for (p in mine) runCatching { vm.api.stickerPackDetail(p.id) }.onSuccess { map[p.id] = it.stickers.sortedBy { s -> s.sortOrder ?: 0 } }
                    details = map
                    packs = mine.filter { it.title != GIF_PACK_TITLE }
                } catch (e: Exception) { packs = emptyList(); actions.toast(apiErrorText(context, e)) }
                if (tab == "stickers" || tab == "custom") renderBody()
            }
            return box
        }
        scope.launch {
            val recents = vm.settings.stickerRecents.first()
            val cells = ArrayList<Cell>()
            if (query.isEmpty() && !emojiMode) {
                val rec = recents.mapNotNull { pair -> pair.split(":").takeIf { it.size == 2 }?.let { (pid, sid) -> details[pid]?.firstOrNull { it.id == sid }?.let { Cell.Sticker(pid, it) } } }
                if (rec.isNotEmpty()) { cells += Cell.Header(context.getString(R.string.stickers_recent)); cells += rec }
            }
            val queryEmojis: List<String> = when {
                query.isEmpty() -> emptyList()
                ru.spiritus.android.core.EmojiMatch.hasEmoji(query) -> ru.spiritus.android.core.EmojiMatch.split(query)
                else -> EmojiDict.search(context, query, 200).map { it.emoji }
            }
            for (p in loaded) {
                val all = details[p.id].orEmpty()
                val shown = when {
                    query.isEmpty() || p.title.contains(query, ignoreCase = true) -> all
                    // #317: поиск по смайлику — эмодзи в запросе или слово из ключевых слов эмодзи («сердце» → ❤️).
                    else -> all.filter { st -> queryEmojis.any { ru.spiritus.android.core.EmojiMatch.stickerMatches(st.emoji, it) } }
                }
                if (shown.isEmpty()) continue
                cells += Cell.Header(p.title)
                cells += shown.map { Cell.Sticker(p.id, it) }
            }
            box.removeAllViews()
            if (cells.isEmpty()) {
                box.addView(context.emptyState(context.getString(if (emojiMode) R.string.emoji_custom_empty else R.string.stickers_empty_mine)))
                if (emojiMode) box.addView(emojiConfigureLink(), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
                Theme.apply(box); return@launch
            }
            val span = if (emojiMode) 7 else 4
            val glm = GridLayoutManager(context, span)
            glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (cells[position] is Cell.Header) span else 1 }
            box.addView(RecyclerView(context).apply {
                layoutManager = glm
                setPadding(8.dp, if (emojiMode) 36.dp else 0, 8.dp, 8.dp)
                clipToPadding = false
                adapter = StickerAdapter(cells, emojiMode)
            }, FrameLayout.LayoutParams(MATCH, MATCH))
            if (emojiMode) box.addView(emojiConfigureLink(), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END))
            Theme.apply(box)
        }
        return box
    }

    private inner class StickerAdapter(private val cells: List<Cell>, private val emojiMode: Boolean = false) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = cells.size
        override fun getItemViewType(position: Int) = if (cells[position] is Cell.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) context.textView(null, Type.Section).apply { setTextColor(Theme.palette.muted); setPadding(6.dp, 12.dp, 6.dp, 6.dp) }
            else ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(4.dp, 4.dp, 4.dp, 4.dp); background = rippleBg(null, 12f.dp) }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, if (viewType == 0) WRAP else if (emojiMode) 48.dp else 84.dp)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val c = cells[position]) {
                is Cell.Header -> (h.itemView as TextView).text = c.title
                is Cell.Sticker -> {
                    val iv = h.itemView as ImageView
                    bindSticker(iv, c.packId, c.s.id)
                    iv.contentDescription = c.s.emoji ?: context.getString(R.string.chat_preview_sticker)
                    iv.setOnClickListener {
                        // #319: свой смайлик — в текст, стикер — отправка
                        if (emojiMode) { actions.customEmoji(c.packId, c.s.id, c.s.emoji ?: "🙂"); return@setOnClickListener }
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

    private fun bindSticker(iv: ImageView, packId: String, stickerId: String) = iv.bindSticker(scope, vm, packId, stickerId)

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
                        bindSticker(h.itemView as ImageView, pid, g.id)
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
