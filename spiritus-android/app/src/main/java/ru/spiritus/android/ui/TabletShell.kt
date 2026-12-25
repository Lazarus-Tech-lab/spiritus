package ru.spiritus.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.chats.ChatListMode
import ru.spiritus.android.ui.chats.ChatListPane
import ru.spiritus.android.ui.chats.ChatListState
import ru.spiritus.android.ui.home.ProfilePane
import ru.spiritus.android.ui.home.SettingsPane
import ru.spiritus.android.ui.home.showAccountsSheet
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Navigator
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Screen
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Планшет (#253, макет §2.9): полоса разделов 88 dp (Чаты / папки «Сбоку» / Профиль / Настройки),
 * колонка ленты 340 dp (сжимается до 76 — только аватарки), основная область и правая панель
 * 320 dp (вложения, стикеры, комментарии — её открывает экран чата). У каждого раздела свой стек.
 */
class TabletShell(private val app: App) : Shell {
    private val ctx: Context = app.context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = ctx.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)

    private val root = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; bg { it.bg } }
    override val view: View get() = root

    private val chatsNav = navigator()
    private val profileNav = navigator()
    private val settingsNav = navigator()
    private val navs get() = listOf(chatsNav, profileNav, settingsNav)

    private val listState = ChatListState(app.vm, ctx, scope)
    private lateinit var chatList: ChatListPane
    private lateinit var listColumn: FrameLayout
    private lateinit var rail: LinearLayout
    private lateinit var railFolders: LinearLayout
    private val railItems = ArrayList<RailItem>()
    private val mainPane = FrameLayout(ctx)
    private val sidePanel = FrameLayout(ctx)

    private var collapsed = prefs.getBoolean(KEY_COLLAPSED, false)
    private var foldersOpen = true
    private var foldersMode = "side"
    private var modal: ModalNav? = null

    /** Раздел: 0 — чаты, 1 — звонки, 2 — профиль, 3 — настройки. */
    private var section = 0
        set(value) { field = value; renderSection() }

    override val home: HomeHost = object : HomeHost {
        override var section: Int
            get() = this@TabletShell.section
            set(value) { this@TabletShell.section = value }
    }

    init {
        buildRail()
        buildList()
        root.addView(mainPane, LinearLayout.LayoutParams(0, MATCH, 1f))
        sidePanel.visible = false
        root.addView(sidePanel, LinearLayout.LayoutParams(320.dp, MATCH))
        for (n in navs) mainPane.addView(n, FrameLayout.LayoutParams(MATCH, MATCH))
        chatsNav.push(EmptyChatScreen(), animate = false)
        profileNav.push(PaneScreen { ProfilePane(it, tablet = true).let { p -> p.view to { p.bind() } } }, animate = false)
        settingsNav.push(PaneScreen { SettingsPane(it, tablet = true).let { p -> p.view to { p.bind() } } }, animate = false)
        listState.start()
        scope.launch { app.vm.settings.tabletFolders.collect { foldersMode = it; renderFolders() } }
        listState.observe { renderFolders() }
        renderSection()
        applyCollapsed()
        // Поворот/смена размера окна: пересчитать колонку ленты (#580).
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ -> if (r - l != oldR - oldL) root.post { applyCollapsed() } }
    }

    private fun navigator() = Navigator(ctx, app).apply { onChanged = { onNavChanged() } }

    private fun onNavChanged() {
        app.onNavigationChanged()
        chatList.selectedChatId = openChatId()
        // Чат закрыт — правая панель вместе с ним.
        if (chatsNav.top !is SidePanelOwner) hideSidePanel()
    }

    // ---------- Полоса разделов ----------

    private fun buildRail() {
        rail = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            bg { it.surf }
            insetsPadding(top = true, bottom = true)
        }
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; bg { it.surf }; addView(rail) }
        root.addView(scroll, LinearLayout.LayoutParams(88.dp, MATCH))
        railItems += RailItem(rail, ctx.getString(R.string.nav_chats), R.drawable.ic_chats) {
            if (section == 0 && foldersMode == "side") { foldersOpen = !foldersOpen; renderFolders() }
            section = 0
        }
        railFolders = rail.vbox(80.dp, WRAP) {
            pad(0, 4.dp, 0, 8.dp)
            margins(top = 4.dp)
        }
        railItems += RailItem(rail, ctx.getString(R.string.nav_profile), R.drawable.ic_person, onLongClick = {
            // #585: долгое нажатие на «Профиль» — лист переключения аккаунтов.
            (profileNav.top as? AppScreen)?.showAccountsSheet()
        }) { section = 1 }
        railItems += RailItem(rail, ctx.getString(R.string.nav_settings), R.drawable.ic_sliders) { section = 2 }
        for (i in railItems.indices) (railItems[i].view.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp
    }

    private fun renderFolders() {
        val st = listState
        val side = foldersMode == "side"
        chatList.showTabs = !side
        railFolders.visible = side && foldersOpen && st.folders.isNotEmpty()
        railFolders.removeAllViews()
        if (!railFolders.visible) return
        val keys = listOf<String?>(null) + st.folders.map { it.id } + ChatListState.NO_FOLDER
        val labels = listOf(ctx.getString(R.string.redesign_folder_all)) + st.folders.map { it.title } + ctx.getString(R.string.chats_no_folder)
        keys.forEachIndexed { i, key ->
            val active = st.selectedFolder == key
            railFolders.text(labels[i], Type.Caption, MATCH, WRAP) {
                gravity = Gravity.CENTER
                minHeight = 40.dp
                pad(2.dp, 4.dp, 2.dp, 4.dp)
                maxLines = 2
                typeface = typefaceFor(if (active) 700 else 400)
                color { if (active) it.link else it.muted }
                themed { p -> background = if (active) roundRect(p.soft, 12f.dp) else null }
                clickable(12f.dp) { st.selectedFolder = key; section = 0 }
                margins(top = 4.dp)
            }
        }
        // Нижняя граница блока папок.
        railFolders.add(View(ctx), MATCH, 1) { bg { it.line }; margins(top = 8.dp) }
        Theme.apply(railFolders)
    }

    // ---------- Лента ----------

    private fun buildList() {
        chatList = ChatListPane(ctx, app.vm, scope, app.overlays, listState, object : ChatListPane.Callbacks {
            override fun openChat(chatId: String) = showChat(Dest.Chat(chatId))
            override fun openTopics(chatId: String) = showChat(Dest.Topics(chatId))
            override fun openChannelComments(chatId: String) = showChat(Dest.ChannelComments(chatId))
            override fun newChat() = openModal(screenFor(Dest.NewChat), null)
            override fun search() = openModal(screenFor(Dest.GlobalSearch), null)
            override fun toggleTheme() = app.toggleDark()
            override fun toggleCollapsed() { collapsed = !collapsed; prefs.edit().putBoolean(KEY_COLLAPSED, collapsed).apply(); applyCollapsed() }
            override fun toast(text: CharSequence) = app.toast(text)
        })
        listColumn = FrameLayout(ctx).apply {
            addView(chatList, FrameLayout.LayoutParams(MATCH, MATCH))
            // Правая граница колонки 1 dp.
            addView(View(ctx).apply { bg { it.line } }, FrameLayout.LayoutParams(1, MATCH, Gravity.END))
        }
        root.addView(listColumn, LinearLayout.LayoutParams(340.dp, MATCH))
        chatList.bind(scope)
    }

    private fun applyCollapsed() {
        val widthDp = (root.width / ctx.resources.displayMetrics.density).toInt()
        // Пока окно не измерено, ширину не знаем — правило #580 не применяем.
        val m = if (widthDp > 0) TabletLayout.listMode(widthDp, sidePanel.visible, collapsed)
        else if (collapsed) ListColumnMode.COLLAPSED else ListColumnMode.FULL
        chatList.mode = if (m == ListColumnMode.FULL) ChatListMode.TABLET else ChatListMode.COLLAPSED
        val w = when (m) { ListColumnMode.FULL -> 340.dp; ListColumnMode.COLLAPSED -> 76.dp; ListColumnMode.HIDDEN -> 0 }
        val lp = listColumn.layoutParams as LinearLayout.LayoutParams
        if (lp.width != w) { lp.width = w; listColumn.layoutParams = lp }
    }

    private fun renderSection() {
        navs.forEachIndexed { i, n ->
            n.visible = i == section
            n.active = i == section
        }
        railItems.forEachIndexed { i, item -> item.setActive(i == section) }
        // #292: список чатов — только в разделе «Чаты»; в профиле и настройках он налезал на содержимое.
        listColumn.visible = section == 0
        if (section != 0) hideSidePanel()
    }

    // ---------- Правая панель ----------

    /** Показать правую панель (вызывает экран чата). null — скрыть. */
    fun showSidePanel(content: View?) {
        sidePanel.removeAllViews()
        if (content == null) { sidePanel.visible = false; applyCollapsed(); return }
        sidePanel.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        sidePanel.addView(View(ctx).apply { bg { it.line } }, FrameLayout.LayoutParams(1, MATCH, Gravity.START))
        Theme.apply(sidePanel)
        sidePanel.visible = true
        applyCollapsed()
    }

    private fun hideSidePanel() {
        if (!sidePanel.visible) return
        (chatsNav.top as? SidePanelOwner)?.onSidePanelClosed()
        showSidePanel(null)
    }

    // ---------- Shell ----------

    private fun showChat(dest: Dest) {
        modal?.dismiss()
        app.overlays.dismissAll()
        hideSidePanel()
        section = 0
        val top = chatsNav.top as? AppScreen
        if (top?.dest == dest) return
        chatsNav.resetTo(null)
        chatsNav.push(screenFor(dest), animate = false)
    }

    override fun open(screen: AppScreen, from: Screen?) {
        val d = screen.dest
        if (d is Dest.Chat && (from == null || from.navigator !== chatsNav || modal != null)) {
            showChat(d)
            return
        }
        val target = from?.takeIf { it.isBuilt }?.navigator ?: navs[section]
        target.push(screen)
    }

    override fun openModal(screen: AppScreen, from: Screen?) {
        val m = modal
        if (m != null) { m.nav.push(screen); return }
        val nm = ModalNav(ctx, app, screen)
        nm.onDismiss = { nm.nav.destroyAll(); if (modal === nm) modal = null }
        modal = nm
        app.overlays.show(nm)
    }

    override fun replaceRoot(dest: Dest) {
        if (dest == Dest.Main) { clearToMain(); return }
        if (dest is Dest.Chat) showChat(dest) else { modal?.dismiss(); open(screenFor(dest), null) }
    }

    override fun clearToMain() {
        modal?.dismiss()
        navs.forEach { it.resetTo(null) }
        section = 0
    }

    override fun handleBack(): Boolean {
        modal?.let { if (!it.nav.handleBack()) it.dismiss(); return true }
        if (sidePanel.visible) { hideSidePanel(); return true }
        if (navs[section].handleBack()) return true
        if (section != 0) { section = 0; return true }
        return false
    }

    override fun openChatId(): String? = ((chatsNav.top as? AppScreen)?.dest as? Dest.Chat)?.chatId

    override fun saveState(): ArrayList<String> = ArrayList<String>().apply {
        chatsNav.screens.drop(1).mapNotNullTo(this) { (it as? AppScreen)?.dest?.encode() }
        add(HomeTab.encode(section))
    }

    override fun restoreState(keys: List<String>) {
        val tab = HomeTab.fromKeys(keys).index
        val dests = keys.filter { !it.startsWith(HomeTab.PREFIX) }.mapNotNull { destFromKey(it) }.filter { it != Dest.Main }
        if (dests.isNotEmpty()) chatsNav.replaceAll(listOf<Screen>(EmptyChatScreen()) + dests.map { screenFor(it) })
        section = tab
    }

    override fun setActive(active: Boolean) {
        navs.forEachIndexed { i, n -> n.active = active && i == section }
    }

    override fun destroy() {
        navs.forEach { it.destroyAll() }
        scope.cancel()
    }

    /** Пункт полосы разделов: 80×64, «таблетка» 52×30 (активный — soft), подпись 12 sp. */
    private class RailItem(parent: LinearLayout, label: String, icon: Int, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
        private lateinit var pill: FrameLayout
        private lateinit var text: TextView
        private var active = false
        val view: LinearLayout = parent.vbox(80.dp, 64.dp) {
            gravity = Gravity.CENTER
            pill = frame(52.dp, 30.dp) {
                add(ImageView(context).apply {
                    setImageResource(icon)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    themed { p -> imageTintList = android.content.res.ColorStateList.valueOf(p.text) }
                }, 23.dp, 23.dp) { (layoutParams as FrameLayout.LayoutParams).gravity = Gravity.CENTER }
            }
            text = text(label, Type.Caption) { margins(top = 4.dp); color { it.text } }
            contentDescription = label
            clickable(16f.dp) { onClick() }
            if (onLongClick != null) setOnLongClickListener { onLongClick(); true }
            themed { p -> render(p) }
        }

        fun setActive(a: Boolean) { active = a; render(Theme.palette) }

        private fun render(p: ru.spiritus.android.ui.kit.Palette) {
            pill.background = if (active) roundRect(p.soft, 15f.dp) else null
            text.typeface = typefaceFor(if (active) 700 else 400)
        }
    }

    companion object {
        private const val KEY_COLLAPSED = "tablet_list_collapsed"
    }
}

