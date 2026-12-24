package ru.spiritus.android.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.R
import ru.spiritus.android.core.encodeQr
import ru.spiritus.android.core.inviteUrl
import ru.spiritus.android.data.InviteLinkResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatDateOnly
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.layoutGravity
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.parseInstant
import ru.spiritus.android.ui.widgets.topBar
import java.time.Instant

/** #30: «Ссылки-приглашения» чата (владелец): список, создание (срок, лимит), копирование, QR, отзыв. */
class InviteLinksScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.InviteLinks(chatId)
    private lateinit var list: LinearLayout
    private var links: List<InviteLinkResponse> = emptyList()

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.invite_links_title), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scroll.addView(context.vbox {
            pad(12.dp, 12.dp, 12.dp, 24.dp)
            insetsPadding(bottom = true)
            button(string(R.string.invite_links_create)) { startCreate() }
            list = vbox(MATCH, WRAP) { margins(top = 12.dp) }
        })
    }

    override fun onShown() { reload() }

    private fun reload() {
        launch {
            runCatching { vm.api.inviteLinks(chatId) }
                .onSuccess { links = it; render() }
                .onFailure { app.toast(apiErrorText(context, it)) }
        }
    }

    private fun urlOf(l: InviteLinkResponse) = inviteUrl(vm.api.apiBase(), l.token)

    private fun render() {
        list.removeAllViews()
        if (links.isEmpty()) {
            list.text(string(R.string.invite_links_empty), Type.Body, MATCH) { gravity = Gravity.CENTER; color { it.muted }; pad(0, 24.dp, 0, 0) }
        }
        val now = Instant.now()
        for (l in links) list.vbox(MATCH, WRAP) {
            pad(16.dp, 10.dp, 16.dp, 10.dp)
            margins(bottom = 8.dp)
            themed { p -> background = ru.spiritus.android.ui.kit.roundRect(p.bg, 16f.dp) }
            text(urlOf(l), Type.Body) { singleLine() }
            val exp = parseInstant(l.expiresAt)
            val status = when {
                l.revoked -> string(R.string.invite_links_revoked)
                exp != null && exp.isBefore(now) -> string(R.string.invite_links_expired)
                else -> null
            }
            val parts = mutableListOf<String>()
            parts += if (l.usageLimit != null) string(R.string.invite_links_usage_limit, l.usageCount, l.usageLimit) else string(R.string.invite_links_usage, l.usageCount)
            if (exp != null) parts += string(R.string.invite_links_until, formatDateOnly(l.expiresAt!!, localeOf(context)))
            if (status != null) parts += status
            text(parts.joinToString(" · "), Type.Subtitle) { color { it.muted }; margins(top = 2.dp) }
            clickable(16f.dp) { linkMenu(l) }
        }
        Theme.apply(list)
    }

    private fun linkMenu(l: InviteLinkResponse) {
        val url = urlOf(l)
        val items = mutableListOf(
            MenuItem(string(R.string.invite_links_copy), R.drawable.ic_copy) {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, url))
                app.toast(string(R.string.invite_links_copied))
            },
            MenuItem(string(R.string.invite_links_share), R.drawable.ic_share) {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                }, null))
            },
            MenuItem(string(R.string.invite_links_qr), R.drawable.ic_qr) { showQr(url) },
        )
        if (!l.revoked) items += MenuItem(string(R.string.invite_links_revoke), R.drawable.ic_trash, danger = true) {
            app.overlays.confirm(context, string(R.string.invite_links_revoke), string(R.string.invite_links_revoke_confirm),
                string(R.string.invite_links_revoke), danger = true) {
                launch {
                    runCatching { vm.api.revokeInviteLink(chatId, l.id) }
                        .onSuccess { reload() }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
            }
        }
        app.overlays.show(Sheet(context, null, items))
    }

    private fun showQr(url: String) {
        val bmp = runCatching { encodeQr(url, 640) }.getOrNull() ?: return
        app.overlays.show(Dialog(context, string(R.string.invite_links_qr), url, body = {
            add(ImageView(context).apply { setImageBitmap(bmp); setBackgroundColor(0xFFFFFFFF.toInt()); setPadding(12.dp, 12.dp, 12.dp, 12.dp) }, 260.dp, 260.dp) {
                layoutGravity = Gravity.CENTER_HORIZONTAL
            }
        }, buttons = listOf(string(R.string.common_close) to { true })))
    }

    /** Два шага: срок → лимит → создание. */
    private fun startCreate() {
        val expLabels = listOf(R.string.invite_links_exp_1h, R.string.invite_links_exp_1d, R.string.invite_links_exp_7d, R.string.invite_links_exp_none).map { string(it) }
        val expSeconds = listOf(3600L, 86400L, 7 * 86400L, null)
        app.overlays.choose(context, string(R.string.invite_links_expiry_title), expLabels, 1) { ei ->
            val limits = listOf(null, 1, 10, 100)
            val limitLabels = limits.map { it?.let { n -> string(R.string.invite_links_limit_n, n) } ?: string(R.string.invite_links_limit_none) }
            app.overlays.choose(context, string(R.string.invite_links_limit_title), limitLabels, 0) { li ->
                val expiresAt = expSeconds[ei]?.let { Instant.now().plusSeconds(it).toString() }
                launch {
                    runCatching { vm.api.createInviteLink(chatId, expiresAt, limits[li]) }
                        .onSuccess { reload() }
                        .onFailure { app.toast(apiErrorText(context, it)) }
                }
            }
        }
    }
}
