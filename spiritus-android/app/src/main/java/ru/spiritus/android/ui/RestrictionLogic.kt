package ru.spiritus.android.ui

import android.content.Context
import java.util.Locale
import ru.spiritus.android.R
import ru.spiritus.android.data.ParticipantRestrictions

/** #752: вид отправки, который может быть запрещён ботом-админом (restrictChatMember). */
enum class RestrictionKind { MESSAGES, MEDIA, POLLS, OTHER }

/** Запрещён ли этот вид отправки. Запрет текста закрывает всё остальное. */
fun restrictionBlocks(r: ParticipantRestrictions, kind: RestrictionKind): Boolean = when {
    !r.canSendMessages -> true
    kind == RestrictionKind.MEDIA -> !r.canSendMedia
    kind == RestrictionKind.POLLS -> !r.canSendPolls
    kind == RestrictionKind.OTHER -> !r.canSendOther
    else -> false
}

private fun untilText(r: ParticipantRestrictions): String? =
    r.untilDate?.let { formatDateOnly(it, Locale.getDefault()) }?.takeIf { it.isNotEmpty() }

/** Причина для поля ввода/тоста. */
fun restrictionText(context: Context, kind: RestrictionKind, r: ParticipantRestrictions): String {
    if (!r.canSendMessages) {
        val until = untilText(r)
        return if (until != null) context.getString(R.string.restricted_messages_until, until) else context.getString(R.string.restricted_messages)
    }
    return context.getString(when (kind) {
        RestrictionKind.MEDIA -> R.string.restricted_media
        RestrictionKind.POLLS -> R.string.restricted_polls
        RestrictionKind.OTHER -> R.string.restricted_other
        RestrictionKind.MESSAGES -> R.string.restricted_messages
    })
}

/** Подпись участника в «Информации о чате». */
fun restrictedLabel(context: Context, r: ParticipantRestrictions): String {
    val until = untilText(r)
    return if (until != null) context.getString(R.string.restricted_until_label, until) else context.getString(R.string.restricted_label)
}
