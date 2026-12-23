package ru.spiritus.android.ui.newchat

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.R
import ru.spiritus.android.data.CreateChatRequest
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.AvatarView
import ru.spiritus.android.ui.widgets.topBar

/** Человек в списке «Люди»: id, имя, ник, аватарка, подпись (в сети / был …). */
data class PersonRow(val id: String, val name: String, val username: String, val avatar: String?, val version: String?, val sub: String)

/**
 * «Новый чат» по макету #253 (§2.6, на планшете — окно §2.14): поиск людей, «Новая группа»,
 * «Новый канал», раздел «Люди» — собеседники из личных чатов, при вводе — результаты поиска.
 * Тап по человеку открывает чат с ним (создание DIRECT идемпотентно).
 */
class NewChatScreen : AppScreen() {
    override val dest: Dest get() = Dest.NewChat
    private lateinit var field: EditText
    private lateinit var listView: RecyclerView
    private lateinit var empty: android.widget.FrameLayout
    private val adapter = PeopleAdapter { openPerson(it) }
    private var known: List<PersonRow> = emptyList()
    private var searchJob: Job? = null

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.new_chat_title), onBack = { close() })
        vbox {
            pad(16.dp, 4.dp, 16.dp, 8.dp)
            field = add(textField(context, string(R.string.redesign_search_people)), MATCH, 48.dp)
        }
        actionRow(this, R.drawable.ic_group, string(R.string.new_chat_group)) { open(Dest.CreateGroup) }
        actionRow(this, R.drawable.ic_channel, string(R.string.new_chat_channel)) { open(Dest.CreateChannel) }
        // Толстая полоса-разделитель 8 dp и заголовок «Люди».
        add(View(context), MATCH, 8.dp) { bg { it.surf } }
        text(string(R.string.redesign_people), Type.Section, MATCH) { color { it.link }; pad(20.dp, 12.dp, 20.dp, 6.dp) }
        frame(MATCH, 0) {
            weight = 1f
            listView = RecyclerView(context).apply {
                layoutManager = LinearLayoutManager(context)
                adapter = this@NewChatScreen.adapter
                clipToPadding = false
                insetsPadding(bottom = true)
            }
            addView(listView, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
            empty = frame(MATCH, MATCH) { visibility = View.GONE }
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable) = search(e.toString())
        })
    }

    override fun onShown() {
        if (known.isEmpty()) launch {
            val self = vm.selfUser.value?.id
            val locale = localeOf(context)
            known = vm.repo.cachedChats().filter { it.type == "DIRECT" }.mapNotNull { c ->
                c.otherParticipant(self)?.let { p ->
                    PersonRow(p.userId, p.displayName, p.username, p.avatarUrl, p.updatedAt, presence(p.username, p.online, p.lastSeenAt, locale))
                }
            }.distinctBy { it.id }
            if (field.text.isNullOrBlank()) show(known, string(R.string.search_users_empty))
        }
    }

    private fun presence(username: String, online: Boolean, lastSeen: String?, locale: java.util.Locale): String {
        val status = when {
            online -> string(R.string.presence_online)
            lastSeen != null -> formatChatListTime(lastSeen, locale).takeIf { it.isNotBlank() }?.let { string(R.string.presence_last_seen, it) }
            else -> null
        }
        return "@$username" + (status?.let { " · $it" } ?: "")
    }

    private fun search(raw: String) {
        searchJob?.cancel()
        val q = raw.trim().removePrefix("@")
        if (q.isBlank()) { show(known, string(R.string.search_users_empty)); return }
        searchJob = launch {
            delay(300)
            try {
                val locale = localeOf(context)
                val users = vm.api.searchUsers(q).filter { it.id != vm.selfUser.value?.id }
                show(users.map { it.toRow(locale) }, string(R.string.search_users_no_results))
            } catch (e: Exception) {
                show(emptyList(), apiErrorText(context, e))
            }
        }
    }

    private fun UserResponse.toRow(locale: java.util.Locale) = PersonRow(id, displayName, username, avatarUrl, updatedAt, presence(username, online, lastSeenAt, locale))

    private fun show(rows: List<PersonRow>, emptyText: String) {
        adapter.vmUrl = { it?.let { u -> vm.api.absoluteUrl(u) } }
        adapter.scope = scope
        adapter.submit(rows)
        empty.removeAllViews()
        empty.visible = rows.isEmpty()
        if (rows.isEmpty()) empty.addView(context.emptyState(emptyText))
        ru.spiritus.android.ui.kit.Theme.apply(empty)
    }

    private fun openPerson(p: PersonRow) {
        launch {
            try {
                val chat = vm.api.createChat(CreateChatRequest(type = "DIRECT", participantIds = listOf(p.id)))
                app.replaceRoot(Dest.Chat(chat.id))
            } catch (e: Exception) {
                app.toast(apiErrorText(context, e))
            }
        }
    }

    /** Строка «Новая группа» / «Новый канал»: круг 40 dp soft с иконкой акцентом, 16/600. */
    private fun actionRow(parent: LinearLayout, icon: Int, label: String, onClick: () -> Unit) = parent.hbox {
        minimumHeight = 60.dp
        pad(20.dp, 0, 20.dp, 0)
        frame(40.dp, 40.dp) {
            themed { p -> background = oval(p.soft) }
            icon(icon, 22.dp, { it.link }) { (layoutParams as android.widget.FrameLayout.LayoutParams).gravity = android.view.Gravity.CENTER }
        }
        text(label, Type.RowTitle) { margins(start = 16.dp) }
        clickable { onClick() }
    }
}

/** Список людей: аватар 48, имя 16/600, ник и статус 14 muted (макет §2.6). */
class PeopleAdapter(private val onClick: (PersonRow) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows: List<PersonRow> = emptyList()
    var vmUrl: (String?) -> String? = { it }
    var scope: kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.MainScope()

    fun submit(list: List<PersonRow>) { rows = list; notifyDataSetChanged() }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        val avatar = AvatarView(ctx, 48.dp)
        lateinit var name: android.widget.TextView
        lateinit var sub: android.widget.TextView
        val row = ctx.hbox {
            minimumHeight = 68.dp
            pad(16.dp, 0, 16.dp, 0)
            add(avatar, 48.dp, 48.dp)
            vbox(0, WRAP) {
                weight = 1f
                margins(start = 12.dp)
                name = text(null, Type.RowTitle) { singleLine() }
                sub = text(null, Type.Preview) { singleLine(); color { it.muted }; margins(top = 2.dp) }
            }
            layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        }
        return object : RecyclerView.ViewHolder(row) {}.also { it.itemView.tag = Triple(avatar, name, sub) }
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val r = rows[position]
        @Suppress("UNCHECKED_CAST")
        val t = h.itemView.tag as Triple<AvatarView, android.widget.TextView, android.widget.TextView>
        val (avatar, name, sub) = t
        avatar.set(r.name, r.id, Images.versioned(vmUrl(r.avatar), r.version), scope)
        name.text = r.name
        sub.text = r.sub
        h.itemView.clickable { onClick(r) }
    }
}
