package ru.spiritus.android.ui.auth

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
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
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.normalizeServerUrl
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.topBar
import java.util.UUID

/** Колонка формы по центру (ширина до 440 dp) на фоне экрана. */
private fun AppScreen.form(title: String?, onBack: (() -> Unit)?, body: LinearLayout.() -> Unit): View = context.vbox {
    bg { it.bg }
    if (title != null || onBack != null) topBar(title ?: "", onBack)
    val scroll = ScrollView(context).apply { isFillViewport = true }
    addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
    scroll.addView(context.vbox {
        gravity = Gravity.CENTER_HORIZONTAL
        pad(24.dp, if (title == null) 48.dp else 16.dp, 24.dp, 24.dp)
        insetsPadding(top = title == null && onBack == null, bottom = true, ime = true)
        vbox(minOf(context.resources.displayMetrics.widthPixels - 48.dp, 440.dp), WRAP) { body() }
    })
}

/** Логотип-знак: круг фирменного цвета с буквой S. */
private fun LinearLayout.logo() = text("S", Type.Screen) {
    gravity = Gravity.CENTER
    textSize = 40f
    themed { p -> background = oval(p.brand); setTextColor(p.onBrand) }
    layoutGravity = Gravity.CENTER_HORIZONTAL
    (layoutParams as LinearLayout.LayoutParams).apply { width = 88.dp; height = 88.dp }
}

/** Приветствие: логотип, слоган, «Начать», выбор языка. */
class WelcomeScreen(private val onStart: () -> Unit) : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false
    private lateinit var lang: TextView

    override fun build(): View = form(null, null) {
        logo()
        text(string(R.string.app_name), Type.Screen) { layoutGravity = Gravity.CENTER_HORIZONTAL; margins(top = 20.dp) }
        text(string(R.string.welcome_tagline), Type.Body, MATCH) { gravity = Gravity.CENTER; color { it.muted }; margins(top = 8.dp, bottom = 32.dp) }
        // #353: кнопка на всю ширину формы (была по содержимому и прижималась влево).
        button(string(R.string.welcome_start)) { onStart() }.also { (it.layoutParams as LinearLayout.LayoutParams).width = MATCH }
        lang = text(null, Type.Tab) {
            layoutGravity = Gravity.CENTER_HORIZONTAL; color { it.link }; pad(16.dp, 14.dp); margins(top = 12.dp)
            clickable(16f.dp) { pickLanguage() }
        }
    }

    override fun onShown() { vm.language.watch { lang.text = string(R.string.settings_language) + ": " + label(it) } }

    private fun label(l: String) = string(when (l) { "ru" -> R.string.language_ru; "en" -> R.string.language_en; else -> R.string.language_system })

    private fun pickLanguage() {
        val ids = listOf("system", "ru", "en")
        app.overlays.choose(context, string(R.string.settings_language), ids.map { label(it) }, ids.indexOf(vm.language.value)) { vm.setLanguage(ids[it]) }
    }
}

/** Выбор сервера: сохранённые серверы (выбрать, изменить, удалить) и новый адрес с проверкой связи. */
class ServerScreen(private val showBack: Boolean, private val onReady: () -> Unit, private val onBack: () -> Unit) : AppScreen() {
    override val dest: Dest? get() = if (showBack) Dest.ServerManage else null
    override val swipeBack: Boolean get() = showBack
    private lateinit var saved: LinearLayout
    private lateinit var url: EditText
    private lateinit var error: TextView
    private lateinit var connect: TextView
    private lateinit var anyway: TextView
    private lateinit var formTitle: TextView
    private var editingId: String? = null
    private var pending: ServerConfig? = null
    private var busy = false

