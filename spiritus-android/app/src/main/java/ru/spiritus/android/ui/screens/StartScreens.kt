package ru.spiritus.android.ui.screens

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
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
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.hideKeyboard
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.normalizeServerUrl
import ru.spiritus.android.ui.widgets.errorLine
import ru.spiritus.android.ui.widgets.labeledField
import ru.spiritus.android.ui.widgets.setOrHide
import java.util.UUID

/* Экраны до входа (#253): сервер, приветствие, вход/регистрация. На планшете колонка — 480 dp по центру. */

private fun AppScreen.startPage(centered: Boolean = false, body: LinearLayout.() -> Unit): View = ScrollView(context).apply {
    isFillViewport = true
    bg { it.bg }
    insetsPadding(top = true, bottom = true, ime = true)
    addView(FrameLayout(context).apply {
        addView(context.vbox {
            pad(24.dp)
            if (centered) gravity = Gravity.CENTER
            body()
        }, FrameLayout.LayoutParams(if (app.isTablet) 480.dp else MATCH, if (centered) MATCH else WRAP, Gravity.CENTER_HORIZONTAL))
    }, FrameLayout.LayoutParams(MATCH, MATCH))
}

/** Выбор и правка серверов. [onBack] = null — первый запуск, возвращаться некуда. */
class ServerScreen(
    override val dest: Dest?,
    private val onBackPressed: ((ServerScreen) -> Unit)?,
    private val onReady: () -> Unit,
) : AppScreen() {
    override val swipeBack: Boolean get() = dest != null
    private var editingId: String? = null
    private var busy = false
    private lateinit var list: LinearLayout
    private lateinit var savedTitle: TextView
    private lateinit var formTitle: TextView
    private lateinit var url: EditText
    private lateinit var error: TextView
    private lateinit var connect: TextView
    private lateinit var saveAnyway: TextView

    override fun onBack(): Boolean {
        val back = onBackPressed ?: return false
        back(this)
        return true
    }

    override fun build(): View = startPage {
        if (onBackPressed != null) iconButton(R.drawable.ic_back, string(R.string.common_back), { it.text }) { onBackPressed.invoke(this@ServerScreen) }
            .margins(start = (-12).dp, top = (-16).dp)
        text(string(R.string.server_title), Type.Screen)
        text(string(R.string.server_subtitle), Type.Body, MATCH) { color { it.muted }; margins(top = 8.dp, bottom = 16.dp) }
        savedTitle = text(string(R.string.server_saved), Type.Section) { color { it.link }; margins(bottom = 8.dp) }
        list = vbox()
        formTitle = text(string(R.string.server_add_title), Type.Section) { color { it.link }; margins(top = 16.dp, bottom = 8.dp) }
        url = labeledField(string(R.string.server_api_url), hint = string(R.string.server_api_url_hint),
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { clearError() }
        url.imeOptions = EditorInfo.IME_ACTION_GO
        url.setOnEditorActionListener { _, _, _ -> connect(false); true }
        button(string(R.string.server_emulator_preset), filled = false) { url.setText("http://10.0.2.2:8080") }
            .apply { layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp } }
        error = errorLine().apply { margins(top = 12.dp) }
        connect = button(string(R.string.server_connect)) { connect(false) }
            .apply { layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 16.dp } }
        saveAnyway = button(string(R.string.redesign_server_save_anyway), filled = false) { connect(true) }
            .apply { layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp }; visible = false }
        vm.servers.watch { renderServers() }
        vm.currentServer.watch { renderServers() }
        vm.api.certMonitor.infos.watch { renderServers() }
    }

    private fun clearError() { error.setOrHide(null); saveAnyway.visible = false }

    private fun renderServers() {
        val servers = vm.servers.value
        savedTitle.visible = servers.isNotEmpty()
        list.removeAllViews()
        for (s in servers) list.hbox {
            themed { p -> background = roundRect(p.surf, 16f.dp) }
            pad(16.dp, 10.dp, 4.dp, 10.dp)
            margins(bottom = 8.dp)
            vbox(0, WRAP) {
                weight = 1f
                text(s.hostLabel(), Type.RowTitle)
                text(s.apiUrl, Type.Subtitle) { color { it.muted }; margins(top = 2.dp) }
                if (vm.currentServer.value?.id == s.id) text(string(R.string.server_current), Type.Section) { color { it.link }; margins(top = 2.dp) }
            }
            val monitor = vm.api.certMonitor
            if ((monitor.problemsForUrl(s.apiUrl) + monitor.problemsForUrl(s.sseUrl)).isNotEmpty()) icon(R.drawable.ic_warning, 22.dp, { it.danger })
            iconButton(R.drawable.ic_edit, string(R.string.server_edit_title)) {
                editingId = s.id
                formTitle.setText(R.string.server_edit_title)
                url.setText(s.apiUrl)
                url.requestFocus()
            }
            iconButton(R.drawable.ic_trash, string(R.string.common_delete)) { confirmDelete(s) }
            setOnClickListener { launch { vm.selectServer(s); onReady() } }
        }
    }

    private fun confirmDelete(s: ServerConfig) =
        app.overlays.confirm(context, s.hostLabel(), string(R.string.server_delete_confirm), string(R.string.common_delete), danger = true) {
            launch { vm.deleteServer(s) }
            if (editingId == s.id) { editingId = null; formTitle.setText(R.string.server_add_title); url.setText("") }
        }

    private fun connect(force: Boolean) {
        if (busy) return
        // События (SSE) в штатной установке идут с того же адреса (через nginx) — отдельного поля нет.
        val normalized = normalizeServerUrl(url.text.toString())
        if (normalized == null) { error.setOrHide(string(R.string.server_invalid_url)); saveAnyway.visible = false; return }
        hideKeyboard(url)
        val server = ServerConfig(editingId ?: UUID.randomUUID().toString(), normalized, normalized)
        clearError()
        setBusy(true)
        launch {
            val ok = force || runCatching { vm.probeServer(normalized) }.getOrDefault(false)
            if (ok) {
                vm.upsertServer(server)
                vm.selectServer(server)
                setBusy(false)
                onReady()
            } else {
                setBusy(false)
                error.setOrHide(string(R.string.server_unreachable))
                saveAnyway.visible = true
            }
        }
    }

    private fun setBusy(b: Boolean) {
        busy = b
        connect.isEnabled = !b
        connect.alpha = if (b) 0.6f else 1f
        connect.setText(if (b) R.string.common_loading else R.string.server_connect)
    }
}

