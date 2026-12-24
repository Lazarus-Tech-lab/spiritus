package ru.spiritus.android.ui.profile

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.InviteLinkPreview
import ru.spiritus.android.ui.AppHost
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.Dialog

/**
 * #30: диалог превью по ссылке-приглашению. «Вступить» → чат; если уже участник — чат открывается сразу,
 * без диалога. Ошибка 410/404 — «ссылка недействительна».
 */
fun AppHost.showInviteJoin(token: String, scope: CoroutineScope) {
    scope.launch {
        val ctx = context
        val preview: InviteLinkPreview = runCatching { vm.api.invitePreview(token) }.getOrElse {
            toast(if ((it as? ru.spiritus.android.data.ApiException)?.status == 404) ctx.getString(R.string.invite_join_invalid) else apiErrorText(ctx, it))
            return@launch
        }
        if (preview.alreadyMember) { replaceRoot(Dest.Chat(preview.chatId)); return@launch }
        val kind = ctx.getString(if (preview.type == "CHANNEL") R.string.invite_join_channel else R.string.invite_join_group)
        val message = kind + " · " + ctx.getString(R.string.invite_join_members, preview.participantsCount)
        overlays.show(Dialog(ctx, preview.title ?: ctx.getString(R.string.invite_join_title), message, buttons = listOf(
            ctx.getString(R.string.common_cancel) to { true },
            ctx.getString(R.string.invite_join_button) to {
                scope.launch {
                    runCatching { vm.api.joinByInvite(token) }
                        .onSuccess { replaceRoot(Dest.Chat(it.id)) }
                        .onFailure { toast(apiErrorText(ctx, it)) }
                }
                true
            },
        )))
    }
}
