package ru.spiritus.android.ui

import ru.spiritus.android.R
import ru.spiritus.android.data.InviteInfo

/** #572: состояние карточки-приглашения. */
enum class InviteCardState { PENDING, ACCEPTED, DECLINED, EXPIRED }

/**
 * #572: что показать на карточке: подпись типа, кнопки (только адресату с PENDING) или строку статуса.
 * Все тексты — ресурсы клиента (сервер шлёт только название в body).
 */
data class InviteCardModel(
    val state: InviteCardState,
    val channel: Boolean,
    /** Подпись над названием: «Приглашение в канал/группу». */
    val typeLabel: Int,
    /** Кнопки «Подписаться/Вступить» и «Отклонить» видны. */
    val showActions: Boolean,
    /** Текст кнопки принятия (null — кнопок нет). */
    val acceptLabel: Int?,
    /** Строка статуса вместо кнопок (null — кнопки). */
    val statusLabel: Int?,
    /** Админ канала — дописываем роль. */
    val asAdmin: Boolean,
)

fun inviteCardState(status: String?): InviteCardState = when (status?.uppercase()) {
    "ACCEPTED" -> InviteCardState.ACCEPTED
    "DECLINED", "REJECTED" -> InviteCardState.DECLINED
    "EXPIRED" -> InviteCardState.EXPIRED
    else -> InviteCardState.PENDING
}

/** [selfId] — текущий пользователь; адресат — [InviteInfo.inviteeId]. Отправитель кнопок не видит. */
fun inviteCardModel(info: InviteInfo, selfId: String?): InviteCardModel {
    val state = inviteCardState(info.status)
    val channel = info.chatType.equals("CHANNEL", ignoreCase = true)
    val invitee = selfId != null && selfId == info.inviteeId
    val actions = invitee && state == InviteCardState.PENDING
    val status: Int? = when (state) {
        InviteCardState.PENDING -> if (invitee) null else R.string.invite_status_waiting
        InviteCardState.ACCEPTED -> when {
            !invitee -> R.string.invite_status_accepted
            channel -> R.string.invite_status_subscribed
            else -> R.string.invite_status_joined
        }
        InviteCardState.DECLINED -> R.string.invite_status_declined
        InviteCardState.EXPIRED -> R.string.invite_status_expired
    }
    return InviteCardModel(
        state = state,
        channel = channel,
        typeLabel = if (channel) R.string.invite_type_channel else R.string.invite_type_group,
        showActions = actions,
        acceptLabel = if (!actions) null else if (channel) R.string.invite_action_subscribe else R.string.invite_action_join,
        statusLabel = status,
        asAdmin = channel && info.role.equals("ADMIN", ignoreCase = true),
    )
}
