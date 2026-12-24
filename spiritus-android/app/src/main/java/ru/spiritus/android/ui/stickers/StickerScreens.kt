package ru.spiritus.android.ui.stickers

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.OverlayHost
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
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.switchRow
import ru.spiritus.android.ui.widgets.topBar

/** Сетка стикеров пака: 4 в ряд, тап/долгое нажатие — колбэки. */
internal fun stickerGrid(context: Context, scope: CoroutineScope, vm: MainViewModel, packId: String, stickers: List<StickerResponse>, onTap: ((StickerResponse) -> Unit)?, onLong: ((StickerResponse) -> Unit)?): View {
    val grid = FlowLayout(context, 6.dp)
    val cell = ((context.resources.displayMetrics.widthPixels.coerceAtMost(560.dp)) - 48.dp - 18.dp) / 4
    for (s in stickers) grid.addView(ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(4.dp, 4.dp, 4.dp, 4.dp)
        background = rippleBg(roundRect(Theme.palette.surf, 14f.dp), 14f.dp)
        contentDescription = s.emoji ?: context.getString(R.string.chat_preview_sticker)
        bindSticker(scope, vm, packId, s.id, s.rev)
        if (onTap != null) setOnClickListener { onTap(s) }
        if (onLong != null) setOnLongClickListener { onLong(s); true }
    }, LinearLayout.LayoutParams(cell, cell))
    return grid
}

/** Пак строкой: обложка, название, число стикеров, «установлен» / «ваш пак». */
internal fun LinearLayout.packRow(scope: CoroutineScope, vm: MainViewModel, p: StickerPackResponse, self: String?, onClick: () -> Unit) = hbox {
    minimumHeight = 64.dp
    pad(16.dp, 6.dp, 16.dp, 6.dp)
    add(ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; p.previewStickerId?.let { bindSticker(scope, vm, p.id, it) } }, 48.dp, 48.dp)
    vbox(0, WRAP) {
        weight = 1f; margins(start = 12.dp)
        text(p.title, Type.RowTitle) { singleLine() }
        val tag = when { p.ownerId == self -> context.getString(R.string.stickers_owner); p.installedByMe -> context.getString(R.string.stickers_installed); else -> null }
        text(listOfNotNull(context.getString(R.string.stickers_count, p.stickerCount.toInt()), tag).joinToString(" · "), Type.Subtitle) { color { it.muted } }
    }
    clickable { onClick() }
}

/**
 * Мои паки вида [kind] с перетаскиванием (долгое нажатие). Порядок меняется оптимистично,
 * затем PUT order; при ошибке — тост и перезагрузка списка через [MainViewModel.notifyStickerPacksChanged].
 */
internal fun LinearLayout.reorderablePacks(
    scope: CoroutineScope, vm: MainViewModel, kind: String, packs: List<StickerPackResponse>, self: String?,
    draggable: Boolean, onOpen: (StickerPackResponse) -> Unit, onError: (Throwable) -> Unit,
) {
    val items = packs.toMutableList()
    val rv = RecyclerView(context)
    rv.layoutManager = LinearLayoutManager(context)
    rv.isNestedScrollingEnabled = false
    rv.overScrollMode = View.OVER_SCROLL_NEVER
    var startOrder = items.map { it.id }
    var putJob: Job? = null
    rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val box = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL; layoutParams = RecyclerView.LayoutParams(MATCH, WRAP) }
            return object : RecyclerView.ViewHolder(box) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val box = h.itemView as LinearLayout
            val p = items[position]
            box.removeAllViews()
            box.packRow(scope, vm, p, self) { onOpen(p) }
            Theme.apply(box)
        }
    }
    val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun isLongPressDragEnabled() = draggable
        override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
            val a = v.bindingAdapterPosition; val b = t.bindingAdapterPosition
            if (a < 0 || b < 0) return false
            items.add(b, items.removeAt(a))
            r.adapter?.notifyItemMoved(a, b)
            return true
        }
        override fun onSwiped(v: RecyclerView.ViewHolder, direction: Int) {}
        override fun onSelectedChanged(v: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(v, state)
            v?.itemView?.alpha = 0.7f
        }
        override fun clearView(r: RecyclerView, v: RecyclerView.ViewHolder) {
            super.clearView(r, v)
            v.itemView.alpha = 1f
            val order = items.map { it.id }
            if (order == startOrder) return
            startOrder = order
            val prev = putJob
            putJob = scope.launch {
                prev?.join() // запросы уходят строго по очереди; OkHttp-вызов не отменяется, поэтому не cancel
                runCatching { vm.api.reorderStickerPacks(kind, order) }
                    .onSuccess { vm.notifyStickerPacksChanged() }
                    .onFailure { onError(it); vm.notifyStickerPacksChanged() }
            }
        }
    })
    touch.attachToRecyclerView(rv)
    addView(rv, LinearLayout.LayoutParams(MATCH, WRAP))
}

