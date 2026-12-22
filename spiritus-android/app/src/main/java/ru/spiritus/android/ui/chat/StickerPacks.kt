package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackDetailResponse
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.screens.searchField
import ru.spiritus.android.ui.widgets.StateFrame
import ru.spiritus.android.ui.widgets.TopBar
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.labeledField
import ru.spiritus.android.ui.widgets.page
import ru.spiritus.android.ui.widgets.setOrHide
import ru.spiritus.android.ui.widgets.switchRow

/** Сетка стикеров пака в четыре колонки. */
@SuppressLint("ViewConstructor")
private class PackGrid(private val screen: AppScreen, private val onTap: ((StickerResponse) -> Unit)?, private val onLong: ((StickerResponse) -> Unit)?) : RecyclerView(screen.context) {
    var stickers: List<StickerResponse> = emptyList()
        @SuppressLint("NotifyDataSetChanged") set(v) { field = v; adapter?.notifyDataSetChanged() }

    init {
        layoutManager = GridLayoutManager(context, if (screen.app.isTablet) 5 else 4)
        itemAnimator = null
        clipToPadding = false
        pad(12.dp, 0, 12.dp, 16.dp)
        adapter = object : Adapter<ViewHolder>() {
            override fun getItemCount() = stickers.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
                val cell = SquareFrame(context).apply { pad(4.dp); layoutParams = LayoutParams(MATCH, WRAP) }
                cell.addView(StickerView(context, screen.vm, screen.scope, animate = false), FrameLayout.LayoutParams(MATCH, MATCH))
                val h = object : ViewHolder(cell) {}
                fun item() = stickers.getOrNull(h.bindingAdapterPosition)
                if (onTap != null) cell.setOnClickListener { item()?.let(onTap) }
                if (onLong != null) cell.setOnLongClickListener { item()?.let(onLong); true }
                cell.background = rippleBg(null, 12f.dp, Theme.palette.ripple)
                return h
            }
            override fun onBindViewHolder(holder: ViewHolder, position: Int) {
                holder.itemView.contentDescription = stickers[position].emoji ?: context.getString(R.string.reply_kind_sticker)
                ((holder.itemView as FrameLayout).getChildAt(0) as StickerView).bind(stickers[position])
            }
        }
    }
}

private fun StickerPackDetailResponse.ordered() = stickers.sortedBy { it.sortOrder ?: 0 }

/** Окно пака по тапу на стикер в чате (#170): чат остаётся на месте, проигрывание не прерывается. */
@SuppressLint("ViewConstructor")
class StickerPackSheet(private val screen: AppScreen, private val packId: String, private val onSend: ((StickerResponse) -> Unit)?) : Sheet(screen.context) {
    private lateinit var box: LinearLayout
    private var busy = false

    override fun buildBody(column: LinearLayout) {
        box = column.vbox(MATCH, WRAP)
        load()
    }

    private fun load() {
        box.removeAllViews()
        box.add(context.progress(), 40.dp, 40.dp) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(0, 40.dp, 0, 40.dp) }
        screen.launch {
            try { show(screen.vm.api.stickerPackDetail(packId)) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                box.removeAllViews()
                box.addView(context.emptyState(apiErrorText(context, e), context.getString(R.string.common_retry)) { load() })
                Theme.apply(box)
            }
        }
    }

    private fun show(d: StickerPackDetailResponse) {
        box.removeAllViews()
        val pack = d.pack
        box.vbox(MATCH, WRAP) {
            pad(20.dp, 0, 20.dp, 10.dp)
            text(pack.title, Type.Toolbar, MATCH) { singleLine() }
            text(context.getString(R.string.stickers_count, pack.stickerCount), Type.Subtitle, MATCH) { color { it.muted }; margins(top = 2.dp) }
            if (!pack.description.isNullOrBlank()) text(pack.description, Type.Preview, MATCH) { margins(top = 6.dp) }
        }
        if (d.stickers.isEmpty()) box.addView(context.emptyState(context.getString(R.string.stickers_no_stickers)))
        else box.add(PackGrid(screen, onSend?.let { send -> { s -> dismiss(); send(s) } }, null), MATCH, 300.dp) { stickers = d.ordered() }
        box.hbox(MATCH, WRAP) {
            pad(16.dp, 8.dp)
            if (pack.ownerId != screen.vm.selfUser.value?.id) button(context.getString(if (pack.installedByMe) R.string.stickers_uninstall else R.string.stickers_install), filled = !pack.installedByMe) { toggle(pack) }.apply { weight = 1f; margins(end = 8.dp) }
            button(context.getString(R.string.sticker_pack_open), filled = false) { dismiss(); screen.open(Dest.StickerPack(packId)) }.weight = 1f
        }
        Theme.apply(box)
    }

    private fun toggle(pack: StickerPackResponse) {
        if (busy) return
        busy = true
        screen.launch {
            try { setInstalled(screen, pack); load() } catch (e: CancellationException) { throw e } catch (e: Exception) { screen.app.toast(apiErrorText(context, e)) } finally { busy = false }
        }
    }
}

