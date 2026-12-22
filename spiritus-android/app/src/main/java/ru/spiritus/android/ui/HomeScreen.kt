package ru.spiritus.android.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.chats.ChatListMode
import ru.spiritus.android.ui.chats.ChatListPane
import ru.spiritus.android.ui.chats.ChatListState
import ru.spiritus.android.ui.home.ProfilePane
import ru.spiritus.android.ui.home.SettingsPane
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Главный экран телефона (#253): боковое меню убрано, внизу три раздела — «Чаты», «Профиль»,
 * «Настройки» (макет §2.1 п.6). Вкладка «Контакты» убрана: люди, группа и канал — по «+».
 */
class HomeScreen : AppScreen(), HomeHost {
    override val dest: Dest get() = Dest.Main
    override val swipeBack: Boolean get() = false

    private lateinit var listState: ChatListState
    private lateinit var chatList: ChatListPane
    private var profile: ProfilePane? = null
    private var settings: SettingsPane? = null
    private lateinit var sections: FrameLayout
    private val navItems = ArrayList<NavItem>()

    override var section: Int = 0
        set(value) {
            field = value.coerceIn(0, 2)
            if (isBuilt) showSection()
        }

    override fun build(): View {
        listState = ChatListState(vm, context, scope)
        chatList = ChatListPane(context, vm, scope, app.overlays, listState, object : ChatListPane.Callbacks {
            override fun openChat(chatId: String) = open(Dest.Chat(chatId))
            override fun openChannelComments(chatId: String) = open(Dest.ChannelComments(chatId))
            override fun newChat() = open(Dest.NewChat)
            override fun search() = open(Dest.GlobalSearch)
            override fun toggleTheme() = (app as App).toggleDark()
            override fun toast(text: CharSequence) = app.toast(text)
        }).apply { mode = ChatListMode.PHONE }
        return context.vbox {
            bg { it.bg }
            sections = frame(MATCH, 0) { weight = 1f }
            sections.addView(chatList, FrameLayout.LayoutParams(MATCH, MATCH))
            buildNav(this)
            showSection()
        }
    }

    override fun onShown() {
        if (!started) {
            started = true
            chatList.bind(scope)
            listState.start()
        }
    }
    private var started = false

    private fun showSection() {
        if (section == 1 && profile == null) profile = ProfilePane(this, tablet = false).also {
            sections.addView(it.view, FrameLayout.LayoutParams(MATCH, MATCH)); it.bind(); Theme.apply(it.view)
        }
        if (section == 2 && settings == null) settings = SettingsPane(this, tablet = false).also {
            sections.addView(it.view, FrameLayout.LayoutParams(MATCH, MATCH)); it.bind(); Theme.apply(it.view)
        }
        chatList.visible = section == 0
        profile?.view?.visible = section == 1
        settings?.view?.visible = section == 2
        navItems.forEachIndexed { i, item -> item.setActive(i == section) }
    }

    override fun onBack(): Boolean {
        if (section != 0) { section = 0; return true }
        return false
    }

    private fun buildNav(parent: LinearLayout) {
        // #267: плавающая панель — карточка со скруглением и тенью, с отступами от краёв экрана.
        val dock = parent.add(FrameLayout(context).apply {
            bg { it.bg }
            setPadding(12.dp, 6.dp, 12.dp, 10.dp)
            clipToPadding = false
            insetsPadding(bottom = true)
        }, MATCH, WRAP)
        val nav = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64.dp
            setPadding(6.dp, 6.dp, 6.dp, 6.dp)
            elevation = 6f.dp
            themed { p -> background = roundRect(p.surf, 28f.dp, p.line, 1) }
        }
        dock.addView(nav, FrameLayout.LayoutParams(MATCH, WRAP))
        val defs = listOf(
            Triple(R.string.nav_chats, R.drawable.ic_chats, R.drawable.ic_chats_filled),
            Triple(R.string.nav_profile, R.drawable.ic_person, R.drawable.ic_person),
            Triple(R.string.nav_settings, R.drawable.ic_sliders, R.drawable.ic_sliders),
        )
        defs.forEachIndexed { i, (label, icon, activeIcon) ->
            val item = NavItem(nav, context.getString(label), icon, activeIcon) { section = i }
            navItems += item
        }
    }

    /**
     * Пункт нижней панели (#267): «таблетка» охватывает иконку и подпись, у активного — заливка soft;
     * волна нажатия — внутри таблетки (без квадратной подложки на всю ширину пункта).
     */
    private class NavItem(parent: LinearLayout, label: String, private val icon: Int, private val activeIcon: Int, onClick: () -> Unit) {
        private lateinit var pill: LinearLayout
        private lateinit var image: ImageView
        private lateinit var text: TextView
        private var active = false
        // #271: themed{} срабатывает сразу, ещё до присваивания view — корень держим отдельно.
        private var root: View? = null
        val view: LinearLayout = parent.vbox(0, WRAP) {
            root = this
            weight = 1f
            gravity = Gravity.CENTER
            pill = vbox(WRAP, WRAP) {
                gravity = Gravity.CENTER
                setPadding(18.dp, 6.dp, 18.dp, 6.dp)
                image = add(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE }, 24.dp, 24.dp)
                text = text(label, Type.Caption) { margins(top = 2.dp) }
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { onClick() }
            }
            themed { p -> render(p) }
        }

        fun setActive(a: Boolean) { active = a; render(Theme.palette) }

        private fun render(p: ru.spiritus.android.ui.kit.Palette) {
            pill.background = rippleBg(if (active) roundRect(p.soft, 20f.dp) else null, 20f.dp, p.ripple)
            image.setImageResource(if (active) activeIcon else icon)
            image.imageTintList = android.content.res.ColorStateList.valueOf(if (active) p.accent else p.muted)
            text.setTextColor(if (active) p.text else p.muted)
            text.typeface = typefaceFor(if (active) 700 else 400)
            root?.isSelected = active
        }
    }
}