/** «Стикеры» (из настроек): мои паки и каталог с поиском, создание пака. */
class StickersScreen : AppScreen() {
    override val dest: Dest get() = Dest.Stickers
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var mine: List<StickerPackResponse> = emptyList()
    private var catalog: List<StickerPackResponse> = emptyList()
    private var job: Job? = null

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.stickers_title), onBack = { close() }) {
            iconButton(ru.spiritus.android.R.drawable.ic_plus, string(R.string.stickers_create), { it.text }) { create() }
        }
        vbox { pad(16.dp, 4.dp, 16.dp, 8.dp); search = add(textField(context, string(R.string.stickers_search_hint)), MATCH, 48.dp) }
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list = context.vbox { insetsPadding(bottom = true) }
        scroll.addView(list)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) { job?.cancel(); job = launch { delay(300); load() } }
        })
    }

    override fun onShown() {
        launch { load() }
        vm.stickerPacksChanged.watch { load() }
    }

    private suspend fun load() {
        val q = search.text.toString().trim()
        runCatching { mine = vm.api.myStickerPacks("STICKER") }
        runCatching { catalog = vm.api.stickerPacksCatalog(q.ifBlank { null }, "STICKER") }.onFailure { app.toast(apiErrorText(context, it)) }
        render(q)
    }

    private fun render(q: String) {
        val self = vm.selfUser.value?.id
        list.removeAllViews()
        val my = mine.filter { q.isBlank() || it.title.contains(q, ignoreCase = true) }
        list.text(string(R.string.stickers_my), Type.Section, MATCH) { color { it.link }; pad(20.dp, 12.dp, 20.dp, 6.dp) }
        if (my.isEmpty()) list.text(string(R.string.stickers_empty_mine), Type.Preview, MATCH) { color { it.muted }; pad(20.dp, 4.dp, 20.dp, 8.dp) }
        list.reorderablePacks(scope, vm, "STICKER", my, self, draggable = q.isBlank(), onOpen = { open(Dest.StickerPack(it.id)) }, onError = { app.toast(apiErrorText(context, it)) })
        if (my.size > 1 && q.isBlank()) list.text(string(R.string.packs_reorder_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(20.dp, 2.dp, 20.dp, 8.dp) }
        val others = catalog.filter { c -> my.none { it.id == c.id } }
        if (others.isNotEmpty()) {
            list.text(string(R.string.stickers_catalog), Type.Section, MATCH) { color { it.link }; pad(20.dp, 16.dp, 20.dp, 6.dp) }
            for (p in others) list.packRow(scope, vm, p, self) { open(Dest.StickerPack(p.id)) }
        }
        Theme.apply(list)
    }

    private fun create() {
        lateinit var name: EditText
        lateinit var desc: EditText
        var public = false
        app.overlays.show(Dialog(context, string(R.string.stickers_create), body = {
            name = add(textField(context, string(R.string.stickers_pack_name)), MATCH, 48.dp)
            desc = add(textField(context, string(R.string.stickers_pack_desc)), MATCH, 48.dp) { margins(top = 8.dp) }
            switchRow(string(R.string.stickers_public), checked = false) { public = it }
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                val t = name.text.toString().trim()
                if (t.isNotEmpty()) launch {
                    runCatching { vm.api.createStickerPack(t, desc.text.toString().trim().ifBlank { null }, public) }
                        .onSuccess { vm.notifyStickerPacksChanged(); open(Dest.StickerPack(it.id)) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
                t.isNotEmpty()
            },
        )))
    }
}

/** Пак стикеров: владельцу — правка, удаление, «Добавить стикер» (редактор, #13); остальным — установить/убрать. */
class StickerPackScreen(private val packId: String) : AppScreen() {
    override val dest: Dest get() = Dest.StickerPack(packId)
    private var pack: StickerPackResponse? = null
    private var stickers: List<StickerResponse> = emptyList()
    private lateinit var body: LinearLayout
    private lateinit var title: android.widget.TextView

    override fun build(): View = context.vbox {
        bg { it.bg }
        title = topBar("", onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        body = context.vbox { pad(16.dp, 8.dp, 16.dp, 24.dp); insetsPadding(bottom = true) }
        scroll.addView(body)
        body.addView(context.progress(), LinearLayout.LayoutParams(36.dp, 36.dp).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    override fun onShown() {
        launch { load() }
        vm.stickerPacksChanged.watch { load() }
    }

    private suspend fun load() {
        runCatching { vm.api.stickerPackDetail(packId) }.onSuccess { d -> pack = d.pack; stickers = d.stickers.sortedBy { it.sortOrder ?: 0 }; render() }
            .onFailure { body.removeAllViews(); body.addView(context.emptyState(apiErrorText(context, it))); Theme.apply(body) }
    }

    private fun render() {
        val p = pack ?: return
        val owner = p.ownerId == vm.selfUser.value?.id
        title.text = p.title
        body.removeAllViews()
        p.description?.takeIf { it.isNotBlank() }?.let { body.text(it, Type.Preview, MATCH) { color { it.muted }; margins(bottom = 8.dp) } }
        body.text(string(R.string.stickers_count, stickers.size), Type.Subtitle, MATCH) { color { it.muted }; margins(bottom = 12.dp) }
        if (stickers.isEmpty()) body.text(string(R.string.stickers_no_stickers), Type.Preview, MATCH) { color { it.muted } }
        body.addView(stickerGrid(context, scope, vm, packId, stickers, if (owner && p.kind == "EMOJI") { s -> editEmoji(s) } else null, if (owner) { s -> deleteSticker(s) } else null))
        val actions = context.vbox { margins(top = 16.dp) }
        body.addView(actions)
        if (owner) {
            actions.button(string(R.string.stickers_add)) { open(Dest.StickerEditor(packId)) }
            actions.button(string(R.string.stickers_edit), filled = false) { edit(p) }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp }
            actions.button(string(R.string.common_delete), filled = false) {
                app.overlays.confirm(context, string(R.string.common_delete), string(R.string.stickers_delete_pack_confirm), string(R.string.common_delete), danger = true) {
                    launch { runCatching { vm.api.deleteStickerPack(packId) }.onSuccess { vm.notifyStickerPacksChanged(); close() }.onFailure { app.toast(apiErrorText(context, it)) } }
                }
            }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp }
        } else {
            actions.button(string(if (p.installedByMe) R.string.stickers_uninstall else R.string.stickers_install), filled = !p.installedByMe) {
                launch {
                    runCatching { if (p.installedByMe) vm.api.uninstallStickerPack(packId) else vm.api.installStickerPack(packId) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                    vm.notifyStickerPacksChanged()
                }
            }
        }
        Theme.apply(body)
    }

    /** #481: правка имени/эмодзи/слов смайлика (PATCH); ошибка имени — у поля. */
    private fun editEmoji(s: StickerResponse) {
        val form = EmojiMetaForm(context, app.overlays, s.name.orEmpty(), s.emojis.ifEmpty { listOfNotNull(s.emoji) }, s.keywords)
        lateinit var dialog: Dialog
        dialog = Dialog(context, string(R.string.emoji_meta_edit), body = { addView(form.view) }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                if (form.validate()) launch {
                    runCatching { vm.api.updateSticker(packId, s.id, form.name, form.emojis, form.keywords) }
                        .onSuccess { vm.notifyStickerPacksChanged(); dialog.dismiss() }
                        .onFailure { e ->
                            val msg = apiErrorText(context, e)
                            if (msg.startsWith("name") || msg.contains("sticker name")) form.setNameError(msg) else app.toast(msg)
                        }
                }
                false
            },
        ))
        app.overlays.show(dialog)
    }

    private fun deleteSticker(s: StickerResponse) {
        app.overlays.confirm(context, string(R.string.common_delete), string(R.string.stickers_delete_sticker_confirm), string(R.string.common_delete), danger = true) {
            launch { runCatching { vm.api.deleteSticker(packId, s.id) }.onFailure { app.toast(apiErrorText(context, it)) }; vm.notifyStickerPacksChanged() }
        }
    }

    private fun edit(p: StickerPackResponse) {
        lateinit var name: EditText
        lateinit var desc: EditText
        var public = p.isPublic
        app.overlays.show(Dialog(context, string(R.string.stickers_edit), body = {
            name = add(textField(context, string(R.string.stickers_pack_name)), MATCH, 48.dp) { setText(p.title) }
            desc = add(textField(context, string(R.string.stickers_pack_desc)), MATCH, 48.dp) { setText(p.description.orEmpty()); margins(top = 8.dp) }
            switchRow(string(R.string.stickers_public), checked = p.isPublic) { public = it }
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                launch {
                    runCatching { vm.api.updateStickerPack(packId, name.text.toString().trim().ifBlank { null }, desc.text.toString().trim(), null, public) }
                        .onSuccess { vm.notifyStickerPacksChanged() }.onFailure { app.toast(apiErrorText(context, it)) }
                }
                true
            },
        )))
    }
}

