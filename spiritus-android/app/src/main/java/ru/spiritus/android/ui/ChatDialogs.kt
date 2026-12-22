package ru.spiritus.android.ui

// Диалоги экрана чата: меню сообщения, правка, подтверждение удаления, «кто прочитал».
// Вынесено из ChatScreen (задача #3), поведение не менялось.

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReadReceiptsResponse
import ru.spiritus.android.ui.components.apiErrorText
import androidx.compose.material.icons.automirrored.filled.Reply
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
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.rememberLocale

/** Правка текста сообщения; [onSave] получает обрезанный непустой текст. */
@Composable
internal fun EditMessageDialog(msg: MessageResponse, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // #243: то же поле, что в композере — стили видны сразу, правописание системное.
    val editState = remember(msg.id) { RichComposerState().apply { setMarkdown(msg.body ?: "") } }
    editState.linkRequest?.let { range -> RichLinkDialog(editState, range) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.common_edit)) },
        text = {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                color = androidx.compose.ui.graphics.Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                RichTextField(
                    state = editState,
                    hint = stringResource(R.string.chat_edit_hint),
                    formatItems = rememberFormatItems(),
                    onFocusChanged = {},
                    onMedia = {},
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    maxLines = 10
                )
            }
            androidx.compose.runtime.LaunchedEffect(editState) { editState.requestFocusAndShowKeyboard() }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val newBody = editState.markdown().trim()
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

/** «Кто прочитал» для своего сообщения. Тап по строке — профиль пользователя (#247). */
@Composable
internal fun ReadReceiptsDialog(vm: MainViewModel, chatId: String, msg: MessageResponse, onDismiss: () -> Unit, onOpenProfile: (String) -> Unit) {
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
                        ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt, u.updatedAt) {
                            onDismiss()
                            onOpenProfile(u.userId)
                        }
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
                        ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt, u.updatedAt) {
                            onDismiss()
                            onOpenProfile(u.userId)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}
