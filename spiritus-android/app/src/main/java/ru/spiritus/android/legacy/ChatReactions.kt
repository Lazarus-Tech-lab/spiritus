package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount

/*
 * Реакции на сообщения (#9): чипы под пузырём, быстрый ряд в меню сообщения, двойной тап — 👍.
 * У пользователя одна реакция на сообщение: выбор другой заменяет прежнюю, тап по своей — снимает.
 */

/** Быстрые реакции в меню сообщения; первая — та, что ставится двойным тапом. */
internal val QUICK_REACTIONS = listOf("👍", "❤️", "🔥", "🥰", "👏", "😁", "😂", "😮", "😢", "👎", "🎉", "🤩", "🤔", "🤯")

/** Недавние [recents] первыми, затем остальные из [base] без дублей. */
internal fun sortedQuickReactions(recents: List<String>, base: List<String> = QUICK_REACTIONS): List<String> {
    val rec = recents.filter { it in base }.distinct()
    return rec + base.filter { it !in recents }
}

/** Что сделать по выбору [emoji]: null — снять мою реакцию, иначе поставить. */
internal fun MessageResponse.reactionAfterPick(emoji: String): String? =
    if (myReaction == emoji) null else emoji

/**
 * Оптимистичное применение реакции к сообщению — чтобы чип отозвался сразу, до ответа сервера.
 * [emoji] null — снять мою реакцию.
 */
internal fun MessageResponse.withMyReaction(emoji: String?): MessageResponse {
    val old = myReaction
    if (old == emoji) return this
    var list = reactions
    if (old != null) {
        list = list.mapNotNull { r ->
            if (r.emoji != old) r else if (r.count <= 1) null else r.copy(count = r.count - 1, mine = false)
        }
    }
    if (emoji != null) {
        list = if (list.any { it.emoji == emoji }) {
            list.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it }
        } else {
            list + ReactionCount(emoji, 1, true)
        }
    }
    return copy(reactions = list)
}

/** Чипы реакций под пузырём: «👍 2»; моя — с рамкой цвета темы. Тап — поставить/снять, долгое — кто поставил (#59). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReactionChips(
    reactions: List<ReactionCount>,
    alignEnd: Boolean,
    onToggle: (String) -> Unit,
    onShowUsers: ((String) -> Unit)? = null
) {
    if (reactions.isEmpty()) return
    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, if (alignEnd) Alignment.End else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (r in reactions) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (r.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = if (r.mine) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .then(
                        // Один обработчик: два clickable подряд могли бы переключить реакцию дважды.
                        if (onShowUsers != null) Modifier.combinedClickable(
                            onClick = { onToggle(r.emoji) },
                            onLongClick = { onShowUsers(r.emoji) }
                        ) else Modifier.clickable { onToggle(r.emoji) }
                    )
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(r.emoji, fontSize = 15.sp)
                    if (r.count > 1 || !r.mine) {
                        Text(
                            " ${r.count}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (r.mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** Ряд быстрых реакций в меню сообщения; моя подсвечена, недавние — первыми. */
@Composable
internal fun QuickReactionsRow(mine: String?, recents: List<String> = emptyList(), onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (emoji in sortedQuickReactions(recents)) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .clickable { onPick(emoji) }
                    .semantics { contentDescription = emoji },
                contentAlignment = Alignment.Center
            ) {
                if (emoji == mine) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(34.dp)) {}
                }
                Text(emoji, fontSize = 22.sp)
            }
        }
    }
}
