package ru.spiritus.android.ui.home

import android.annotation.SuppressLint
import android.content.Context
import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.core.AccountConfig
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.menuRow
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.AvatarView

/** #585: имя аккаунта для списков (displayName или @ник). */
fun accountName(a: AccountConfig) = a.displayName.ifBlank { "@" + a.username }

/**
 * #612: id текущего аккаунта. Если `activeAccountId` не задан — ищем по вошедшему пользователю и серверу,
 * чтобы текущий аккаунт не был кликабелен («переключить» на самого себя).
 */
fun currentAccountId(vm: ru.spiritus.android.ui.MainViewModel): String? =
    vm.activeAccountId.value ?: vm.selfUser.value?.let { me ->
        val serverId = vm.currentServer.value?.id
        vm.accountsList.value.firstOrNull { it.userId == me.id && (serverId == null || it.serverId == serverId) }?.id
    }

/** #612: подпись пустого списка аккаунтов (как в `AccountsScreen`). */
fun LinearLayout.accountsEmptyHint() {
    text(context.getString(R.string.accounts_empty), Type.Preview, MATCH) { color { it.muted }; pad(18.dp, 8.dp, 18.dp, 8.dp) }
}

/**
 * #585: строка аккаунта — аватар, имя, «@ник · сервер», у активного галочка.
 * Тап по неактивному — переключение с подтверждением через существующий механизм #492.
 */
fun LinearLayout.accountRow(owner: AppScreen, a: AccountConfig, active: Boolean, afterPick: () -> Unit = {}): LinearLayout {
    val vm = owner.vm
    val srv = vm.servers.value.firstOrNull { it.id == a.serverId }
    val server = srv?.hostLabel() ?: a.serverId
    // #612: аватар аккаунта — относительный путь от адреса его сервера (не обязательно текущего).
    val avatarUrl = a.avatarUrl?.takeIf { it.isNotBlank() }?.let {
        if (it.startsWith("http://") || it.startsWith("https://")) it
        else srv?.apiUrl?.trimEnd('/')?.let { base -> base + it }
    }
    return hbox {
        minimumHeight = 60.dp
        pad(18.dp, 6.dp, 18.dp, 6.dp)
        gravity = android.view.Gravity.CENTER_VERTICAL
        add(AvatarView(context, 40.dp).also { it.set(accountName(a), a.userId, avatarUrl, owner.scope) }, 40.dp, 40.dp)
        vbox(0, WRAP) {
            weight = 1f
            margins(start = 14.dp)
            text(accountName(a), Type.Body) { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            text("@${a.username} · $server", Type.Subtitle) {
                color { it.muted }
                margins(top = 2.dp)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        }
        if (active) icon(R.drawable.ic_check, 22.dp, { it.accent })
        contentDescription = accountName(a)
        if (!active) clickable {
            afterPick()
            owner.app.overlays.confirm(
                context,
                context.getString(R.string.accounts_switch_confirm, accountName(a)),
                null,
                context.getString(R.string.accounts_switch),
            ) { owner.launch { vm.switchAccount(a) } }
        }
    }
}

/** #585: «Добавить аккаунт» — форма входа поверх main-фазы (как в `AccountsScreen`). */
fun addAccountItem(owner: AppScreen, afterPick: () -> Unit = {}) = MenuItem(
    owner.context.getString(R.string.accounts_add), R.drawable.ic_person_add,
) { afterPick(); owner.vm.beginAddAccount() }

/**
 * #585: нижний лист переключения аккаунтов (долгое нажатие на вкладку «Профиль»).
 * Показывается и при одном аккаунте — тогда доступно «Добавить аккаунт».
 */
@SuppressLint("ViewConstructor")
class AccountsSheet(context: Context, private val owner: AppScreen) : Sheet(context, context.getString(R.string.accounts_title)) {
    override fun buildBody(column: LinearLayout) {
        val vm = owner.vm
        val activeId = currentAccountId(vm)
        val list = vm.accountsList.value
        if (list.isEmpty()) column.accountsEmptyHint()
        for (a in list) column.accountRow(owner, a, a.id == activeId) { dismiss() }
        // «Добавить» — обычная строка меню листа; dismiss() вызывает menuRow-обёртка Sheet, здесь делаем сами.
        val add = addAccountItem(owner)
        column.addView(menuRow(context, add, 52.dp, 22.dp, Type.Body) { dismiss(); add.action() }, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}

/** #585: показать лист аккаунтов (телефон — нижняя панель, планшет — rail). */
fun AppScreen.showAccountsSheet() = app.overlays.show(AccountsSheet(context, this))
