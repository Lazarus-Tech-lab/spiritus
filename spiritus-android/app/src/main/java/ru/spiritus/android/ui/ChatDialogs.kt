package ru.spiritus.android.ui

// Диалоги экрана чата: меню сообщения, правка, подтверждение удаления, «кто прочитал».
// Вынесено из ChatScreen (задача #3), поведение не менялось.

import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReadReceiptsResponse
import ru.spiritus.android.ui.components.apiErrorText
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.rememberLocale

/** Долгое нажатие на сообщение: правка, удаление, пересылка, прочтения, копирование. */
@Composable
internal fun MessageActionsDialog(
    msg: MessageResponse,
    isOwn: Boolean,
    chatType: String?,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onForward: () -> Unit,
    onReceipts: () -> Unit,
    onCopy: () -> Unit,
    onReply: (() -> Unit)? = null,
    onReact: ((String) -> Unit)? = null,
    /** Кто поставил реакцию (#59): строка «Реакции: N» в меню. */
    onShowReactions: (() -> Unit)? = null,
    /** Мультивыбор (#10): войти в режим выбора с этого сообщения. */
    onSelect: (() -> Unit)? = null,
    /** #7: закрепить/открепить сообщение в шапке чата ([pinned] — уже закреплено). */
    onPin: (() -> Unit)? = null,
    pinned: Boolean = false,
    /** #42: действия с медиа переехали сюда из ⋮ на вложениях. */
    onSaveMedia: (() -> Unit)? = null,
    onOpenMedia: (() -> Unit)? = null,
) {
    val locale = rememberLocale()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(formatFullDateTime(msg.createdAt, locale)) },
        text = {
            Column {
                if (onReact != null && !msg.deleted) {
                    QuickReactionsRow(mine = msg.myReaction, onPick = onReact)
                }
                if (onShowReactions != null && !msg.deleted && msg.reactions.isNotEmpty()) {
                    val total = msg.reactions.sumOf { it.count }
                    DialogRow(Icons.Filled.Mood, stringResource(R.string.reactions_menu_row, total), onShowReactions)
                }
                if (onReply != null && !msg.deleted) {
                    DialogRow(Icons.AutoMirrored.Filled.Reply, stringResource(R.string.chat_reply), onReply)
                }
                if (isOwn && !msg.deleted && chatType != "SECRET") {
                    DialogRow(Icons.Filled.Edit, stringResource(R.string.common_edit), onEdit)
                }
                if (isOwn && !msg.deleted) {
                    DialogRow(Icons.Filled.Delete, stringResource(R.string.common_delete), onDelete)
                }
                if (!msg.deleted && chatType != "SECRET" && msg.nonce == null) {
                    DialogRow(Icons.Filled.Forward, stringResource(R.string.chat_forward), onForward)
                }
                if (onSelect != null && !msg.deleted) {
                    DialogRow(Icons.Filled.Check, stringResource(R.string.chat_select), onSelect)
                }
                if (onPin != null && !msg.deleted) {
                    DialogRow(
                        Icons.Filled.PushPin,
                        stringResource(if (pinned) R.string.chat_unpin_message else R.string.chat_pin_message),
                        onPin
                    )
                }
                if (isOwn && !msg.deleted && chatType != "SELF") {
                    DialogRow(Icons.Filled.DoneAll, stringResource(R.string.read_receipts_title), onReceipts)
                }
                if (onSaveMedia != null && !msg.deleted && msg.attachments.isNotEmpty()) {
                    DialogRow(Icons.Filled.Download, stringResource(R.string.action_download), onSaveMedia)
                }
                if (onOpenMedia != null && !msg.deleted && msg.attachments.size == 1) {
                    DialogRow(Icons.Filled.OpenInNew, stringResource(R.string.chat_open_file), onOpenMedia)
                }
                if (!msg.body.isNullOrBlank()) {
                    DialogRow(Icons.Filled.Send, stringResource(R.string.chat_copy), onCopy)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

/** Правка текста сообщения; [onSave] получает обрезанный непустой текст. */
@Composable
internal fun EditMessageDialog(msg: MessageResponse, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var editText by remember(msg.id) { mutableStateOf(msg.body ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_edit)) },
        text = {
            OutlinedTextField(
                value = editText, onValueChange = { editText = it },
                placeholder = { Text(stringResource(R.string.chat_edit_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val newBody = editText.trim()
                    if (newBody.isNotEmpty()) onSave(newBody)
                    onDismiss()
                }
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

/** Подтверждение удаления (сообщения или записанного голосового). */
@Composable
internal fun ConfirmDeleteDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_delete)) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.common_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

/** «Кто прочитал» для своего сообщения. */
@Composable
internal fun ReadReceiptsDialog(vm: MainViewModel, chatId: String, msg: MessageResponse, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var receipts by remember(msg.id) { mutableStateOf<ReadReceiptsResponse?>(null) }
    var receiptsError by remember(msg.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(msg.id) {
        try {
            receipts = vm.api.readReceipts(chatId, msg.id)
        } catch (e: Exception) {
            receiptsError = apiErrorText(context, e)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.read_receipts_title)) },
        text = {
            val r = receipts
            when {
                r == null && receiptsError == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                receiptsError != null -> Text(receiptsError!!, color = MaterialTheme.colorScheme.error)
                r != null -> Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.read_by_section), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
                    if (r.readBy.isEmpty()) {
                        Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    for (u in r.readBy) {
                        ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt)
                    }
                    Text(
                        stringResource(R.string.read_not_section),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                    )
                    if (r.unreadBy.isEmpty()) {
                        Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    for (u in r.unreadBy) {
                        ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}