/** Экран, у которого есть правая панель планшета (чат): закрытие панели снаружи — уведомление. */
interface SidePanelOwner {
    fun onSidePanelClosed()
}

/** Заглушка основной области планшета, пока чат не выбран. */
class EmptyChatScreen : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false
    override fun build(): View = context.frame {
        bg { it.chatBg }
        addView(context.emptyState(context.getString(R.string.redesign_pick_chat)), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
    }
}

/** Корневой экран раздела планшета из готовой панели (профиль, настройки). */
class PaneScreen(private val rebind: Boolean = false, private val make: (AppScreen) -> Pair<View, () -> Unit>) : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false
    private var bind: (() -> Unit)? = null
    // #292: на широком экране раздел — колонка по центру (≤ 720 dp) с отступами, а не на всю ширину.
    override fun build(): View = make(this).let { (v, b) -> bind = b; CenteredColumn(context, 720.dp, 24.dp).apply { addView(v) } }
    // #525: [rebind] — перечитывать при каждом возврате на раздел («Звонки», как на телефоне); иначе только первый показ.
    override fun onShown() { bind?.invoke(); if (!rebind) bind = null }
}

/** Модальное окно планшета со своим стеком (макет §2.14: «Новый чат» 480 dp, радиус 28). */
@SuppressLint("ViewConstructor")
class ModalNav(context: Context, private val app: App, private val first: AppScreen) : Overlay(context) {
    override val scrimStrong: Boolean get() = true
    val nav = Navigator(context, app)

