package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// #7/#85: настройки уведомлений конкретного чата и закреплённое сообщение в шапке.
// Вынесено из ChatScreens.kt по образцу ChatReply.kt / ChatSelection.kt.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse

/**
 * #85: уведомления конкретного чата. [onMute] с muted=true ставит mute до until (null — навсегда),
 * с muted=false снимает. Переключатели применяются сразу.
 */
@Composable
internal fun ChatNotificationDialog(
    chat: ChatResponse,
    onDismiss: () -> Unit,
    onMute: (muted: Boolean, until: String?) -> Unit,
    onTogglePreview: (Boolean) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onToggleVibrate: (Boolean) -> Unit
) {
    val now = java.time.Instant.now()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_notifications)) },
        text = {
            Column {
                if (chat.isMuted(now)) {
                    DialogRow(Icons.Filled.Notifications, stringResource(R.string.chat_mute_off)) {
                        onMute(false, null)
                    }
                } else {
                    val options = listOf(
                        60L to R.string.chat_mute_1h,
                        8 * 60L to R.string.chat_mute_8h,
                        24 * 60L to R.string.chat_mute_1d
                    )
                    for ((minutes, label) in options) {
                        DialogRow(Icons.Filled.NotificationsOff, stringResource(label)) {
                            onMute(true, now.plusSeconds(minutes * 60).toString())
                        }
                    }
                    DialogRow(Icons.Filled.NotificationsOff, stringResource(R.string.chat_mute_forever)) {
                        onMute(true, null)
                    }
                }
                SwitchRow(stringResource(R.string.chat_notify_preview), chat.notifyPreview, onTogglePreview)
                SwitchRow(stringResource(R.string.chat_notify_sound), chat.notifySound, onToggleSound)
                SwitchRow(stringResource(R.string.chat_notify_vibrate), chat.notifyVibrate, onToggleVibrate)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** #7: закреплённое сообщение в шапке чата — тап ведёт к нему, × снимает закрепление. */
@Composable
internal fun PinnedMessageBar(message: MessageResponse, onClick: () -> Unit, onUnpin: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.PushPin, contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    stringResource(R.string.chat_pinned_message),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    message.body?.takeIf { it.isNotBlank() }
                        ?.let { TextStyles.strip(it) } ?: stringResource(R.string.chat_attachment),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onUnpin) {
                Icon(
                    Icons.Filled.Close, contentDescription = stringResource(R.string.chat_unpin_message),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
