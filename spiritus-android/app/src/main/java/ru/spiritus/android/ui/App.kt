package ru.spiritus.android.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import ru.spiritus.android.ui.chat.BotStart
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.profile.showInviteJoin
import ru.spiritus.android.ui.kit.Navigator
import ru.spiritus.android.ui.kit.Palettes
import ru.spiritus.android.ui.kit.Screen
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.ThemePrefs

/**
 * Корень UI на View (#253) — замена `AppRoot`: фазы запуска (загрузка → сервер → приветствие →
 * вход → главный экран), тема, раскладка телефона/планшета, «Назад», уведомления и «Поделиться».
 */
class App(private val activity: MainActivity, savedState: Bundle?) : AppHost {
    override val context: Context get() = activity
    override val vm: MainViewModel = ViewModelProvider(activity)[MainViewModel::class.java]

    override val isTablet: Boolean get() = activity.resources.configuration.smallestScreenWidthDp >= 600

    private val root = FrameLayout(activity).apply { bg { it.bg } }
    private val content = FrameLayout(activity)
    /** Слой листов и диалогов — поверх всего. */
    private val overlayLayer = object : FrameLayout(activity) {
        // Пустой слой не перехватывает касания.
        override fun onInterceptTouchEvent(ev: android.view.MotionEvent?) = false
    }
    override val overlays = ru.spiritus.android.ui.kit.OverlayHost(overlayLayer)
    private val certBanner = CertBanner(activity, vm) { showCertDetails() }
    private val updates = AppUpdates(this)
    /** #467: звонок и полоска «Вернуться к звонку» поверх Shell/TabletShell. */
    private val calls = (activity.application as ru.spiritus.android.SpiritusApp).container.calls
    /** #469: баннер сертификата и полоска звонка — прячутся разом в PiP. */
    private val headers = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val callBar = ru.spiritus.android.ui.call.CallReturnBar(activity, calls, activity.lifecycleScope) { openCallScreen() }
    /** Корутины уровня Activity (диалоги приложения). */
    val scope get() = activity.lifecycleScope

    private enum class Phase { LOADING, SERVER, WELCOME, AUTH, AUTH_ADD, MAIN }
    private var phase: Phase? = null
    private var showServerPicker = false
    private var welcomeDone = savedState?.getBoolean(KEY_WELCOME) ?: false
    private var restoredStack: List<String>? = savedState?.getStringArrayList(KEY_STACK)
    private var builtForTablet = isTablet
    /** #492: стек главного экрана, сохранённый на время «добавить аккаунт». */
    private var shellSavedStack: List<String>? = null
    /** #492: switchEpoch, отрендеренный шеллом (пересоздание при переключении аккаунта). */
    private var shellEpoch: Int = -1

    /** Стек экранов до входа (сервер / приветствие / вход). */
    private var preNav: Navigator? = null
    private var shell: Shell? = null