/** Приветствие: логотип, слоган, «Начать общение», выбор языка. */
class WelcomeScreen(private val onStart: () -> Unit) : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false

    override fun build(): View = startPage(centered = true) {
        add(TextView(context), 112.dp, 112.dp) {
            text = "💬"
            textSize = 52f
            gravity = Gravity.CENTER
            themed { p -> background = oval(p.brand) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        text(string(R.string.app_name), Type.Screen) { textSize = 32f; margins(top = 24.dp) }
        text(string(R.string.welcome_tagline), Type.Body) { color { it.muted }; margins(top = 6.dp, bottom = 40.dp) }
        button(string(R.string.welcome_start)) { onStart() }.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        val lang = button("", filled = false) { pickLanguage() }
        lang.layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp }
        vm.language.watch { lang.text = string(R.string.settings_language) + ": " + string(languageLabelRes(it)) }
    }

    private fun pickLanguage() = app.overlays.choose(context, string(R.string.settings_language),
        LANGUAGES.map { string(languageLabelRes(it)) }, LANGUAGES.indexOf(vm.language.value)) { vm.setLanguage(LANGUAGES[it]) }
}

val LANGUAGES = listOf("system", "ru", "en")
fun languageLabelRes(id: String): Int = when (id) {
    "ru" -> R.string.language_ru
    "en" -> R.string.language_en
    else -> R.string.language_system
}