/** Окно пака поверх чата (#170): тап по стикеру отправляет; «Установить» / «Открыть пак». */
fun showStickerPackSheet(context: Context, overlays: OverlayHost, vm: MainViewModel, scope: CoroutineScope, packId: String, onSend: ((String) -> Unit)?, onOpenFull: () -> Unit) {
    scope.launch {
        val d = runCatching { vm.api.stickerPackDetail(packId) }.getOrElse { return@launch }
        val p = d.pack
        lateinit var sheet: Sheet
        sheet = object : Sheet(context, p.title) {
            override fun buildBody(column: LinearLayout) {
                column.addView(stickerGrid(context, scope, vm, packId, d.stickers.sortedBy { it.sortOrder ?: 0 },
                    onSend?.let { send -> { s: StickerResponse -> sheet.dismiss(); send(s.id) } }, null), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(16.dp, 0, 16.dp, 8.dp) })
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16.dp, 8.dp, 16.dp, 0) }
                if (p.ownerId != vm.selfUser.value?.id && !p.installedByMe) row.button(context.getString(R.string.stickers_install)) {
                    scope.launch { runCatching { vm.api.installStickerPack(packId) }; vm.notifyStickerPacksChanged(); sheet.dismiss() }
                }.also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f).apply { marginEnd = 8.dp } }
                row.button(context.getString(R.string.sticker_pack_open), filled = false) { sheet.dismiss(); onOpenFull() }
                    .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
                column.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        overlays.show(sheet)
    }
}

