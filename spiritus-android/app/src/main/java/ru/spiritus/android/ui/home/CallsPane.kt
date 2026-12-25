package ru.spiritus.android.ui.home

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.R
import ru.spiritus.android.data.CallResponse
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.CallKind
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.callKind
import ru.spiritus.android.ui.formatCallDuration
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.mergeCallPages
import ru.spiritus.android.ui.shouldLoadMoreCalls
import ru.spiritus.android.ui.widgets.AvatarView

/**
 * #471: вкладка «Звонки» — история (GET /api/calls, курсорная пагинация). Строка: собеседник, направление
 * (пропущенные — красным), голос/видео, время и длительность. Тап — перезвонить, аватар — профиль.
 */
class CallsPane(private val owner: AppScreen, private val tablet: Boolean, private val withTitle: Boolean = true) {
    private val ctx = owner.context
    private val vm = owner.vm
    private var items: List<CallResponse> = emptyList()
    private var cursor: String? = null
    private var loading = false
    private var loadedOnce = false
    private var error: String? = null
    private lateinit var list: LinearLayout

    private val scroll = ScrollView(ctx).apply {
        isFillViewport = true
        setOnScrollChangeListener { v, _, y, _, _ ->
            val content = (v as ScrollView).getChildAt(0) ?: return@setOnScrollChangeListener
            if (shouldLoadMoreCalls(cursor != null, loading, error != null, y, v.height, content.height, 300.dp)) load(false)
        }
    }

    /** #525: первая страница короче экрана — скролла нет, поэтому догружаем сами, пока экран не заполнится или страницы не кончатся. */
    private fun fillScreen() {
        scroll.post {
            val content = scroll.getChildAt(0) ?: return@post
            if (shouldLoadMoreCalls(cursor != null, loading, error != null, scroll.scrollY, scroll.height, content.height, 0)) load(false)
        }
    }

    val view: View = ctx.vbox {
        bg { it.surf }
        if (withTitle) {
            insetsPadding(top = true)
            text(ctx.getString(R.string.calls_title), Type.Screen) { pad(20.dp, 16.dp, 20.dp, 8.dp) }
        }
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        list = ctx.vbox { pad(0, 0, 0, 24.dp) }
        scroll.addView(list)
    }

    /** Первый показ и каждый возврат на вкладку — свежая первая страница. */
    fun bind() = load(true)

    private fun load(reset: Boolean) {
        if (loading) return
        loading = true
        error = null
        if (reset) cursor = null
        render()
        owner.launch {
            runCatching { vm.api.callHistory(if (reset) null else cursor) }
                .onSuccess { p ->
                    items = if (reset) p.items else mergeCallPages(items, p.items)
                    // Пустая страница с курсором — защита от бесконечной догрузки.
                    cursor = if (p.items.isEmpty()) null else p.nextCursor
                }
                .onFailure { error = apiErrorText(ctx, it) }
            loading = false
            loadedOnce = true
            render()
            fillScreen()
        }
    }

