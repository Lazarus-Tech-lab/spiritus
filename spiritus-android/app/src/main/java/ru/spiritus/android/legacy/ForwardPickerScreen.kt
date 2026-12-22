@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Выбор чата для пересылки сообщения.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.apiErrorText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardPickerScreen(
    vm: MainViewModel,
    sourceMessageIds: List<String>,
    onBack: () -> Unit,
    onForwarded: (targetChatId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var chats by remember { mutableStateOf<List<ChatResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var forwardingTo by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    suspend fun loadHead() {
        val page = vm.api.chats(null, 50)
        chats = page.items
        nextCursor = page.nextCursor
        loading = false
    }

    LaunchedEffect(Unit) {
        try { loadHead() } catch (e: Exception) { errorText = apiErrorText(context, e); loading = false }
    }

    fun forwardTo(chatId: String) {
        forwardingTo = chatId
        scope.launch {
            var firstError: Exception? = null
            for (id in sourceMessageIds) {
                try {
                    vm.api.forwardMessage(chatId, id)
                } catch (e: Exception) {
                    if (firstError == null) firstError = e
                }
            }
            forwardingTo = null
            if (firstError == null) onForwarded(chatId)
            else errorText = apiErrorText(context, firstError!!)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_forward_to)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                chats.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chats_empty), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(chats, key = { _, c -> c.id }) { _, chat ->
                        val title = if (chat.type == "SELF") context.getString(R.string.chat_saved_messages)
                        else chat.displayTitle(selfId)
                        // Аватарка как в списке чатов: у личного — фото собеседника, у группы/канала —
                        // фото чата, иначе цветной кружок с инициалом (#82).
                        val other = chat.otherParticipant(selfId)
                        val avatarUrl = when (chat.type) {
                            "DIRECT", "SECRET" -> other?.avatarUrl
                            else -> chat.avatarUrl
                        }
                        val avatarVersion = when (chat.type) {
                            "DIRECT", "SECRET" -> other?.updatedAt
                            else -> chat.updatedAt
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable { forwardTo(chat.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(
                                displayName = (title.ifBlank { other?.displayName ?: "?" }),
                                avatarUrl = avatarUrl?.let { vm.api.absoluteUrl(it) },
                                size = 44.dp,
                                // Без версии RemoteImage берёт картинку из дискового кэша по стабильному URL.
                                version = avatarVersion
                            )
                            Text(title, modifier = Modifier.padding(start = 14.dp).weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (forwardingTo == chat.id) CircularProgressIndicator(Modifier.size(20.dp))
                        }
                    }
                    if (nextCursor != null) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                TextButton(onClick = {
                                    val cursor = nextCursor ?: return@TextButton
                                    scope.launch {
                                        try {
                                            val page = vm.api.chats(cursor, 50)
                                            chats = (chats + page.items).distinctBy { it.id }
                                            nextCursor = page.nextCursor
                                        } catch (e: Exception) { errorText = apiErrorText(context, e) }
                                    }
                                }) { Text(stringResource(R.string.chat_filter_all)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
