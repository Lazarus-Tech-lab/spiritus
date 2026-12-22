@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Поиск по сообщениям внутри чата с фильтрами по типу.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.avatarColorFor
import ru.spiritus.android.legacy.components.formatFullDateTime
import ru.spiritus.android.legacy.components.rememberLocale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchInChatScreen(
    vm: MainViewModel, chatId: String, onBack: () -> Unit, onJump: (String) -> Unit = {},
    /** #157: стартовый запрос (тап по #тегу). */
    initialQuery: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    // Filters (MEDIA/LINKS/DOCUMENTS) live here, in search — not in the timeline.
    var mode by remember(chatId) { mutableStateOf("TEXT") } // TEXT | MEDIA | LINKS | DOCUMENTS
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember(chatId) { mutableStateOf<List<MessageResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var endReached by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var typeLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf<ChatResponse?>(null) }

    LaunchedEffect(Unit) {
        chat = runCatching { vm.api.chat(chatId) }.getOrNull()
    }

    // #69: поиск показывает открытый текст SECRET-сообщений — держим FLAG_SECURE, пока экран открыт.
    // Тип чата грузится асинхронно: флаг включится, как только придёт chat.type == "SECRET".
    SecureWindowEffect(requiresSecureFlag(chat?.type))

    var useFallback by remember { mutableStateOf(false) }
    val currentServerForSearch by vm.currentServer.collectAsState()
    val secretSessionSearch = remember(chatId, currentServerForSearch?.id, chat?.type) {
        if (chat?.type == "SECRET") {
            currentServerForSearch?.id?.let { ru.spiritus.android.core.SecretSession(vm.sessions, it) }
        } else null
    }
    LaunchedEffect(chat?.type) {
        if (chat?.type == "SECRET") useFallback = true
    }

    var fallbackBefore by remember { mutableStateOf<String?>(null) }
    var fallbackExhausted by remember { mutableStateOf(false) }

    fun doSearchFallback(append: Boolean, q: String) {
        scope.launch {
            try {
                val acc = if (append) results.toMutableList() else mutableListOf()
                var before: String? = if (append) fallbackBefore else null
                var pages = 0
                while (pages < 3) {
                    val raw0 = vm.api.history(chatId, before = before, limit = 100)
                    if (raw0.isEmpty()) { fallbackExhausted = true; break }
                    val session = secretSessionSearch
                    if (session != null) session.learnFromMessages(chatId, raw0)
                    val key = session?.sessionKey(chatId)
                    val raw = if (key != null) {
                        raw0.map { m ->
                            if (m.nonce != null) m.copy(body = SecretCrypto.decryptText(key, m.nonce, m.body) ?: m.body) else m
                        }
                    } else raw0
                    // Поиск по тексту без разметки (#148): «**привет**» находится по «привет».
                    acc += raw.filter { TextStyles.strip(it.body ?: "").contains(q, ignoreCase = true) }
                    fallbackBefore = raw.first().createdAt
                    if (raw.size < 100) { fallbackExhausted = true; break }
                    before = raw.first().createdAt
                    pages++
                }
                results = acc.distinctBy { it.id }
                    .sortedWith(compareByDescending<MessageResponse> { it.createdAt }.thenByDescending { it.id })
                searched = true
                errorText = null
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loading = false
            }
        }
    }

    fun doSearch(append: Boolean) {
        val q = query.trim()
        if (q.isEmpty() || loading) return
        loading = true
        if (useFallback) {
            doSearchFallback(append, q)
            return
        }
        scope.launch {
            try {
                val page = vm.api.searchMessages(chatId, q, if (append) nextCursor else null, 50)
                results = if (append) (results + page.items).distinctBy { it.id } else page.items
                nextCursor = page.nextCursor
                searched = true
                errorText = null
            } catch (e: ru.spiritus.android.data.ApiException) {
                if (e.status in 500..599) {
                    // Server search endpoint is broken (HTTP 500): fall back
                    // to client-side filtering over the history stream.
                    useFallback = true
                    fallbackBefore = null
                    fallbackExhausted = false
                    doSearchFallback(false, q)
                } else {
                    errorText = apiErrorText(context, e)
                    loading = false
                }
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
                loading = false
            }
        }
    }

    fun loadType(append: Boolean) {
        if (typeLoading || endReached && append) return
        typeLoading = true
        scope.launch {
            try {
                val before = if (append) results.lastOrNull()?.createdAt else null
                val items = vm.api.history(chatId, before = before, type = mode, limit = 50)
                results = if (append) (results + items).distinctBy { it.id } else items
                endReached = items.size < 50
                searched = true
                errorText = null
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                typeLoading = false
            }
        }
    }

    LaunchedEffect(mode) {
        results = emptyList()
        nextCursor = null
        endReached = false
        searched = false
        errorText = null
        if (mode != "TEXT") loadType(false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_search_hint)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = mode == "TEXT", onClick = { mode = "TEXT" },
                    label = { Text(stringResource(R.string.common_search)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "MEDIA", onClick = { mode = "MEDIA" },
                    label = { Text(stringResource(R.string.chat_filter_media)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "LINKS", onClick = { mode = "LINKS" },
                    label = { Text(stringResource(R.string.chat_filter_links)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "DOCUMENTS", onClick = { mode = "DOCUMENTS" },
                    label = { Text(stringResource(R.string.chat_filter_documents)) }
                )
            }
            if (mode == "TEXT") {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.chat_search_hint)) },
                        modifier = Modifier.weight(1f), singleLine = true
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { doSearch(false) }, enabled = query.isNotBlank() && !loading) {
                        Text(stringResource(R.string.common_search))
                    }
                }
            }
            val busyNow = loading || typeLoading
            when {
                busyNow && results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorText != null -> EmptyPlaceholder(errorText!!, Modifier.fillMaxSize())
                !searched -> EmptyPlaceholder(stringResource(R.string.chat_search_hint), Modifier.fillMaxSize())
                results.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chat_no_results), Modifier.fillMaxSize())
                else -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(results, key = { _, m -> m.id }) { _, msg ->
                            val sender = chat?.participants?.firstOrNull { it.userId == msg.senderId }
                            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { onJump(msg.id) }) {
                                Column(Modifier.padding(12.dp)) {
                                    if (sender != null) {
                                        Text(
                                            sender.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = avatarColorFor(sender.userId)
                                        )
                                    }
                                    if (msg.deleted) {
                                        Text(
                                            stringResource(R.string.chat_deleted_message),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        for (att in msg.attachments) {
                                            Text(
                                                // #171: у стикера имя файла не показываем.
                                                if (att.isSticker) stringResource(R.string.chat_preview_sticker) else att.fileName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!msg.body.isNullOrBlank()) {
                                            Text(
                                                TextStyles.strip(msg.body),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 4,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        formatFullDateTime(msg.createdAt, locale),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        val canMore = if (mode == "TEXT") {
                            if (useFallback) !fallbackExhausted else nextCursor != null
                        } else !endReached
                        if (canMore) {
                            item(key = "load_more") {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    Button(
                                        onClick = { if (mode == "TEXT") doSearch(true) else loadType(true) },
                                        enabled = !busyNow
                                    ) {
                                        if (busyNow) CircularProgressIndicator(Modifier.size(18.dp))
                                        else Text(stringResource(R.string.chat_filter_all))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Forward picker ----------------
