package ru.spiritus.android.ui.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.nowplaying.NowPlayingApps
import ru.spiritus.android.nowplaying.nowPlayingApps
import ru.spiritus.android.nowplaying.nowPlayingSeen
import ru.spiritus.android.nowplaying.setNowPlayingApps
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.settingsGroup

/**
 * #741: «Сейчас слушаю» — приложения, из которых берётся статус. Установленные из известных списков
 * (музыка / прочее), браузеры, MediaBrowserService-приложения и те, у кого замечена медиасессия.
 * Отметка сохраняется сразу; сервис пересчитывает статус по подписке на настройку.
 */
class NowPlayingAppsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.NowPlayingApps
    override val titleRes: Int get() = R.string.now_playing_apps_title

    private class Item(val pkg: String, val label: String, val icon: Drawable?)

    private var music: List<Item> = emptyList()
    private var other: List<Item> = emptyList()
    private var overrides: Set<String> = emptySet()
    private var loaded = false

    private val container get() = (context.applicationContext as SpiritusApp).container

    override fun onShown() {
        launch {
            val seen = container.nowPlayingSeen().first()
            val (m, o) = withContext(Dispatchers.IO) { load(seen) }
            music = m; other = o; loaded = true
            overrides = container.nowPlayingApps().first()
            rebuild()
        }
    }

    private fun load(seen: Set<String>): Pair<List<Item>, List<Item>> {
        val pm = context.packageManager
        fun item(pkg: String): Item? = runCatching {
            val ai = pm.getApplicationInfo(pkg, 0)
            Item(pkg, pm.getApplicationLabel(ai).toString(), runCatching { pm.getApplicationIcon(ai) }.getOrNull())
        }.getOrNull()

        val musicItems = NowPlayingApps.KNOWN_MUSIC.mapNotNull { item(it) }
        val musicPkgs = musicItems.map { it.pkg }.toSet()
        val candidates = LinkedHashSet<String>()
        candidates += NowPlayingApps.KNOWN_OTHER
        // Браузеры и приложения с MediaBrowserService (видны благодаря <queries> в манифесте).
        runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_ALL)
                .forEach { candidates += it.activityInfo.packageName }
        }
        runCatching {
            pm.queryIntentServices(Intent("android.media.browse.MediaBrowserService"), 0).forEach { candidates += it.serviceInfo.packageName }
        }
        candidates += seen
        candidates -= context.packageName
        candidates -= musicPkgs
        // Замеченные по сессии, но невидимые для PackageManager (нет в <queries>) — показываем по имени пакета.
        val otherItems = candidates.mapNotNull { item(it) ?: if (it in seen) Item(it, it, null) else null }.sortedBy { it.label.lowercase() }
        return musicItems.sortedBy { it.label.lowercase() } to otherItems
    }

    override fun content(col: LinearLayout) {
        if (!loaded) return
        if (music.isNotEmpty()) col.settingsGroup(string(R.string.now_playing_apps_music)) { music.forEach { appRow(it) } }
        if (other.isNotEmpty()) col.settingsGroup(string(R.string.now_playing_apps_other)) { other.forEach { appRow(it) } }
        if (music.isEmpty() && other.isEmpty()) col.text(string(R.string.now_playing_apps_empty), Type.Subtitle) { color { it.muted }; pad(18.dp, 12.dp, 18.dp, 12.dp) }
    }

    private fun LinearLayout.appRow(item: Item) {
        hbox {
            minimumHeight = 52.dp
            pad(18.dp, 4.dp, 12.dp, 4.dp)
            add(ImageView(context), 32.dp, 32.dp) { setImageDrawable(item.icon) }
            text(item.label, Type.Body) { weight = 1f; margins(start = 16.dp); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            val box = add(CheckBox(context), WRAP, WRAP) {
                isChecked = NowPlayingApps.isSelected(item.pkg, overrides)
                themed { p -> buttonTintList = ColorStateList.valueOf(p.accent) }
                isClickable = false
                isFocusable = false
            }
            clickable { toggle(item.pkg, !box.isChecked); box.isChecked = !box.isChecked }
        }
    }

    private fun toggle(pkg: String, selected: Boolean) {
        overrides = NowPlayingApps.toggle(overrides, pkg, selected)
        val next = overrides
        launch { container.setNowPlayingApps(next) }
    }
}