/** Вход и регистрация. */
class AuthScreen(private val onChangeServer: () -> Unit) : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false
    private var register = false
    private var busy = false
    private lateinit var title: TextView
    private lateinit var hostLabel: TextView
    private lateinit var warn: View
    private lateinit var username: EditText
    private lateinit var displayName: EditText
    private lateinit var password: EditText
    private lateinit var device: EditText
    private lateinit var error: TextView
    private lateinit var submit: TextView
    private lateinit var toggle: TextView

    override fun build(): View = startPage {
        text(string(R.string.app_name), Type.Screen) { textSize = 30f }
        title = text("", Type.Dialog) { margins(top = 8.dp) }
        hbox {
            margins(top = 8.dp, bottom = 8.dp)
            hostLabel = text("", Type.Preview) { weight = 1f; color { it.muted } }
            warn = iconButton(R.drawable.ic_warning, string(R.string.cert_details), { it.danger }) { app.showCertDetails() }
            text(string(R.string.settings_server), Type.Tab) { color { it.link }; pad(14.dp, 14.dp); clickable(20f.dp) { onChangeServer() } }
        }
        username = labeledField(string(R.string.common_username), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) { changed() }
        displayName = labeledField(string(R.string.auth_display_name), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS) { changed() }
        password = labeledField(string(R.string.auth_password), inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) { changed() }
        device = labeledField(string(R.string.auth_device_name), vm.deviceName)
        for (f in listOf(username, displayName, password, device)) (f.parent as View).margins(top = 12.dp)
        username.setAutofillHints(View.AUTOFILL_HINT_USERNAME)
        password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
        password.imeOptions = EditorInfo.IME_ACTION_DONE
        password.setOnEditorActionListener { _, _, _ -> submit(); true }
        error = errorLine().apply { margins(top = 12.dp) }
        submit = button("") { submit() }.apply { layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 20.dp } }
        toggle = text("", Type.Tab, MATCH) {
            gravity = Gravity.CENTER
            color { it.link }
            pad(16.dp)
            margins(top = 8.dp)
            clickable(24f.dp) { register = !register; this@AuthScreen.error.setOrHide(null); render() }
        }
        render()
        vm.currentServer.watch { renderServer() }
        vm.api.certMonitor.infos.watch { renderServer() }
    }

    private fun renderServer() {
        val s = vm.currentServer.value
        hostLabel.text = s?.hostLabel().orEmpty()
        val m = vm.api.certMonitor
        warn.visible = s != null && ((m.problemsForUrl(s.apiUrl) + m.problemsForUrl(s.sseUrl)).isNotEmpty() || m.isCleartext(s.apiUrl))
    }

    private fun changed() { error.setOrHide(null); if (::toggle.isInitialized) render() }

    private fun ready() = username.text.isNotBlank() && password.text.isNotBlank() && (!register || displayName.text.isNotBlank())

    private fun render() {
        title.setText(if (register) R.string.auth_register_title else R.string.auth_login_title)
        (displayName.parent as View).visible = register
        submit.setText(if (busy) R.string.common_loading else if (register) R.string.auth_register_btn else R.string.auth_login_btn)
        toggle.setText(if (register) R.string.auth_to_login else R.string.auth_to_register)
        submit.isEnabled = !busy && ready()
        submit.alpha = if (submit.isEnabled) 1f else 0.5f
    }

    private fun submit() {
        if (busy || !ready()) return
        hideKeyboard(password)
        busy = true
        render()
        launch {
            val u = username.text.toString(); val p = password.text.toString(); val d = device.text.toString()
            val result = if (register) vm.register(u, displayName.text.toString(), p, d) else vm.login(u, p, d)
            busy = false
            render()
            result.exceptionOrNull()?.let { e ->
                error.setOrHide(if (e is ApiException && e.status == 401 && !register) string(R.string.auth_wrong_credentials) else apiErrorText(context, e))
            }
        }
    }
}
