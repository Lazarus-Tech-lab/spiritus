package ru.spiritus.android.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/**
 * Предупреждение о проблеме с сертификатом или о подключении по HTTP над экранами.
 * Скрытие запоминается по серверу и «подписи» проблемы (отпечатку), поэтому баннер
 * возвращается только при реальной смене сертификата. Самоподписанный сертификат с
 * закреплённым отпечатком — штатный режим (CLAUDE.md, правило 4), баннера нет.
 */
class CertBanner(context: Context, private val vm: MainViewModel, private val onDetails: () -> Unit) {
    private val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
    private lateinit var label: android.widget.TextView
    private var signature: String? = null
    private var serverId: String? = null

    /** Показывать ли баннер в текущей фазе (до входа и после). */
    var visibleIn: Boolean = false
        set(value) { field = value; refresh() }

    val view: LinearLayout = context.hbox {
        visibility = View.GONE
        pad(16.dp, 6.dp, 4.dp, 6.dp)
        themed { p -> setBackgroundColor(ru.spiritus.android.ui.kit.blend(p.danger, p.bg, 0.85f)) }
        insetsPadding(top = true)
        icon(R.drawable.ic_warning, 20.dp, { it.danger })
        label = text(null, Type.Subtitle) {
            color { it.text }
            pad(12.dp, 0, 8.dp, 0)
        }
        label.weight = 1f
        text(context.getString(R.string.cert_details), Type.Tab) {
            color { it.link }
            pad(12.dp, 10.dp)
            clickable(8f.dp) { onDetails() }
        }
        iconButton(R.drawable.ic_close, context.getString(R.string.cert_dismiss)) {
            val id = serverId ?: return@iconButton
            prefs.edit().putString("cert_dismissed_$id", signature).apply()
            refresh()
        }
    }

    init {
        val owner = context as LifecycleOwner
        owner.lifecycleScope.launch {
            combine(vm.currentServer, vm.api.certMonitor.infos) { s, _ -> s }.collect { refresh() }
        }
    }

    private fun refresh() {
        val s = vm.currentServer.value
        val mon = vm.api.certMonitor
        if (s == null || !visibleIn) { view.visible = false; return }
        val problems = mon.problemsForUrl(s.apiUrl) + mon.problemsForUrl(s.sseUrl)
        val cleartext = mon.isCleartext(s.apiUrl) || mon.isCleartext(s.sseUrl)
        if (problems.isEmpty() && !cleartext) { view.visible = false; return }
        val sig = problems.sortedBy { it.name }.joinToString(",") +
            "|" + (mon.infoForUrl(s.apiUrl)?.fingerprintSha256 ?: "") +
            "|" + (mon.infoForUrl(s.sseUrl)?.fingerprintSha256 ?: "") +
            "|" + if (cleartext) "http" else "tls"
        signature = sig
        serverId = s.id
        if (prefs.getString("cert_dismissed_${s.id}", null) == sig) { view.visible = false; return }
        label.setText(if (cleartext && problems.isEmpty()) R.string.cert_http_banner_text else R.string.cert_banner_text)
        view.visible = true
    }
}
