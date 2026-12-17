package ru.spiritus.android.ui

// Мультивыбор сообщений (#10): шапка режима выбора с пересылкой и удалением.
// Вынесено из ChatScreens.kt по образцу ChatReply.kt / ChatReactions.kt.

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ru.spiritus.android.R

/** Мультивыбор (#10): переключить сообщение в наборе выбранных. */
internal fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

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