    override fun buildContent(): View {
        val box = FrameLayout(context).apply {
            clipToOutline = true
            themed { p -> background = roundRect(p.bg, 28f.dp) }
            addView(nav, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        nav.push(first, animate = false)
        nav.onChanged = { if (nav.screens.isEmpty()) dismiss() }
        return box
    }

    override fun contentParams(): FrameLayout.LayoutParams {
        val dm = context.resources.displayMetrics
        return FrameLayout.LayoutParams(480.dp, (dm.heightPixels * 0.78f).toInt(), Gravity.CENTER)
    }
}

/** Единственный ребёнок — по центру, шириной не больше [maxWidth], с боковыми отступами [gutter] (#292). */
@SuppressLint("ViewConstructor")
private class CenteredColumn(context: Context, private val maxWidth: Int, private val gutter: Int) : FrameLayout(context) {
    init { themed { p -> setBackgroundColor(p.bg) } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        // Отступы по бокам всегда: содержимое разделов (заголовок, карточки) не прилипает к краю.
        val childW = (minOf(maxWidth, w) - 2 * gutter).coerceAtLeast(0)
        getChildAt(0)?.measure(MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val c = getChildAt(0) ?: return
        val left = ((r - l) - c.measuredWidth) / 2
        c.layout(left, 0, left + c.measuredWidth, c.measuredHeight)
    }
}
