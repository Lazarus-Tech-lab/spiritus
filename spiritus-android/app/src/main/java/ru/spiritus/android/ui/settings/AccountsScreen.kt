package ru.spiritus.android.ui.settings

import android.widget.LinearLayout
import ru.spiritus.android.R
import ru.spiritus.android.core.AccountConfig
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow

/**
 * #492: аккаунты на устройстве — все `(serverId, userId)` с отметкой активного,
 * «Добавить аккаунт» (форма входа поверх main-фазы) и «Выйти» (удаление аккаунта
 * и его ключей) с подтверждением по имени. Тап по неактивному — переключение.
 */
class AccountsScreen : SettingsScreenBase() {
    override val dest: Dest get() = Dest.Accounts
    override val titleRes: Int get() = R.string.accounts_title

    private var accounts: List<AccountConfig> = emptyList()

    override fun onShown() {
        vm.accountsList.watch { list -> accounts = list; rebuild() }
        vm.activeAccountId.watch { rebuild() }
    }

    private fun serverLabel(serverId: String): String =
        vm.servers.value.firstOrNull { it.id == serverId }?.hostLabel() ?: serverId

    private fun nameOf(a: AccountConfig) = a.displayName.ifBlank { "@" + a.username }

    override fun content(col: LinearLayout) {
        val activeId = vm.activeAccountId.value
        col.settingsGroup(string(R.string.accounts_title)) {
            if (accounts.isEmpty()) {
                text(string(R.string.accounts_empty), Type.Preview, MATCH) { color { it.muted }; pad(18.dp, 8.dp, 18.dp, 8.dp) }
            }
            for (a in accounts) {
                val active = a.id == activeId
                settingsRow(
                    nameOf(a),
                    value = if (active) string(R.string.accounts_active) else null,
                    subtitle = "@${a.username} · ${serverLabel(a.serverId)}",
                    onClick = if (active) null else {
                        {
                            // #492: переключение на другой аккаунт (тот же или другой сервер).
                            app.overlays.confirm(
                                context,
                                string(R.string.accounts_switch_confirm, nameOf(a)),
                                null,
                                string(R.string.accounts_switch),
                            ) { launch { vm.switchAccount(a) } }
                        }
                    },
                )
            }
        }
        col.settingsGroup(null) {
            settingsRow(string(R.string.accounts_add)) {
                close()
                vm.beginAddAccount()
            }
        }
        activeId?.let { id ->
            val me = accounts.firstOrNull { it.id == id }
            col.settingsGroup(null) {
                settingsRow(string(R.string.profile_logout), danger = true) {
                    app.overlays.confirm(
                        context,
                        string(R.string.profile_logout),
                        string(R.string.accounts_logout_confirm, me?.let(::nameOf) ?: ""),
                        string(R.string.profile_logout),
                        danger = true,
                    ) {
                        close()
                        launch { vm.logout() }
                    }
                }
            }
        }
    }
}