private suspend fun setInstalled(screen: AppScreen, pack: StickerPackResponse) {
    if (pack.installedByMe) screen.vm.api.uninstallStickerPack(pack.id) else screen.vm.api.installStickerPack(pack.id)
    StickerEmojiIndex.invalidate()
    screen.vm.notifyStickerPacksChanged()
}

/** Диалог создания и правки пака. */
private fun showPackDialog(screen: AppScreen, existing: StickerPackResponse?, onSaved: (StickerPackResponse) -> Unit) {
    val c = screen.context
    lateinit var name: EditText
    lateinit var about: EditText
    lateinit var public: CompoundButton
    lateinit var error: TextView
    var busy = false
    lateinit var dialog: Dialog
    dialog = Dialog(c, c.getString(if (existing == null) R.string.stickers_create else R.string.stickers_edit), body = {
        name = labeledField(c.getString(R.string.stickers_pack_name), existing?.title.orEmpty())
        name.filters = arrayOf(InputFilter.LengthFilter(64))
        about = labeledField(c.getString(R.string.stickers_pack_desc), existing?.description.orEmpty())
        about.filters = arrayOf(InputFilter.LengthFilter(512))
        public = switchRow(c.getString(R.string.stickers_public), null, existing?.isPublic ?: true) { }
        error = errorLine()
    }, buttons = listOf(
        c.getString(R.string.common_cancel) to { true },
        c.getString(R.string.common_save) to {
            val title = name.text.toString().trim()
            if (title.isNotEmpty() && !busy) {
                busy = true
                screen.launch {
                    try {
                        val d = about.text.toString().trim()
                        val pack = if (existing == null) screen.vm.api.createStickerPack(title, d.ifBlank { null }, public.isChecked)
                        else screen.vm.api.updateStickerPack(existing.id, title, d.ifBlank { null }, null, public.isChecked)
                        dialog.dismiss()
                        screen.vm.notifyStickerPacksChanged()
                        onSaved(pack)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error.setOrHide(apiErrorText(c, e))
                    } finally {
                        busy = false
                    }
                }
            }
            false
        },
    ))
    screen.app.overlays.show(dialog)
}

