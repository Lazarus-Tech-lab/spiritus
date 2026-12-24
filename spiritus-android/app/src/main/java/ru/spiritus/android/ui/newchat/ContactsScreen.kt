package ru.spiritus.android.ui.newchat

import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.localeOf
import ru.spiritus.android.ui.widgets.topBar

/** #466: «Контакты» — список добавленных контактов с пагинацией; тап открывает профиль. */
class ContactsScreen : AppScreen() {
    override val dest: Dest get() = Dest.Contacts
    private lateinit var listView: RecyclerView
    private lateinit var empty: android.widget.FrameLayout
    private val adapter = PeopleAdapter { open(Dest.UserProfile(it.id)) }
    private val rows = ArrayList<PersonRow>()
    private var cursor: String? = null
    private var loading = false
    private var done = false

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.contacts_title), onBack = { close() })
        frame(MATCH, 0) {
            weight = 1f
            listView = RecyclerView(context).apply {
                val lm = LinearLayoutManager(context)
                layoutManager = lm
                adapter = this@ContactsScreen.adapter
                clipToPadding = false
                insetsPadding(bottom = true)
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                        if (lm.findLastVisibleItemPosition() >= rows.size - 5) loadMore()
                    }
                })
            }
            addView(listView, android.widget.FrameLayout.LayoutParams(MATCH, MATCH))
            empty = frame(MATCH, MATCH) { visibility = View.GONE }
        }
    }

    private var started = false
    override fun onShown() {
        // Повторный показ (возврат из чата/профиля) — перечитываем список с начала: состав мог измениться.
        if (started) {
            if (loading) return
            rows.clear(); cursor = null; done = false
        }
        started = true
        loadMore()
    }

    private fun loadMore() {
        if (loading || done) return
        loading = true
        launch {
            try {
                val page = vm.api.contacts(cursor, 50)
                val locale = localeOf(context)
                rows += page.items.map { u ->
                    val status = when {
                        u.online -> string(R.string.presence_online)
                        u.lastSeenAt != null -> formatChatListTime(u.lastSeenAt, locale).takeIf { it.isNotBlank() }?.let { string(R.string.presence_last_seen, it) }
                        else -> null
                    }
                    PersonRow(u.id, u.displayName, u.username, u.avatarUrl, u.updatedAt, "@${u.username}" + (status?.let { " · $it" } ?: ""))
                }
                cursor = page.nextCursor
                if (cursor == null) done = true
                adapter.vmUrl = { it?.let { u -> vm.api.absoluteUrl(u) } }
                adapter.scope = scope
                adapter.submit(rows.toList())
                empty.removeAllViews()
                empty.visible = rows.isEmpty()
                if (rows.isEmpty()) empty.addView(context.emptyState(string(R.string.contacts_empty)))
                ru.spiritus.android.ui.kit.Theme.apply(empty)
            } catch (e: Exception) {
                done = true
                app.toast(apiErrorText(context, e))
            } finally {
                loading = false
            }
        }
    }
}
