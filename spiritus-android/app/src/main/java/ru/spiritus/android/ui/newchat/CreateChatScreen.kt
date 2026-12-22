package ru.spiritus.android.ui.newchat

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.CreateChatRequest
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.topBar

fun roleLabel(role: String?): Int = when (role) {
    "OWNER" -> R.string.role_owner
    "ADMIN" -> R.string.role_admin
    "POSTER" -> R.string.role_poster
    "SUBSCRIBER" -> R.string.role_subscriber
    else -> R.string.role_member
}

/**
 * Новая группа / новый канал: название, участники из поиска; в канале у каждого роль
 * (подписчик / автор / админ). Группа требует хотя бы одного участника.
 */
class CreateChatScreen(private val channel: Boolean) : AppScreen() {
    override val dest: Dest get() = if (channel) Dest.CreateChannel else Dest.CreateGroup
    private lateinit var title: EditText
    private lateinit var query: EditText
    private lateinit var selectedBox: LinearLayout
    private lateinit var resultsBox: LinearLayout
    private lateinit var error: TextView
    private lateinit var create: TextView
    private val selected = ArrayList<UserResponse>()
    private val roles = HashMap<String, String>()
    private var results: List<UserResponse> = emptyList()
    private var job: Job? = null
    private var busy = false

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(if (channel) R.string.new_chat_channel else R.string.new_chat_group), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        scroll.addView(context.vbox {
            pad(16.dp, 8.dp, 16.dp, 24.dp)
            insetsPadding(bottom = true, ime = true)
            title = add(textField(context, string(if (channel) R.string.new_channel_title_hint else R.string.new_group_title_hint)), MATCH, 48.dp)
            text(string(R.string.chat_pick_participants), Type.Section, MATCH) { color { it.link }; margins(top = 20.dp, bottom = 8.dp) }
            selectedBox = vbox()
            query = add(textField(context, string(R.string.search_users_hint)), MATCH, 48.dp) { margins(top = 8.dp) }
            resultsBox = vbox { margins(top = 8.dp) }
            error = text(null, Type.Preview, MATCH) { color { it.danger }; visibility = View.GONE; margins(top = 12.dp) }
            create = button(string(R.string.create_chat_btn)) { create() }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 20.dp }
        })
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) = render()
        }
        title.addTextChangedListener(watcher)
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) = search(e.toString())
        })
        render()
    }

    private fun search(raw: String) {
        job?.cancel()
        val q = raw.trim().removePrefix("@")
        if (q.isBlank()) { results = emptyList(); render(); return }
        job = launch {
            delay(300)
            runCatching { vm.api.searchUsers(q) }.onSuccess { results = it.filter { u -> u.id != vm.selfUser.value?.id }; render() }
                .onFailure { showError(apiErrorText(context, it)) }
        }
    }

    private fun toggle(u: UserResponse) {
        if (selected.any { it.id == u.id }) selected.removeAll { it.id == u.id } else { selected += u; roles.putIfAbsent(u.id, "SUBSCRIBER") }
        render()
    }

    private fun render() {
        selectedBox.removeAllViews()
        for (u in selected) selectedBox.addView(userRow(u, checked = true, roles = channel))
        resultsBox.removeAllViews()
        for (u in results) resultsBox.addView(userRow(u, checked = selected.any { it.id == u.id }, roles = false))
        val can = title.text.isNotBlank() && (channel || selected.isNotEmpty()) && !busy
        create.isEnabled = can
        create.alpha = if (can) 1f else 0.5f
        Theme.apply(selectedBox); Theme.apply(resultsBox)
    }

    private fun userRow(u: UserResponse, checked: Boolean, roles: Boolean): View = context.vbox {
        hbox {
            minimumHeight = 56.dp
            val av = AvatarView(context, 40.dp)
            add(av, 40.dp, 40.dp)
            av.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
            vbox(0, WRAP) {
                weight = 1f; margins(start = 12.dp)
                text(u.displayName, Type.RowTitle) { singleLine() }
                text("@${u.username}", Type.Preview) { singleLine(); color { it.muted } }
            }
            if (checked) icon(R.drawable.ic_check, 22.dp, { it.accent })
            clickable(12f.dp) { toggle(u) }
        }
        if (roles) hbox {
            pad(52.dp, 0, 0, 8.dp)
            for (r in listOf("SUBSCRIBER", "POSTER", "ADMIN")) {
                val on = this@CreateChatScreen.roles[u.id] == r
                text(string(roleLabel(r)), Type.CaptionBold) {
                    pad(12.dp, 6.dp)
                    setTextColor(if (on) Theme.palette.link else Theme.palette.muted)
                    background = roundRect(if (on) Theme.palette.soft else 0, 14f.dp, Theme.palette.line, 1.dp)
                    margins(end = 6.dp)
                    clickable(14f.dp) { this@CreateChatScreen.roles[u.id] = r; render() }
                }
            }
        }
    }

    private fun showError(t: String?) { error.visible = t != null; error.text = t }

    private fun create() {
        if (busy) return
        busy = true
        render()
        launch {
            try {
                val req = if (channel) CreateChatRequest(
                    type = "CHANNEL", title = title.text.toString().trim(), allowComments = true,
                    participantIds = selected.filter { roles[it.id] == "ADMIN" }.map { it.id },
                    posterIds = selected.filter { roles[it.id] == "POSTER" }.map { it.id },
                    subscriberIds = selected.filter { roles[it.id] == "SUBSCRIBER" }.map { it.id },
                ) else CreateChatRequest(type = "GROUP", title = title.text.toString().trim(), participantIds = selected.map { it.id })
                val chat = vm.api.createChat(req)
                app.replaceRoot(Dest.Chat(chat.id))
            } catch (e: Exception) {
                showError(apiErrorText(context, e))
            } finally {
                busy = false
                if (!isDestroyed) render()
            }
        }
    }
}
