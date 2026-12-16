package ru.spiritus.android.ui

// Кто поставил реакцию (#59): ModalBottomSheet с вкладками «Все» и по каждому эмодзи.
// Открытие: долгое нажатие на чип реакции или строка «Реакции: N» в меню сообщения.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.spiritus.android.R
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionUserResponse
import ru.spiritus.android.ui.components.AvatarCircle
import ru.spiritus.android.ui.components.EmptyPlaceholder
import ru.spiritus.android.ui.components.apiErrorText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReactionUsersSheet(
    vm: MainViewModel,
    chatId: String,
    msg: MessageResponse,
    initialEmoji: String? = null,
    onDismiss: () -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val context = LocalContext.current
    var users by remember(msg.id) { mutableStateOf<List<ReactionUserResponse>?>(null) }
    var errorText by remember(msg.id) { mutableStateOf<String?>(null) }
    var selectedEmoji by remember(msg.id, initialEmoji) { mutableStateOf(initialEmoji) }
    var tabIndex by remember(msg.id, initialEmoji) { mutableIntStateOf(0) }

    LaunchedEffect(msg.id) {
        try {
            users = vm.api.reactionUsers(chatId, msg.id)
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        }
    }

    // До прихода ответа сервера список null; после — всегда не-null (smart cast работает).
    val list = users
    val total = list?.size ?: 0
    // Вкладки: «Все» + по одному на эмодзи в порядке сводки (свежие эмодзи — в конце ленты).
    val emojis = list?.mapNotNull { it.emoji }?.distinct() ?: emptyList()
    val shown = when {
        selectedEmoji == null -> list ?: emptyList()
        else -> (list ?: emptyList()).filter { it.emoji == selectedEmoji }
    }
    val tabs = listOf<String?>(null) + emojis

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.reactions_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            val loaded = list
            val err = errorText
            when {
                loaded == null && err == null ->
                    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                err != null ->
                    Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                loaded!!.isEmpty() -> // smart cast не срабатывает: список меняется из корутины
                    EmptyPlaceholder(stringResource(R.string.reactions_empty), Modifier.fillMaxWidth())
                else -> {
                    if (emojis.isNotEmpty()) {
                        ScrollableTabRow(
                            selectedTabIndex = tabIndex.coerceIn(0, tabs.lastIndex),
                            edgePadding = 16.dp
                        ) {
                            tabs.forEachIndexed { index, emoji ->
                                Tab(
                                    selected = tabIndex == index,
                                    onClick = {
                                        tabIndex = index
                                        selectedEmoji = emoji
                                    },
                                    text = {
                                        Text(
                                            emoji ?: stringResource(R.string.reactions_all_tab, total),
                                            fontSize = if (emoji == null) 14.sp else 18.sp
                                        )
                                    }
                                )
                            }
                        }
                    }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(shown, key = { it.userId }) { u ->
                            ReactionUserRow(vm, u) {
                                onDismiss()
                                onOpenProfile(u.userId)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionUserRow(vm: MainViewModel, u: ReactionUserResponse, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarCircle(
            displayName = u.displayName ?: u.username ?: "?",
            avatarUrl = u.avatarUrl?.let { vm.api.absoluteUrl(it) },
            size = 40.dp
        )
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(u.displayName ?: u.username ?: u.userId, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (!u.username.isNullOrBlank()) {
                Text(
                    "@${u.username}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(u.emoji ?: "", fontSize = 20.sp, modifier = Modifier.padding(start = 8.dp))
    }
}