    override fun build(): View = form(if (showBack) string(R.string.settings_server) else null, if (showBack) ({ onBack() }) else null) {
        if (!showBack) {
            text(string(R.string.server_title), Type.Screen, MATCH) { gravity = Gravity.CENTER }
            text(string(R.string.server_subtitle), Type.Body, MATCH) { gravity = Gravity.CENTER; color { it.muted }; margins(top = 8.dp, bottom = 16.dp) }
        }
        saved = vbox(MATCH, WRAP)
        formTitle = text(string(R.string.server_add_title), Type.Section, MATCH) { color { it.link }; margins(top = 16.dp, bottom = 8.dp) }
        url = add(textField(context, string(R.string.server_api_url_hint)), MATCH, 48.dp) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> connect(false); true }
        }
        error = text(null, Type.Preview, MATCH) { color { it.danger }; visibility = View.GONE; margins(top = 8.dp) }
        connect = button(string(R.string.server_connect)) { connect(false) }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 16.dp }
        anyway = button(string(R.string.server_connect), filled = false) { connect(true) }.also {
            (it.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp; it.visibility = View.GONE
        }
        button(string(R.string.server_emulator_preset), filled = false) { url.setText("http://10.0.2.2:8080"); error.visible = false }
            .also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 8.dp }
    }

    override fun onShown() {
        vm.servers.watch { render(it) }
        // #51: адрес из ссылки spiritus://connect — подставляем в поле, подключается пользователь сам.
        // watch — и для ссылки, пришедшей, пока форма уже открыта (singleTask → onNewIntent).
        val act = context as? ru.spiritus.android.MainActivity ?: return
        act.pendingServerUrl.watch { u -> if (u != null) { url.setText(u); act.pendingServerUrl.value = null } }
    }

    private fun render(list: List<ServerConfig>) {
        saved.removeAllViews()
        if (list.isEmpty()) return
        val current = vm.currentServer.value?.id
        saved.settingsGroup(string(R.string.server_saved)) {
            for (s in list) settingsRow(s.hostLabel(), if (s.id == current) string(R.string.server_current) else "›", s.apiUrl) {
                app.overlays.show(Sheet(context, s.hostLabel(), listOf(
                    MenuItem(string(R.string.server_switch), R.drawable.ic_check) { apply(s) },
                    MenuItem(string(R.string.server_edit_title), R.drawable.ic_edit) {
                        editingId = s.id; url.setText(s.apiUrl); formTitle.text = string(R.string.server_edit_title)
                    },
                    MenuItem(string(R.string.common_delete), R.drawable.ic_trash, danger = true) {
                        app.overlays.confirm(context, string(R.string.common_delete), string(R.string.server_delete_confirm), string(R.string.common_delete), danger = true) {
                            launch { vm.deleteServer(s) }
                        }
                    },
                )))
            }
        }
        Theme.apply(saved)
    }

    private fun apply(s: ServerConfig) = launch {
        vm.upsertServer(s)
        vm.selectServer(s)
        onReady()
        // Из настроек: сервер сменился — к главному экрану.
        if (dest == Dest.ServerManage) app.clearToMain()
    }

    private fun connect(anywayFlag: Boolean) {
        if (busy) return
        val api = normalizeServerUrl(url.text.toString())
        if (api == null) { showError(string(R.string.server_invalid_url)); return }
        val s = ServerConfig(id = editingId ?: UUID.randomUUID().toString(), apiUrl = api, sseUrl = api)
        pending = s
        if (anywayFlag) { apply(s); return }
        busy = true
        connect.alpha = 0.5f
        launch {
            val ok = runCatching { vm.probeServer(api) }.getOrDefault(false)
            busy = false
            connect.alpha = 1f
            if (ok) apply(s) else { showError(string(R.string.server_unreachable)); anyway.visible = true }
        }
    }

    private fun showError(t: String) { error.text = t; error.visible = true }
}

/** Вход и регистрация: ник, имя (регистрация), пароль, имя устройства; проблемы сертификата — ⚠.
 * #492: [addingAccount] — вход новым аккаунтом при уже активном (предупреждение о дубле, отмена). */