    private fun render() {
        list.removeAllViews()
        if (items.isEmpty()) {
            when {
                loading -> list.add(ctx.progress(), WRAP, WRAP) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(top = 48.dp) }
                error != null -> list.addView(ctx.emptyState(error!!, ctx.getString(R.string.calls_retry)) { load(true) }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 48.dp })
                loadedOnce -> list.addView(ctx.emptyState(ctx.getString(R.string.calls_empty)), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 48.dp })
            }
            Theme.apply(list)
            return
        }
        items.forEach { row(it) }
        if (loading) list.add(ctx.progress(), WRAP, WRAP) { (layoutParams as LinearLayout.LayoutParams).gravity = Gravity.CENTER_HORIZONTAL; margins(top = 12.dp) }
        error?.let { e ->
            list.text(e, Type.Subtitle) { color { it.muted }; pad(20.dp, 12.dp, 20.dp, 4.dp) }
            list.text(ctx.getString(R.string.calls_retry), Type.Body) { color { it.accent }; pad(20.dp, 8.dp, 20.dp, 8.dp); clickable { load(false) } }
        }
        Theme.apply(list)
    }

    private fun row(c: CallResponse) {
        val kind = callKind(c)
        val peer = c.peer
        val name = peer?.displayName ?: ctx.getString(R.string.call_title_fallback)
        ctx.hbox {
            gravity = Gravity.CENTER_VERTICAL
            pad(16.dp, 8.dp, 16.dp, 8.dp)
            minimumHeight = 68.dp
            val av = AvatarView(ctx, 48.dp)
            addView(av, LinearLayout.LayoutParams(48.dp, 48.dp))
            av.set(name, peer?.id ?: c.peerUserId, Images.versioned(peer?.avatarUrl?.let { vm.api.absoluteUrl(it) }, peer?.updatedAt), owner.scope)
            av.contentDescription = name
            av.clickable(24f.dp) { owner.open(Dest.UserProfile(c.peerUserId)) }
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 14.dp)
                text(name, Type.Body) { singleLine(); if (kind == CallKind.MISSED) color { it.danger } }
                hbox {
                    gravity = Gravity.CENTER_VERTICAL
                    val arrow = when (kind) { CallKind.OUTGOING -> "↗"; CallKind.INCOMING -> "↙"; CallKind.MISSED -> "↙" }
                    val label = when (kind) {
                        CallKind.OUTGOING -> R.string.calls_outgoing
                        CallKind.INCOMING -> R.string.calls_incoming
                        CallKind.MISSED -> R.string.calls_missed
                    }
                    val parts = ArrayList<String>()
                    parts += ctx.getString(label)
                    if (c.video) parts += ctx.getString(R.string.calls_video)
                    if (c.durationSec > 0) parts += formatCallDuration(c.durationSec)
                    text("$arrow ${parts.joinToString(" · ")} · ${formatChatListTime(c.createdAt, localeOf(ctx))}", Type.Subtitle) {
                        singleLine()
                        if (kind == CallKind.MISSED) color { it.danger } else color { it.muted }
                    }
                }
            }
            icon(if (c.video) R.drawable.ic_video else R.drawable.ic_call, 24.dp, { it.accent }) {
                contentDescription = ctx.getString(R.string.calls_redial)
            }
            clickable { redial(c, name) }
        }.also { list.addView(it, LinearLayout.LayoutParams(MATCH, WRAP)) }
    }

    /** Перезвонить тем же видом (#598); RECORD_AUDIO и, для видео, CAMERA — в момент нажатия; без камеры — голосом. */
    private fun redial(c: CallResponse, name: String) {
        val calls = (ctx.applicationContext as ru.spiritus.android.SpiritusApp).container.calls
        if (calls.isBusy()) { owner.open(Dest.Call); return }
        val mic = android.Manifest.permission.RECORD_AUDIO
        val cam = android.Manifest.permission.CAMERA
        owner.app.requestPermissions(arrayOf(mic), R.string.perm_mic_denied, { AppPermissions.has(ctx, mic) }) { ok ->
            if (!ok) return@requestPermissions
            val photo = Images.versioned(c.peer?.avatarUrl?.let { vm.api.absoluteUrl(it) }, c.peer?.updatedAt)
            fun go(withVideo: Boolean) {
                calls.startOutgoing(c.chatId, c.peerUserId, name, photo, withVideo)
                owner.open(Dest.Call)
            }
            if (!c.video || AppPermissions.has(ctx, cam)) { go(c.video); return@requestPermissions }
            owner.app.requestPermissions(arrayOf(cam), R.string.perm_camera_call_denied, { AppPermissions.has(ctx, cam) }) { camOk ->
                if (!camOk) owner.app.toast(ctx.getString(R.string.perm_camera_call_denied))
                go(camOk)
            }
        }
    }
}
