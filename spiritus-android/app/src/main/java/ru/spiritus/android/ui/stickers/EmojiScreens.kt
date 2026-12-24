package ru.spiritus.android.ui.stickers

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.switchRow
import ru.spiritus.android.ui.widgets.topBar

private const val KIND = "EMOJI"

/** «Смайлики» (из настроек и панели): мои и установленные паки смайликов, создание пака, вход в каталог. */
class EmojisScreen : AppScreen() {
    override val dest: Dest get() = Dest.Emojis
    private lateinit var list: LinearLayout
    private var mine: List<StickerPackResponse> = emptyList()

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.emoji_title), onBack = { close() }) {
            iconButton(R.drawable.ic_plus, string(R.string.emoji_create), { it.text }) { create() }
        }
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list = context.vbox { insetsPadding(bottom = true) }
        scroll.addView(list)
    }

    override fun onShown() {
        launch { load() }
        vm.stickerPacksChanged.watch { load() }
    }

    private suspend fun load() {
        runCatching { mine = vm.api.myStickerPacks(KIND) }.onFailure { app.toast(apiErrorText(context, it)) }
        render()
    }

    private fun render() {
        val self = vm.selfUser.value?.id
        list.removeAllViews()
        list.text(string(R.string.emoji_pack_title),Type.Section, MATCH) { color { it.link }; pad(20.dp, 12.dp, 20.dp, 6.dp) }
        if (mine.isEmpty()) list.text(string(R.string.emoji_my_empty), Type.Preview, MATCH) { color { it.muted }; pad(20.dp, 4.dp, 20.dp, 8.dp) }
        list.reorderablePacks(scope, vm, KIND, mine, self, draggable = true, onOpen = { open(Dest.StickerPack(it.id)) }, onError = { app.toast(apiErrorText(context, it)) })
        if (mine.size > 1) list.text(string(R.string.packs_reorder_hint), Type.Subtitle, MATCH) { color { it.muted }; pad(20.dp, 2.dp, 20.dp, 8.dp) }
        list.button(string(R.string.emoji_catalog_open), filled = false) { open(Dest.EmojiCatalog) }
            .also { (it.layoutParams as? LinearLayout.LayoutParams)?.apply { setMargins(16.dp, 16.dp, 16.dp, 8.dp) } }
        Theme.apply(list)
    }

    private fun create() {
        lateinit var name: EditText
        lateinit var desc: EditText
        var public = false
        app.overlays.show(Dialog(context, string(R.string.emoji_create), body = {
            name = add(textField(context, string(R.string.stickers_pack_name)), MATCH, 48.dp)
            desc = add(textField(context, string(R.string.stickers_pack_desc)), MATCH, 48.dp) { margins(top = 8.dp) }
            switchRow(string(R.string.stickers_public), checked = false) { public = it }
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_save) to {
                val t = name.text.toString().trim()
                if (t.isNotEmpty()) launch {
                    runCatching { vm.api.createStickerPack(t, desc.text.toString().trim().ifBlank { null }, public, KIND) }
                        .onSuccess { vm.notifyStickerPacksChanged(); open(Dest.StickerPack(it.id)) }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
                t.isNotEmpty()
            },
        )))
    }
}

/** Публичные паки смайликов: поиск, превью, установка (через экран пака). */
class EmojiCatalogScreen : AppScreen() {
    override val dest: Dest get() = Dest.EmojiCatalog
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var job: Job? = null

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.emoji_catalog_open), onBack = { close() })
        vbox { pad(16.dp, 4.dp, 16.dp, 8.dp); search = add(textField(context, string(R.string.emoji_search_hint)), MATCH, 48.dp) }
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
        val packs = runCatching { vm.api.stickerPacksCatalog(q.ifBlank { null }, KIND) }
            .onFailure { app.toast(apiErrorText(context, it)) }.getOrDefault(emptyList())
        val self = vm.selfUser.value?.id
        list.removeAllViews()
        if (packs.isEmpty()) list.text(string(R.string.emoji_catalog_empty), Type.Preview, MATCH) { color { it.muted }; pad(20.dp, 12.dp, 20.dp, 8.dp) }
        for (p in packs) list.packRow(scope, vm, p, self) { open(Dest.StickerPack(p.id)) }
        Theme.apply(list)
    }
}
