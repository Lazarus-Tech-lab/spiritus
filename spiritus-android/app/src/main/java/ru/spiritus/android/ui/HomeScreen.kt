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
import ru.spiritus.android.ui.home.CallsPane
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
private fun abs(v: Float) = kotlin.math.abs(v)

class HomeScreen : AppScreen(), HomeHost {
    override val dest: Dest get() = Dest.Main
    override val swipeBack: Boolean get() = false

    private lateinit var listState: ChatListState
    private lateinit var chatList: ChatListPane
    private var calls: CallsPane? = null
    private var shownSection = -1
    private var profile: ProfilePane? = null
    private var settings: SettingsPane? = null
    private lateinit var sections: FrameLayout
    private val navItems = ArrayList<NavItem>()

    override var section: Int = 0
        set(value) {
            field = value.coerceIn(0, 3)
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
            // #330: мини-плеер голосового над нижней панелью — голосовое доигрывает и вне чата.
            addView(ru.spiritus.android.ui.chat.VoicePlayerBar(context) { id -> open(Dest.Chat(id)) }, LinearLayout.LayoutParams(MATCH, WRAP))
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
        if (section == 1) {
            val fresh = calls == null
            if (fresh) calls = CallsPane(this, tablet = false).also { sections.addView(it.view, FrameLayout.LayoutParams(MATCH, MATCH)); Theme.apply(it.view) }
            if (fresh || shownSection != 1) calls?.bind()
        }
        shownSection = section
        if (section == 2 && profile == null) profile = ProfilePane(this, tablet = false).also {
            sections.addView(it.view, FrameLayout.LayoutParams(MATCH, MATCH)); it.bind(); Theme.apply(it.view)
        }
        if (section == 3 && settings == null) settings = SettingsPane(this, tablet = false).also {
            sections.addView(it.view, FrameLayout.LayoutParams(MATCH, MATCH)); it.bind(); Theme.apply(it.view)
        }
        chatList.visible = section == 0
        calls?.view?.visible = section == 1
        profile?.view?.visible = section == 2
        settings?.view?.visible = section == 3
        navItems.forEachIndexed { i, item -> item.setActive(i == section) }
        moveIndicator(section, animate = indicatorPlaced)
    }

    // ---------- #310: общая «таблетка» докбара — плавно переезжает между вкладками и за пальцем ----------

    private lateinit var navBox: DockFrame
    private lateinit var nav: LinearLayout
    private lateinit var indicator: View
    private var indicatorPlaced = false
    private var indicatorAnim: android.animation.ValueAnimator? = null

    /** Положение таблетки вкладки [i] в координатах navBox: x, y, ширина, высота. */
    private fun pillBounds(i: Int): FloatArray? {
        val item = navItems.getOrNull(i) ?: return null
        if (item.pill.width == 0) return null
        return floatArrayOf((nav.left + item.view.left + item.pill.left).toFloat(), (nav.top + item.view.top + item.pill.top).toFloat(),
            item.pill.width.toFloat(), item.pill.height.toFloat())
    }

    private fun placeIndicator(x: Float, y: Float, w: Float, h: Float) {
        val lp = indicator.layoutParams
        if (lp.width != w.toInt() || lp.height != h.toInt()) { lp.width = w.toInt(); lp.height = h.toInt(); indicator.layoutParams = lp }
        indicator.translationX = x; indicator.translationY = y
    }

    private fun moveIndicator(i: Int, animate: Boolean) {
        val to = pillBounds(i) ?: run { navBox.post { if (pillBounds(i) != null) moveIndicator(i, false) }; return }
        indicatorAnim?.cancel()
        if (!animate) { placeIndicator(to[0], to[1], to[2], to[3]); indicatorPlaced = true; return }
        val fromX = indicator.translationX; val fromW = indicator.layoutParams.width.toFloat()
        indicatorAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                placeIndicator(fromX + (to[0] - fromX) * t, to[1], fromW + (to[2] - fromW) * t, to[3])
            }
            start()
        }
    }

    /** Палец ведёт по докбару: таблетка по центру пальца, ширина — между соседними вкладками. */
    private fun dragIndicator(xInBox: Float) {
        val b = navItems.indices.mapNotNull { pillBounds(it) }
        if (b.size != navItems.size || b.isEmpty()) return
        indicatorAnim?.cancel()
        val centers = b.map { it[0] + it[2] / 2f }
        val cx = xInBox.coerceIn(centers.first(), centers.last())
        val k = centers.indexOfLast { it <= cx }.coerceIn(0, centers.size - 1)
        val n = (k + 1).coerceAtMost(centers.size - 1)
        val f = if (n == k) 0f else (cx - centers[k]) / (centers[n] - centers[k])
        val w = b[k][2] + (b[n][2] - b[k][2]) * f
        placeIndicator(cx - w / 2f, b[k][1], w, b[k][3])
    }

    private fun nearestTab(xInBox: Float): Int =
        navItems.indices.minByOrNull { i -> pillBounds(i)?.let { abs(it[0] + it[2] / 2f - xInBox) } ?: Float.MAX_VALUE } ?: section

    /** Карточка докбара: горизонтальное ведение пальцем перехватывается и двигает таблетку (#310). */
    private inner class DockFrame(context: android.content.Context) : FrameLayout(context) {
        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        var dragging = false
            private set

        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; dragging = false }
                android.view.MotionEvent.ACTION_MOVE ->
                    if (abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) {
                        dragging = true; parent?.requestDisallowInterceptTouchEvent(true); return true
                    }
            }
            return false
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> dragIndicator(e.x)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    val target = nearestTab(e.x)
                    if (target != section) section = target else moveIndicator(section, true)
                }
            }
            return true
        }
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
        // #310: карточка — DockFrame; таблетка активной вкладки — один indicator за пунктами.
        navBox = DockFrame(context).apply {
            elevation = 6f.dp
            themed { p -> background = roundRect(p.surf, 28f.dp, p.line, 1) }
        }
        dock.addView(navBox, FrameLayout.LayoutParams(MATCH, WRAP))
        indicator = View(context).apply { themed { p -> background = roundRect(p.soft, 20f.dp) } }
        navBox.addView(indicator, FrameLayout.LayoutParams(0, 0))
        nav = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = 64.dp
            setPadding(6.dp, 6.dp, 6.dp, 6.dp)
        }
        navBox.addView(nav, FrameLayout.LayoutParams(MATCH, WRAP))
        navBox.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (indicatorAnim?.isRunning != true && !navBox.dragging) moveIndicator(section, false) }
        val defs = listOf(
            Triple(R.string.nav_chats, R.drawable.ic_chats, R.drawable.ic_chats_filled),
            Triple(R.string.nav_calls, R.drawable.ic_call, R.drawable.ic_call),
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
        lateinit var pill: LinearLayout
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
            // #310: заливку активной вкладки рисует общий indicator (переезжает), здесь — только волна нажатия.
            pill.background = rippleBg(null, 20f.dp, p.ripple)
            image.setImageResource(if (active) activeIcon else icon)
            image.imageTintList = android.content.res.ColorStateList.valueOf(if (active) p.accent else p.muted)
            text.setTextColor(if (active) p.text else p.muted)
            text.typeface = typefaceFor(if (active) 700 else 400)
            root?.isSelected = active
        }
    }
}