    init {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        headers.addView(certBanner.view, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        headers.addView(callBar.view, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(headers, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(overlayLayer, FrameLayout.LayoutParams(MATCH, MATCH))
        activity.setContentView(root)
        Theme.register(root)
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)

        observeTheme()
        observePhase()
        observeIntents()
        observeLanguage()
        observeCalls()
        observePip()

        activity.onBackPressedDispatcher.addCallback(activity, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (overlays.handleBack()) return
                if (activity.enterPip()) return // #469: «Назад» из видеозвонка — в PiP
                val handled = when (phase) {
                    Phase.MAIN -> shell?.handleBack() == true
                    Phase.AUTH_ADD -> { vm.finishAddAccount(); true } // #492: отмена «добавить аккаунт»
                    else -> preNav?.handleBack() == true
                }
                if (!handled) activity.moveTaskToBack(true)
            }
        })
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { vm.onAppForeground(); setActive(true) }
            override fun onResume(owner: LifecycleOwner) { updates.onResume() }
            override fun onStop(owner: LifecycleOwner) { vm.onAppBackground(); setActive(false) }
            override fun onDestroy(owner: LifecycleOwner) {
                Theme.unregister(root)
                shell?.destroy(); preNav?.destroyAll()
            }
        })
    }

    fun saveState(out: Bundle) {
        out.putBoolean(KEY_WELCOME, welcomeDone)
        shell?.let { out.putStringArrayList(KEY_STACK, it.saveState()) }
    }

    fun onConfigurationChanged(config: Configuration) {
        // Складной телефон / смена окна: телефонная и планшетная раскладки — разные деревья.
        if (phase == Phase.MAIN && builtForTablet != isTablet) {
            val saved = shell?.saveState()
            shell?.destroy()
            content.removeAllViews()
            shell = null
            restoredStack = saved
            showMain()
        }
    }

    private fun setActive(active: Boolean) {
        shell?.setActive(active)
        preNav?.active = active
    }

    // ---------- Тема ----------

    private fun observeTheme() {
        val minute = MutableStateFlow(currentMinuteOfDay())
        activity.lifecycleScope.launch {
            while (true) {
                delay(60_000L - System.currentTimeMillis() % 60_000L + 100)
                minute.value = currentMinuteOfDay()
            }
        }
        activity.lifecycleScope.launch {
            combine(vm.themePalette, vm.themeMode, vm.nightSchedule, vm.textScale, minute) { palette, mode, night, scale, m ->
                val systemDark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                val dark = ThemePrefs.isDark(mode, systemDark, m, night.first, night.second)
                Triple(Palettes.resolve(activity, palette, dark), scale, dark)
            }.collect { (p, scale, dark) ->
                Theme.update(p, scale)
                WindowCompat.getInsetsController(activity.window, root).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                activity.window.decorView.setBackgroundColor(p.bg)
            }
        }
    }

    /** Луна/солнце в ленте: явный светлый/тёмный режим поверх текущего. */
    fun toggleDark() {
        vm.setThemeMode(if (Theme.palette.dark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    private fun currentMinuteOfDay(): Int {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
    }

    // ---------- Фазы ----------

    private fun observePhase() {
        activity.lifecycleScope.launch {
            combine(vm.ready, vm.currentServer, vm.isLoggedIn, vm.addAccountMode, vm.switchEpoch) { ready, server, loggedIn, addAcc, _ ->
                PhaseState(ready, server, loggedIn, addAcc)
            }.collect { updatePhase() }
        }
        activity.lifecycleScope.launch {
            vm.onboardingDone.collect { if (!it && vm.ready.value) vm.completeOnboarding() }
        }
    }

    private data class PhaseState(
        val ready: Boolean,
        val server: ServerConfig?,
        val loggedIn: Boolean,
        val addAccount: Boolean,
    )

    private fun updatePhase() {
        val ready = vm.ready.value
        if (ready && !vm.onboardingDone.value) vm.completeOnboarding()
        val next = when {
            !ready -> Phase.LOADING
            vm.currentServer.value == null || showServerPicker -> Phase.SERVER
            !vm.isLoggedIn.value && !welcomeDone -> Phase.WELCOME
            !vm.isLoggedIn.value -> Phase.AUTH
            vm.addAccountMode.value -> Phase.AUTH_ADD // #492: форма входа нового аккаунта поверх main
            else -> Phase.MAIN
        }
        if (next == phase) {
            // #492: переключение аккаунта не меняет фазу — пересоздать шелл, чтобы не
            // показывать данные прежнего аккаунта (списки, открытый чат).
            if (next == Phase.MAIN && vm.switchEpoch.value != shellEpoch) {
                shell?.destroy(); shell = null
            } else return
        }
        val prev = phase
        phase = next
        shellEpoch = vm.switchEpoch.value
        certBanner.visibleIn = next == Phase.MAIN || next == Phase.AUTH || next == Phase.AUTH_ADD
        if (next != Phase.MAIN) {
            // #492: на время «добавить аккаунт» сохраняем стек главного экрана.
            if (prev == Phase.MAIN) shellSavedStack = shell?.saveState()
            shell?.destroy(); shell = null
        }
        when (next) {
            Phase.LOADING -> showPre(null)
            Phase.SERVER -> showPre(ru.spiritus.android.ui.auth.ServerScreen(
                showBack = showServerPicker && vm.currentServer.value != null,
                onReady = { showServerPicker = false; updatePhase() },
                onBack = { showServerPicker = false; updatePhase() },
            ))
            Phase.WELCOME -> showPre(ru.spiritus.android.ui.auth.WelcomeScreen { welcomeDone = true; updatePhase() })
            Phase.AUTH -> showPre(ru.spiritus.android.ui.auth.AuthScreen(
                onChangeServer = { showServerPicker = true; updatePhase() },
                onCertProblems = { showCertDetails() },
            ))
            Phase.AUTH_ADD -> showPre(ru.spiritus.android.ui.auth.AuthScreen(
                onChangeServer = { vm.finishAddAccount() },
                onCertProblems = { showCertDetails() },
                onCancel = { vm.finishAddAccount() },
                addingAccount = true,
            ))
            Phase.MAIN -> {
                restoredStack = restoredStack ?: shellSavedStack // #492: стек вернулся после «добавить аккаунт»
                shellSavedStack = null
                showMain()
            }
        }
    }

    private fun showPre(screen: AppScreen?) {
        preNav?.destroyAll()
        content.removeAllViews()
        if (screen == null) {
            preNav = null
            content.addView(loadingView(), FrameLayout.LayoutParams(MATCH, MATCH))
            return
        }
        val nav = Navigator(activity, this)
        preNav = nav
        content.addView(nav, FrameLayout.LayoutParams(MATCH, MATCH))
        nav.push(screen, animate = false)
    }

    private fun loadingView(): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(ProgressBar(activity).apply { themed { p -> indeterminateTintList = android.content.res.ColorStateList.valueOf(p.accent) } })
        addView(context.textView(context.getString(R.string.common_loading), Type.Preview) {
            setPadding(0, 16.dp, 0, 0)
            themed { p -> setTextColor(p.muted) }
        })
    }

    private fun showMain() {
        preNav?.destroyAll(); preNav = null
        content.removeAllViews()
        builtForTablet = isTablet
        val s: Shell = if (builtForTablet) TabletShell(this) else PhoneShell(this)
        shell = s
        content.addView(s.view, FrameLayout.LayoutParams(MATCH, MATCH))
        restoredStack?.let { s.restoreState(it) }
        restoredStack = null
        s.setActive(activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        consumePendingChat()
        consumePendingShare()
        consumePendingJoin()
        consumePendingBot()
        maybeAskNotifications(this)
    }

    // ---------- Уведомления, «Поделиться», язык ----------

    private fun observeIntents() {
        activity.lifecycleScope.launch { activity.pendingChatId.collect { consumePendingChat() } }
        activity.lifecycleScope.launch { activity.pendingShare.collect { consumePendingShare() } }
        activity.lifecycleScope.launch { activity.pendingJoinToken.collect { consumePendingJoin() } }
        activity.lifecycleScope.launch { activity.pendingBotLink.collect { consumePendingBot() } }
        activity.lifecycleScope.launch { vm.featuresLoaded.collect { consumePendingBot() } }
    }

    /** #30: ссылка-приглашение → диалог превью (только в главной фазе, после входа). */
    private fun consumePendingJoin() {
        val token = activity.pendingJoinToken.value
        if (token.isNullOrBlank() || phase != Phase.MAIN) return
        activity.pendingJoinToken.value = null
        showInviteJoin(token, scope)
    }

    /** #692: ссылка на бота → поиск по точному username → личный чат → карточка «Начать» с payload. */
    private fun consumePendingBot() {
        val link = activity.pendingBotLink.value ?: return
        if (phase != Phase.MAIN) return
        when (ru.spiritus.android.ui.botLinkAction(vm.featuresLoaded.value, vm.botsEnabled.value)) {
            ru.spiritus.android.ui.BotLinkAction.WAIT -> return
            ru.spiritus.android.ui.BotLinkAction.DROP -> { activity.pendingBotLink.value = null; return }
            ru.spiritus.android.ui.BotLinkAction.OPEN -> activity.pendingBotLink.value = null
        }
        scope.launch {
            runCatching {
                val bot = vm.api.searchUsers(link.username).firstOrNull { it.isBot && it.username.equals(link.username, ignoreCase = true) }
                    ?: error("bot not found")
                val chat = vm.api.createChat(ru.spiritus.android.data.CreateChatRequest(type = "DIRECT", participantIds = listOf(bot.id)))
                BotStart.setPayload(chat.id, link.start)
                chat.id
            }.onSuccess { openDest(Dest.Chat(it), null) }
                .onFailure { toast(activity.getString(R.string.bot_link_not_found)) }
        }
    }

    private fun consumePendingChat() {
        val id = activity.pendingChatId.value
        if (id.isNullOrBlank() || phase != Phase.MAIN) return
        activity.pendingChatId.value = null
        val topicId = activity.pendingTopicId.value
        activity.pendingTopicId.value = null
        replaceRoot(Dest.Chat(id, null, topicId))
    }

    private fun consumePendingShare() {
        val share = activity.pendingShare.value ?: return
        if (phase != Phase.MAIN) return
        activity.pendingShare.value = null
        PendingShare.pending = share
        openDest(Dest.SharePicker, null)
    }

    /** #467: входящий звонок и нажатие на уведомление открывают экран звонка (только в главной фазе). */
    private fun observeCalls() {
        activity.lifecycleScope.launch {
            var prev = ru.spiritus.android.core.call.CallPhase.IDLE
            calls.ui.collect { st ->
                val started = st.isLive && !(prev != ru.spiritus.android.core.call.CallPhase.IDLE && prev != ru.spiritus.android.core.call.CallPhase.ENDED)
                if (st.phase == ru.spiritus.android.core.call.CallPhase.INCOMING && prev != st.phase) openCallScreen()
                if (started && phase == Phase.MAIN) maybeAskCallPermissions(this@App)
                prev = st.phase
            }
        }
        activity.lifecycleScope.launch {
            calls.openScreenRequested.collect { if (it) { calls.openScreenRequested.value = false; openCallScreen() } }
        }
    }

    /** #469: в PiP видно только видео — полоски и баннеры прячем. */
    private fun observePip() {
        activity.lifecycleScope.launch {
            activity.inPip.collect { pip ->
                headers.visibility = if (pip) View.GONE else View.VISIBLE
                overlayLayer.visibility = if (pip) View.GONE else View.VISIBLE
            }
        }
    }

    private fun openCallScreen() {
        if (phase != Phase.MAIN || !calls.ui.value.isLive || calls.screenOpen) return
        openDest(Dest.Call, null)
    }

    private fun observeLanguage() {
        var initial: String? = null
        activity.lifecycleScope.launch {
            vm.language.collect { lang ->
                val first = initial
                if (first == null) initial = lang
                else if (first != lang) { initial = lang; activity.recreate() }
            }
        }
    }

    fun onNavigationChanged() {
        vm.setOpenChat(shell?.openChatId())
    }

    // ---------- AppHost ----------

    override fun open(screen: Screen, from: Screen?) {
        val s = screen as? AppScreen ?: return
        if (phase == Phase.MAIN) shell?.open(s, from) else preNav?.push(s)
    }

    override fun openDest(dest: Dest, from: Screen?) {
        if (dest == Dest.Main) { clearToMain(); return }
        open(screenFor(dest), from)
    }

    override fun showSidePanel(content: android.view.View?) { (shell as? TabletShell)?.showSidePanel(content) }

    override fun openModal(dest: Dest, from: Screen?) {
        val s = screenFor(dest)
        if (phase == Phase.MAIN) shell?.openModal(s, from) else preNav?.push(s)
    }

    override fun replaceRoot(dest: Dest) { shell?.replaceRoot(dest) }

    override fun clearToMain() { shell?.clearToMain() }

    override fun replace(screen: Screen, dest: Dest) {
        val nav = screen.navigator
        val next = screenFor(dest)
        nav.remove(screen, animate = false)
        nav.push(next, animate = false)
    }

    override fun showCertDetails() { vm.currentServer.value?.let { showCertDetails(this, it) } }

    override fun checkUpdates() { updates.manualCheck() }

    override fun toast(text: CharSequence) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private var resultKey = 0

    override fun <I, O> launch(contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, onResult: (O) -> Unit) {
        var launcher: androidx.activity.result.ActivityResultLauncher<I>? = null
        launcher = activity.activityResultRegistry.register("spiritus_${resultKey++}", contract) { out ->
            launcher?.unregister()
            onResult(out)
        }
        runCatching { launcher.launch(input) }.onFailure { launcher.unregister() }
    }

    override fun requestPermissions(permissions: Array<String>, deniedText: Int, isGranted: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (isGranted()) { onResult(true); return }
        launch(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(), permissions) {
            val ok = isGranted()
            if (!ok && permissions.none { p -> activity.shouldShowRequestPermissionRationale(p) }) {
                // Отказ «навсегда» — системный диалог больше не появится, ведём в настройки.
                overlays.show(ru.spiritus.android.ui.kit.Dialog(activity, null, activity.getString(deniedText), buttons = listOf(
                    activity.getString(R.string.common_cancel) to { true },
                    activity.getString(R.string.perm_open_settings) to { AppPermissions.openAppSettings(activity); true },
                )))
            }
            onResult(ok)
        }
    }

    companion object {
        private const val KEY_STACK = "nav_stack"
        private const val KEY_WELCOME = "welcome_done"
    }
}
