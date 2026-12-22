@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Экран комментариев к посту канала.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.EmojiPickerSheet
import ru.spiritus.android.legacy.components.insertEmoji
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.formatFullDateTime
import ru.spiritus.android.legacy.components.rememberLocale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsScreen(
    vm: MainViewModel,
    chatId: String,
    postId: String,
    postPreview: String?,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var chat by remember { mutableStateOf<ChatResponse?>(null) }
    var comments by remember { mutableStateOf<List<MessageResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var showEmojiPickerComments by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    var usingFallback by remember { mutableStateOf(false) }
    var commentsMenuFor by remember { mutableStateOf<MessageResponse?>(null) }
    var commentsEditingFor by remember { mutableStateOf<MessageResponse?>(null) }
    var commentsEditText by remember { mutableStateOf("") }
    var commentsDeleteFor by remember { mutableStateOf<MessageResponse?>(null) }

    suspend fun loadCommentsViaHistory() {
        // Fallback for servers where GET .../comments fails (HTTP 500):
        // comments are messages with parentMessageId == postId inside the
        // regular history stream, so extract them client-side.
        val collected = mutableListOf<MessageResponse>()
        var before: String? = null
        var pages = 0
        while (pages < 5) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            if (raw.isEmpty()) break
            collected += raw.filter { it.parentMessageId == postId }
            if (raw.size < 100) break
            before = raw.first().createdAt
            pages++
        }
        comments = collected.distinctBy { it.id }
            .sortedWith(compareBy<MessageResponse> { it.createdAt }.thenBy { it.id })
        nextCursor = null
        usingFallback = true
    }

    suspend fun loadHead() {
        try {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull() ?: chat
            val page = vm.api.comments(chatId, postId, null, 50)
            comments = page.items
            nextCursor = page.nextCursor
            usingFallback = false
            errorText = null
            // #83: тред открыт — отмечаем комментарии прочитанными на сервере (best-effort).
            runCatching { vm.api.markCommentsRead(chatId, postId) }
        } catch (e: ru.spiritus.android.data.ApiException) {
            if (e.status in 500..599) {
                runCatching { loadCommentsViaHistory() }
                    .onSuccess {
                        errorText = null
                        // #83: фолбэк тоже открыл тред — отметка прочтения.
                        runCatching { vm.api.markCommentsRead(chatId, postId) }
                    }
                    .onFailure { errorText = apiErrorText(context, it) }
            } else {
                errorText = apiErrorText(context, e)
            }
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadHead() }
    LaunchedEffect(Unit) {
        SseHub.events.collect { event ->
            if (event is SseHub.SseEvent.Notification && event.payload.chatId == chatId) {
                loadHead()
            } else if (event is SseHub.SseEvent.Chat && event.payload.chatId == chatId &&
                event.payload.type == ru.spiritus.android.data.ChatEventPayload.MESSAGE_CREATED) {
                // #48: свой комментарий с другого устройства (получателям приходит notification.created выше).
                loadHead()
            }
        }
    }

    fun loadMore() {
        if (usingFallback) return
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val page = vm.api.comments(chatId, postId, cursor, 50)
                comments = (comments + page.items).distinctBy { it.id }
                nextCursor = page.nextCursor
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingMore = false
            }
        }
    }

    fun send() {
        val body = text.text.trim()
        if (body.isEmpty() || sending) return
        sending = true
        scope.launch {
            try {
                val msg = vm.api.sendMessage(chatId, body, null, postId)
                comments = comments + msg
                text = androidx.compose.ui.text.input.TextFieldValue("")
                listState.animateScrollToItem(comments.lastIndex)
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                sending = false
            }
        }
    }

    val canComment = chat?.let { it.canPost || it.canComment } ?: true

    if (showEmojiPickerComments) {
        EmojiPickerSheet(
            onDismiss = { showEmojiPickerComments = false },
            onPick = { emoji -> text = text.insertEmoji(emoji) }
        )
    }

    commentsMenuFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsMenuFor = null },
            title = { Text(formatFullDateTime(msg.createdAt, locale)) },
            text = {
                Column {
                    DialogRow(Icons.Filled.Edit, stringResource(R.string.common_edit)) {
                        commentsMenuFor = null
                        commentsEditingFor = msg
                        commentsEditText = msg.body ?: ""
                    }
                    DialogRow(Icons.Filled.Delete, stringResource(R.string.common_delete)) {
                        commentsMenuFor = null
                        commentsDeleteFor = msg
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { commentsMenuFor = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }
    commentsEditingFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsEditingFor = null },
            title = { Text(stringResource(R.string.common_edit)) },
            text = {
                OutlinedTextField(
                    value = commentsEditText, onValueChange = { commentsEditText = it },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    placeholder = { Text(stringResource(R.string.chat_edit_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newBody = commentsEditText.trim()
                    if (newBody.isNotEmpty()) {
                        scope.launch {
                            try {
                                val updated = vm.api.editMessage(chatId, msg.id, newBody)
                                comments = comments.map { if (it.id == msg.id) updated else it }
                            } catch (e: Exception) {
                                errorText = apiErrorText(context, e)
                            }
                        }
                    }
                    commentsEditingFor = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { commentsEditingFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
    commentsDeleteFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsDeleteFor = null },
            title = { Text(stringResource(R.string.common_delete)) },
            text = { Text(stringResource(R.string.chat_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val updated = vm.api.deleteMessage(chatId, msg.id)
                            comments = comments.map { if (it.id == msg.id) updated else it }
                        } catch (e: Exception) {
                            errorText = apiErrorText(context, e)
                        }
                    }
                    commentsDeleteFor = null
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { commentsDeleteFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_comments)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (!postPreview.isNullOrBlank()) {
                Card(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(TextStyles.strip(postPreview), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    errorText != null && comments.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(errorText!!, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { loading = true; scope.launch { loadHead() } }) {
                            Text(stringResource(R.string.common_retry))
                        }
                    }
                    comments.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chat_no_comments), Modifier.fillMaxSize())
                    else -> {
                        val shouldLoadMore by androidx.compose.runtime.remember {
                            androidx.compose.runtime.derivedStateOf {
                                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                last >= comments.lastIndex - 2
                            }
                        }
                        LaunchedEffect(shouldLoadMore) { if (shouldLoadMore) loadMore() }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(comments, key = { _, m -> m.id }) { _, message ->
                                MessageBubble(
                                    vm = vm, message = message, chat = chat, selfId = selfId,
                                    onLongClick = { if (message.senderId == selfId) commentsMenuFor = message },
                                    onImageClick = { },
                                    onComments = { },
                                    onOpenUser = onOpenUser
                                )
                            }
                            if (loadingMore) {
                                item(key = "more") {
                                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!canComment) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        stringResource(R.string.chat_comments_disabled),
                        Modifier.fillMaxWidth().padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showEmojiPickerComments = true }) {
                        Icon(Icons.Filled.EmojiEmotions, contentDescription = stringResource(R.string.emoji_picker))
                    }
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                        placeholder = { Text(stringResource(R.string.chat_add_comment)) },
                        modifier = Modifier.weight(1f), maxLines = 4
                    )
                    IconButton(onClick = { send() }, enabled = text.text.isNotBlank() && !sending) {
                        if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                        else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                    }
                }
            }
        }
    }
}

// ---------------- Search in chat ----------------