class AuthScreen(
    private val onChangeServer: () -> Unit,
    private val onCertProblems: () -> Unit,
    private val onCancel: (() -> Unit)? = null,
    private val addingAccount: Boolean = false,
) : AppScreen() {
    override val dest: Dest? get() = null
    override val swipeBack: Boolean get() = false
    private var register = false
    private var busy = false
    private lateinit var title: TextView
    private lateinit var server: TextView
    private lateinit var username: EditText
    private lateinit var displayName: EditText
    private lateinit var password: EditText
    private lateinit var device: EditText
    private lateinit var error: TextView
    private lateinit var submit: TextView
    private lateinit var toggle: TextView

    override fun build(): View = form(null, null) {
        logo()
        title = text(null, Type.Dialog, MATCH) { gravity = Gravity.CENTER; margins(top = 16.dp) }
        server = text(null, Type.Subtitle, MATCH) { gravity = Gravity.CENTER; margins(top = 4.dp); clickable(8f.dp) { onCertProblems() } }
        text(string(R.string.settings_server), Type.Tab) { layoutGravity = Gravity.CENTER_HORIZONTAL; color { it.link }; pad(12.dp, 8.dp); clickable(12f.dp) { onChangeServer() } }
        username = field(string(R.string.common_username), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD).also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 16.dp }
        displayName = field(string(R.string.auth_display_name), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        password = add(textField(context, string(R.string.auth_password), password = true), MATCH, 48.dp) { margins(top = 10.dp) }
        username.setAutofillHints(View.AUTOFILL_HINT_USERNAME)
        username.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        device = field(string(R.string.auth_device_name), InputType.TYPE_CLASS_TEXT).apply { setText(vm.deviceName) }
        error = text(null, Type.Preview, MATCH) { color { it.danger }; visibility = View.GONE; margins(top = 8.dp) }
        submit = button("") { submit() }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 16.dp }
        toggle = text(null, Type.Tab) {
            layoutGravity = Gravity.CENTER_HORIZONTAL; color { it.link }; pad(16.dp, 14.dp); margins(top = 8.dp)
            clickable(16f.dp) { register = !register; this@AuthScreen.error.visible = false; this@AuthScreen.render() }
        }
        if (addingAccount) {
            // #492: пометка «новый аккаунт» и отмена — текущий аккаунт остаётся на устройстве.
            text(string(R.string.accounts_add_note), Type.Subtitle, MATCH) {
                gravity = Gravity.CENTER; color { it.muted }; margins(top = 8.dp)
            }
            onCancel?.let { cancel ->
                text(string(R.string.common_cancel), Type.Tab) {
                    layoutGravity = Gravity.CENTER_HORIZONTAL; color { it.link }; pad(16.dp, 14.dp); margins(top = 4.dp)
                    clickable(16f.dp) { cancel() }
                }
            }
        }
        render()
    }

    private fun LinearLayout.field(hint: String, type: Int): EditText = add(textField(context, hint), MATCH, 48.dp) {
        inputType = type
        margins(top = 10.dp)
    }

    override fun onShown() {
        vm.currentServer.watch { renderServer() }
        vm.api.certMonitor.infos.watch { renderServer() }
    }

    private fun renderServer() {
        val s = vm.currentServer.value ?: return
        val mon = vm.api.certMonitor
        val warn = (mon.problemsForUrl(s.apiUrl) + mon.problemsForUrl(s.sseUrl)).isNotEmpty() || mon.isCleartext(s.apiUrl)
        server.text = (if (warn) "⚠ " else "") + s.hostLabel()
        server.setTextColor(if (warn) Theme.palette.danger else Theme.palette.muted)
    }

    private fun render() {
        title.text = string(if (register) R.string.auth_register_title else R.string.auth_login_title)
        displayName.visible = register
        password.setAutofillHints(if (register) "newPassword" else View.AUTOFILL_HINT_PASSWORD)
        submit.text = string(if (register) R.string.auth_register_btn else R.string.auth_login_btn)
        toggle.text = string(if (register) R.string.auth_to_login else R.string.auth_to_register)
        submit.alpha = if (busy) 0.5f else 1f
    }

    private fun submit() {
        val u = username.text.toString().trim(); val p = password.text.toString(); val n = displayName.text.toString().trim()
        if (busy || u.isBlank() || p.isBlank() || (register && n.isBlank())) return
        if (addingAccount) {
            // #492: предупреждение, если такой (сервер, пользователь) уже добавлен на устройстве.
            val sid = vm.currentServer.value?.id
            val dup = sid != null && vm.accountsList.value.any { it.serverId == sid && it.username.equals(u, ignoreCase = true) }
            if (dup) {
                error.text = string(R.string.accounts_already_added)
                error.visible = true
            }
        }
        busy = true
        render()
        launch {
            val d = device.text.toString().trim().ifBlank { vm.deviceName }
            val result = if (register) vm.register(u, n, p, d) else vm.login(u, p, d)
            busy = false
            if (!isDestroyed) render()
            // #583: успешный вход/регистрация — система предлагает сохранить пароль в менеджере паролей.
            result.onSuccess { context.getSystemService(android.view.autofill.AutofillManager::class.java)?.commit() }
            result.onFailure { e ->
                error.text = if (e is ApiException && e.status == 401 && !register) string(R.string.auth_wrong_credentials) else apiErrorText(context, e)
                error.visible = true
            }
        }
    }
}
