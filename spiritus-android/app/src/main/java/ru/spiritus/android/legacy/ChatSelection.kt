package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Мультивыбор сообщений (#10): шапка режима выбора с пересылкой и удалением.
// Вынесено из ChatScreens.kt по образцу ChatReply.kt / ChatReactions.kt.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.data.MessageResponse

/** Шапка режима выбора: закрыть, «Выбрано: N», переслать, удалить. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionTopBar(
    count: Int,
    canForward: Boolean,
    canDelete: Boolean,
    onClose: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit
) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
            }
        },
        title = { Text(stringResource(R.string.chat_selected_count, count)) },
        actions = {
            if (canForward) {
                IconButton(onClick = onForward) {
                    Icon(Icons.Filled.Forward, contentDescription = stringResource(R.string.chat_forward))
                }
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
                }
            }
        }
    )
}

/** #101: нижняя панель при одном выбранном сообщении — быстрые реакции и доступные действия. */
@Composable
internal fun SelectionActionBar(
    msg: MessageResponse,
    context: MessageActionContext,
    onAction: (MessageAction) -> Unit,
    onReact: (String) -> Unit,
    reactionRecents: List<String> = emptyList()
) {
    val actions = availableMessageActions(msg, context)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (!msg.deleted) {
                QuickReactionsRow(mine = msg.myReaction, recents = reactionRecents, onPick = onReact)
            }
            if (actions.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (action in actions) {
                        val label = when (action) {
                            MessageAction.REPLY -> stringResource(R.string.chat_reply)
                            MessageAction.QUOTE -> stringResource(R.string.chat_quote)
                            MessageAction.EDIT -> stringResource(R.string.common_edit)
                            MessageAction.COPY -> stringResource(R.string.chat_copy)
                            MessageAction.PIN -> stringResource(
                                if (context.pinned) R.string.chat_unpin_message else R.string.chat_pin_message
                            )
                            MessageAction.RECEIPTS -> stringResource(R.string.read_receipts_title)
                            MessageAction.REACTIONS -> stringResource(
                                R.string.reactions_menu_row, msg.reactions.sumOf { it.count }
                            )
                            MessageAction.SAVE_MEDIA -> stringResource(R.string.action_download)
                            MessageAction.OPEN_MEDIA -> stringResource(R.string.chat_open_file)
                        }
                        val icon = when (action) {
                            MessageAction.REPLY -> Icons.AutoMirrored.Filled.Reply
                            MessageAction.QUOTE -> Icons.Filled.FormatQuote
                            MessageAction.EDIT -> Icons.Filled.Edit
                            MessageAction.COPY -> Icons.Filled.Send
                            MessageAction.PIN -> Icons.Filled.PushPin
                            MessageAction.RECEIPTS -> Icons.Filled.DoneAll
                            MessageAction.REACTIONS -> Icons.Filled.Mood
                            MessageAction.SAVE_MEDIA -> Icons.Filled.Download
                            MessageAction.OPEN_MEDIA -> Icons.Filled.OpenInNew
                        }
                        Column(
                            Modifier.clickable { onAction(action) }.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