/** Стикеры (настройки): мои паки и каталог с поиском. */
class StickersScreen : AppScreen() {
    override val dest: Dest get() = Dest.Stickers
    private lateinit var state: StateFrame
    private var mine: List<StickerPackResponse> = emptyList()
    private var catalog: List<StickerPackResponse> = emptyList()
    private var query = ""
    private var loaded = false
    private var job: Job? = null
    /** Строка-заголовок (String), заметка (Int) или пак. */
    private var items: List<Any> = emptyList()

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = when (items[position]) { is String -> 0; is Int -> 1; else -> 2 }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType < 2) return object : RecyclerView.ViewHolder(TextView(context).apply {
                includeFontPadding = false
                textSize = if (viewType == 0) 13f else 14f
                if (viewType == 0) typeface = ru.spiritus.android.ui.kit.typefaceFor(700)
                pad(20.dp, if (viewType == 0) 14.dp else 8.dp)
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }) {}
            val row = PackRow(this@StickersScreen)
            val h = object : RecyclerView.ViewHolder(row) {}
            row.setOnClickListener { (items.getOrNull(h.bindingAdapterPosition) as? StickerPackResponse)?.let { open(Dest.StickerPack(it.id)) } }
            return h
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val it = items[position]) {
                is String -> (holder.itemView as TextView).run { text = it; setTextColor(Theme.palette.link) }
                is Int -> (holder.itemView as TextView).run { setText(it); setTextColor(Theme.palette.muted) }
                is StickerPackResponse -> (holder.itemView as PackRow).bind(it)
            }
        }
    }

    override fun build(): View = page(string(R.string.stickers_title), ime = true, actions = {
        iconButton(R.drawable.ic_plus, string(R.string.stickers_create), { it.text }) { showPackDialog(this@StickersScreen, null) { open(Dest.StickerPack(it.id)) } }
    }) {
        searchField(string(R.string.stickers_search_hint)) { q -> query = q.trim(); reload(debounce = true) }
        state = add(StateFrame(context, RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            adapter = this@StickersScreen.adapter
            itemAnimator = null
            clipToPadding = false
            insetsPadding(bottom = true)
        }), MATCH, 0) { weight = 1f }
        state.loading()
        vm.stickerPacksChanged.watch { reload() }
        reload()
    }

    private fun reload(debounce: Boolean = false) {
        job?.cancel()
        job = launch {
            if (debounce) delay(350)
            try {
                mine = vm.api.myStickerPacks()
                catalog = vm.api.stickerPacksCatalog(query.ifBlank { null })
                loaded = true
                render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (loaded) app.toast(apiErrorText(context, e)) else state.error(apiErrorText(context, e)) { state.loading(); reload() }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        val own = mine.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
        val rest = catalog.filter { c -> mine.none { it.id == c.id } }
        items = buildList {
            add(string(R.string.stickers_my))
            if (own.isEmpty()) add(if (mine.isEmpty()) R.string.stickers_empty_mine else R.string.chat_no_results) else addAll(own)
            add(string(R.string.stickers_catalog))
            if (rest.isEmpty()) add(R.string.chat_no_results) else addAll(rest)
        }
        adapter.notifyDataSetChanged()
        state.content()
    }
}

@SuppressLint("ViewConstructor")
private class PackRow(private val screen: AppScreen) : LinearLayout(screen.context) {
    private val preview = StickerView(context, screen.vm, screen.scope, animate = false)
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private val check: View

    init {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 68.dp
        pad(20.dp, 6.dp)
        layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        background = rippleBg(null, 0f, Theme.palette.ripple)
        add(preview, 48.dp, 48.dp)
        vbox(0, WRAP) {
            weight = 1f
            margins(14.dp, 0, 8.dp, 0)
            title = text("", Type.RowTitle, MATCH) { singleLine() }
            sub = text("", Type.Preview, MATCH) { singleLine(); color { it.muted }; margins(top = 3.dp) }
        }
        check = icon(R.drawable.ic_check, 22.dp, { it.accent }) { contentDescription = context.getString(R.string.stickers_installed) }
    }

    fun bind(p: StickerPackResponse) {
        title.text = p.title
        val count = context.getString(R.string.stickers_count, p.stickerCount)
        sub.text = if (p.ownerId == screen.vm.selfUser.value?.id) "$count · ${context.getString(R.string.stickers_owner)}" else count
        check.visible = p.installedByMe
        val id = p.previewStickerId
        if (id != null) preview.bind(StickerResponse(id = id, packId = p.id)) else preview.placeholder()
        Theme.apply(this)
    }
}

/** Пак: описание, установка; владельцу — правка, удаление и добавление стикеров. */
class StickerPackScreen(override val dest: Dest.StickerPack) : AppScreen() {
    private var pack: StickerPackResponse? = null
    private lateinit var bar: TopBar
    private lateinit var state: StateFrame
    private lateinit var info: LinearLayout
    private lateinit var grid: PackGrid
    private lateinit var empty: TextView
    private var busy = false

    override fun build(): View = page(string(R.string.stickers_title)) { b ->
        bar = b
        grid = PackGrid(this@StickerPackScreen, null) { s -> askDelete(s) }
        grid.insetsPadding(bottom = true)
        val body = context.vbox {
            info = vbox(MATCH, WRAP) { pad(20.dp, 4.dp, 20.dp, 12.dp) }
            empty = text(string(R.string.stickers_no_stickers), Type.Body, MATCH) { gravity = Gravity.CENTER; pad(24.dp, 32.dp); color { it.muted }; visible = false }
            add(grid, MATCH, 0) { weight = 1f }
        }
        state = add(StateFrame(context, body), MATCH, 0) { weight = 1f }
        state.loading()
        vm.stickerPacksChanged.watch { reload() }
        launch { reload() }
    }

    private suspend fun reload() {
        try {
            val d = vm.api.stickerPackDetail(dest.packId)
            pack = d.pack
            grid.stickers = d.ordered()
            empty.visible = d.stickers.isEmpty()
            render(d.pack)
            state.content()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (pack == null) state.error(apiErrorText(context, e)) { state.loading(); launch { reload() } } else app.toast(apiErrorText(context, e))
        }
    }

    private fun render(p: StickerPackResponse) {
        val owner = p.ownerId == vm.selfUser.value?.id
        bar.title.text = p.title
        bar.actions.removeAllViews()
        if (owner) {
            bar.actions.iconButton(R.drawable.ic_edit, string(R.string.stickers_edit), { it.text }) { showPackDialog(this, p) { launch { reload() } } }
            bar.actions.iconButton(R.drawable.ic_trash, string(R.string.common_delete), { it.danger }) {
                app.overlays.confirm(context, string(R.string.stickers_delete_pack_confirm), null, string(R.string.common_delete), danger = true) { act { vm.api.deleteStickerPack(p.id); vm.notifyStickerPacksChanged(); close() } }
            }
        }
        info.removeAllViews()
        if (!p.description.isNullOrBlank()) info.text(p.description, Type.Body, MATCH) { margins(bottom = 6.dp) }
        info.text(string(R.string.stickers_count, p.stickerCount), Type.Subtitle, MATCH) { color { it.muted }; margins(bottom = 12.dp) }
        if (owner) info.button(string(R.string.stickers_add)) { open(Dest.StickerEditor(p.id)) }
        else info.button(string(if (p.installedByMe) R.string.stickers_uninstall else R.string.stickers_install), filled = !p.installedByMe) { act { setInstalled(this, p) } }
        Theme.apply(bar.view)
        Theme.apply(info)
    }

    private fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        launch { try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { app.toast(apiErrorText(context, e)) } finally { busy = false } }
    }

    private fun askDelete(s: StickerResponse) {
        if (pack?.ownerId != vm.selfUser.value?.id) return
        app.overlays.confirm(context, string(R.string.stickers_delete_sticker_confirm), null, string(R.string.common_delete), danger = true) {
            act { vm.api.deleteSticker(dest.packId, s.id); vm.notifyStickerPacksChanged() }
        }
    }
}
