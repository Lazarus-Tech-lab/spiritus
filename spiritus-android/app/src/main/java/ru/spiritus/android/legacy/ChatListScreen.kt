@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ChatFolderResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.OnlineDot
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.avatarColorFor
import ru.spiritus.android.legacy.components.formatChatListTime
import ru.spiritus.android.legacy.components.rememberLocale
import ru.spiritus.android.legacy.components.formatDuration
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.legacy.theme.VimThemes
import ru.spiritus.android.legacy.theme.themeModeLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    vm: MainViewModel,
    onOpenChat: (String) -> Unit,
    onMenu: () -> Unit = {},
    onGlobalSearch: () -> Unit = {},
    onNewChat: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id
    val sseState by SseHub.connectionState.collectAsState()

    var chats by remember { mutableStateOf<List<ChatResponse>>(emptyList()) }
    var folders by remember { mutableStateOf<List<ChatFolderResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var selectedFolder by remember { mutableStateOf<String?>(null) } // null=all, "none", else id
    var menuForChat by remember { mutableStateOf<ChatResponse?>(null) }
    var folderDialogFor by remember { mutableStateOf<ChatResponse?>(null) }
    // #60: «Имя печатает…» в строке чата: chatId → userId → момент, до которого показываем.
    val typingUntil = remember { mutableStateOf<Map<String, Map<String, Long>>>(emptyMap()) }
    val typingStrings = remember(context) {
        val res = context.resources
        TypingStrings(
            plain = res.getString(R.string.chat_typing),
            named = { name -> res.getString(R.string.chat_typing_named, name) },
            pair = { a, b -> res.getString(R.string.chat_typing_two, a, b) },
            more = { name, n -> res.getQuantityString(R.plurals.chat_typing_and_more, n, name, n) },
            someone = res.getString(R.string.chat_typing_someone),
        )
    }

    suspend fun loadHead() {
        errorText = null
        try {
            // #31: страницы списка, пин SELF, кэш и участники как пользователи — в ChatRepository.
            val head = vm.repo.loadChatHead()
            chats = head.chats
            nextCursor = head.nextCursor
            // Папки пользователя: при успехе обновляем список и кэш, при ошибке оставляем
            // показанный (кэшированный) — тихо обновимся позже, экран не мигает пустотой.
            runCatching { vm.repo.refreshFolders() }
                .onSuccess { fresh -> folders = fresh }
        } catch (e: Exception) {
            android.util.Log.e("SpiritusChats", "loadHead failed", e)
            // #100: при показанном кэше (chats не пуст) ошибка не выводится — тихо обновимся позже.
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
            refreshing = false
        }
    }

    // #100 cache-first: сначала кэш (мгновенно, без спиннера), затем сеть.
    LaunchedEffect(Unit) {
        val cached = vm.repo.cachedChats()
        // Папки тоже показываем из кэша сразу — сеть догонит их в loadHead.
        folders = vm.repo.cachedFolders()
        if (cached.isNotEmpty() && chats.isEmpty()) {
            chats = cached
            loading = false
        }
        loadHead()
    }
    LaunchedEffect(Unit) {
        SseHub.events.collect { event ->
            // «Печатает…» (#60) список не перечитывает — не дёргаем сервер на каждое нажатие клавиши (#4):
            // только помечаем чат печатающим, строка гаснет через 6 с без новых событий.
            // Остальные события, включая #48 (message.created автору, chat.updated, user.updated),
            // список перечитывают: превью, непрочитанное, участники и папки актуальны без перезапуска.
            if (event is SseHub.SseEvent.Chat && event.payload.type == ru.spiritus.android.data.ChatEventPayload.CHAT_TYPING) {
                val chatId = event.payload.chatId
                val actorId = event.payload.actorId
                if (chatId != null && actorId != selfId) {
                    typingUntil.value = typingUntil.value +
                        (chatId to (typingUntil.value[chatId].orEmpty() + (actorId to System.currentTimeMillis() + TYPING_SHOW_MS)))
                }
                return@collect
            }
            delay(400)
            loadHead()
        }
    }
    // #48 (страховка): возврат на передний план при открытом списке — перечитать голову списка.
    LaunchedEffect(Unit) {
        var seen = 0L
        SseHub.foregroundTick.collect { tick ->
            if (tick > seen) {
                val first = seen == 0L
                seen = tick
                if (!first) loadHead()
            }
        }
    }
    LaunchedEffect(selfId) {
        if (selfId != null && chats.isEmpty()) loadHead()
    }

    fun loadMore() {
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val page = vm.repo.loadMoreChats(cursor, chats)
                chats = page.chats
                nextCursor = page.nextCursor
            } catch (e: Exception) {
                android.util.Log.e("SpiritusChats", "loadMore failed", e)
                errorText = apiErrorText(context, e)
            } finally {
                loadingMore = false
            }
        }
    }

    val visibleChats = chats.filter { chat ->
        // Секретные чаты не показываем в общем списке — открыть можно только через
        // профиль собеседника (кнопка «Секретный», createChat идемпотентен по паре).
        if (chat.type == "SECRET") return@filter false
        val folderOk = when (selectedFolder) {
            null -> true
            "none" -> chat.chatFolderId == null
            else -> chat.chatFolderId == selectedFolder
        }
        folderOk
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(stringResource(R.string.chats_title))
                        // #100: статус подключения к серверу — точка рядом с заголовком.
                        ConnectionStatusDot(sseState)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onMenu) {
                        Icon(Icons.Filled.Menu, contentDescription = null)
                    }
                },
                actions = {
                    IconButton(onClick = onGlobalSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.global_search_title))
                    }
                }
            )
        }
    // Вложенный Scaffold внутри MainTabsScreen: нижний inset системной панели уже учтён
    // отступом под NavigationBar во внешнем Box — иначе получаем двойной отступ (полоса).
    // Верх не трогаем: status bar учитывает сам TopAppBar.
    , contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refreshing = true; scope.launch { loadHead() } },
            modifier = Modifier.padding(padding).fillMaxSize()
        ) {
            // #158: горизонтальный свайп по списку переключает папки (Все → папки → «Без папки»).
            val swipeThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
            var swipeDx by remember { mutableStateOf(0f) }
            Column(
                Modifier.fillMaxSize().pointerInput(folders) {
                    if (folders.isEmpty()) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { swipeDx = 0f },
                        onDragCancel = { swipeDx = 0f },
                        onDragEnd = {
                            val step = when {
                                swipeDx <= -swipeThresholdPx -> +1
                                swipeDx >= swipeThresholdPx -> -1
                                else -> 0
                            }
                            if (step != 0) {
                                selectedFolder = nextFolderKey(folderSwipeOrder(folders.map { it.id }), selectedFolder, step)
                            }
                            swipeDx = 0f
                        }
                    ) { _, amount -> swipeDx += amount }
                }
            ) {
                // Папки показываем, только если пользователь их явно создал (#93-чистка).
                if (folders.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(folders, key = { it.id }) { folder ->
                            FilterChip(
                                selected = selectedFolder == folder.id,
                                onClick = { selectedFolder = if (selectedFolder == folder.id) null else folder.id },
                                label = { Text(folder.title) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFolder == "none",
                                onClick = { selectedFolder = if (selectedFolder == "none") null else "none" },
                                label = { Text(stringResource(R.string.chats_no_folder)) }
                            )
                        }
                    }
                }

                when {
                    loading && chats.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    errorText != null && chats.isEmpty() -> {
                        Column(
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
                    }
                    visibleChats.isEmpty() -> {
                        EmptyPlaceholder(
                            stringResource(if (chats.isEmpty()) R.string.chats_empty else R.string.chat_no_results),
                            Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        val listState = rememberLazyListState()
                        val shouldLoadMore by remember {
                            derivedStateOf {
                                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                last >= visibleChats.lastIndex - 2
                            }
                        }
                        LaunchedEffect(shouldLoadMore, nextCursor) {
                            if (shouldLoadMore) loadMore()
                        }
                        // #60: гаснет сам через 6 с после последнего события chat.typing.
                        LaunchedEffect(typingUntil.value) {
                            val next = typingUntil.value.values.flatMap { it.values }.minOrNull() ?: return@LaunchedEffect
                            delay((next - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                            val now = System.currentTimeMillis()
                            typingUntil.value = typingUntil.value.mapValues { (_, byUser) -> byUser.filterValues { it > now } }
                                .filterValues { it.isNotEmpty() }
                        }
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(visibleChats, key = { _, c -> c.id }) { _, chat ->
                                val typingNames = typingNames(
                                    typingUntil.value[chat.id].orEmpty().keys.toList(),
                                    chat.participants,
                                )
                                val typingText = typingLabel(typingNames, chat.type == "DIRECT" || chat.type == "SECRET", typingStrings)
                                ChatListItem(
                                    vm = vm, chat = chat, selfId = selfId, typingText = typingText,
                                    onClick = { onOpenChat(chat.id) },
                                    onLongClick = { menuForChat = chat }
                                )
                            }
                            if (loadingMore) {
                                item {
                                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    menuForChat?.let { chat ->
        AlertDialog(
            onDismissRequest = { menuForChat = null },
            title = { Text(chat.displayTitle(selfId).ifBlank { chat.title ?: "" }) },
            text = {
                Column {
                    if (folders.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().combinedClickable(onClick = {
                                menuForChat = null
                                folderDialogFor = chat
                            }).padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null)
                            Text(stringResource(R.string.action_to_folder), Modifier.padding(start = 12.dp))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = {
                            menuForChat = null
                            scope.launch {
                                vm.api.markRead(chat.id, java.time.Instant.now().toString())
                                loadHead()
                            }
                        }).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.DoneAll, contentDescription = null)
                        Text(stringResource(R.string.action_mark_read), Modifier.padding(start = 12.dp))
                    }
                    // #7: закрепить/открепить чат.
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = {
                            menuForChat = null
                            scope.launch {
                                runCatching { if (chat.isPinned) vm.api.unpinChat(chat.id) else vm.api.pinChat(chat.id) }
                                loadHead()
                            }
                        }).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PushPin, contentDescription = null)
                        Text(
                            stringResource(if (chat.isPinned) R.string.chat_unpin else R.string.chat_pin),
                            Modifier.padding(start = 12.dp)
                        )
                    }
                    // #7/#85: быстрый mute/включение уведомлений (навсегда).
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(onClick = {
                            menuForChat = null
                            scope.launch {
                                runCatching { vm.api.updateNotificationSettings(chat.id, muted = !chat.isMuted()) }
                                loadHead()
                            }
                        }).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (chat.isMuted()) Icons.Filled.Notifications else Icons.Filled.NotificationsOff,
                            contentDescription = null
                        )
                        Text(
                            stringResource(if (chat.isMuted()) R.string.chat_mute_off else R.string.chat_mute_forever),
                            Modifier.padding(start = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuForChat = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    folderDialogFor?.let { chat ->
        AssignFolderDialog(
            vm = vm, chat = chat, folders = folders,
            onDismiss = { folderDialogFor = null },
            onDone = {
                folderDialogFor = null
                scope.launch { loadHead() }
            }
        )
    }
}

/** #42: превью последнего сообщения по типу медиа, а не имя файла вложения. */
@Composable
internal fun mediaPreview(last: MessageResponse): String {
    val att = last.attachments.firstOrNull() ?: return stringResource(R.string.chat_attachment)
    return when {
        last.attachments.any { it.isSticker } -> stringResource(R.string.chat_preview_sticker)
        att.kind == "VIDEO_MESSAGE" -> stringResource(R.string.chat_preview_video_note)
        att.kind == "VOICE" || att.isAudio -> stringResource(R.string.chat_preview_voice, formatDuration(att.durationSec))
        att.isImage -> stringResource(R.string.chat_preview_photo)
        att.isVideo -> stringResource(R.string.chat_preview_video)
        else -> stringResource(R.string.chat_preview_file, att.fileName)
    }
}

@Composable
internal fun ChatListItem(
    vm: MainViewModel,
    chat: ChatResponse,
    selfId: String?,
    /** #60: «Имя печатает…» вместо превью, если кто-то печатает в этом чате. */
    typingText: String? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val locale = rememberLocale()
    val other = chat.otherParticipant(selfId)
    val title = if (chat.type == "SELF") stringResource(R.string.chat_saved_messages)
    else chat.displayTitle(selfId)
    val last = chat.lastMessage
    val preview = when {
        chat.type == "SECRET" -> stringResource(R.string.secret_placeholder)
        last == null -> ""
        last.deleted -> stringResource(R.string.chat_deleted_message)
        !last.body.isNullOrBlank() -> {
            val prefix = if (chat.type != "DIRECT" && chat.type != "SELF" && last.senderId == selfId) {
                stringResource(R.string.chat_you) + ": "
            } else ""
            prefix + TextStyles.strip(last.body)
        }
        last.stickerId != null || last.attachments.any { it.isSticker } -> stringResource(R.string.stickers_title)
        last.attachments.isNotEmpty() -> mediaPreview(last)
        else -> stringResource(R.string.chat_attachment)
    }
    val unread = chat.unreadCount
    // Вместо кружка-папки — галочки прочтения последнего сообщения (одна — доставлено, две — прочитано).
    val ticks = chatListTicks(last, selfId, chat.type)

    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title.ifBlank { "…" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (chat.type == "CHANNEL") {
                    Icon(
                        Icons.Filled.Campaign, contentDescription = null,
                        modifier = Modifier.size(16.dp).padding(start = 4.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (chat.isPinned) {
                    Icon(
                        Icons.Filled.PushPin, contentDescription = null,
                        modifier = Modifier.size(16.dp).padding(start = 4.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        supportingContent = {
            Text(
                typingText ?: preview,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = if (unread > 0) MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                else MaterialTheme.typography.bodyMedium,
                color = when {
                    typingText != null -> MaterialTheme.colorScheme.primary
                    unread > 0 -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        },
        leadingContent = {
            Box {
                when (chat.type) {
                    "SELF" -> Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .background(avatarColorFor(chat.id)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Bookmark, contentDescription = null, tint = Color.White)
                    }
                    "DIRECT", "SECRET" -> AvatarCircle(
                        displayName = other?.displayName ?: title,
                        avatarUrl = other?.avatarUrl?.let { vm.api.absoluteUrl(it) },
                        authenticated = false,
                        // #48: без версии RemoteImage берёт картинку из дискового кэша по стабильному URL.
                        version = other?.updatedAt
                    )
                    else -> AvatarCircle(
                        displayName = title,
                        // #82: аватарка GROUP/CHANNEL (null — цветной кружок с инициалом).
                        avatarUrl = chat.avatarUrl?.let { vm.api.absoluteUrl(it) },
                        authenticated = false,
                        version = chat.updatedAt
                    )
                }
                if ((chat.type == "DIRECT" || chat.type == "SECRET") && other != null) {
                    OnlineDot(other.online, Modifier.align(Alignment.BottomEnd))
                }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatChatListTime(last?.createdAt, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chat.isMuted()) {
                        Icon(
                            Icons.Filled.NotificationsOff,
                            contentDescription = stringResource(R.string.chat_muted),
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(4.dp))
                    }
                    if (ticks != null) {
                        Icon(
                            if (ticks == ChatListTicks.READ) Icons.Filled.DoneAll else Icons.Filled.Done,
                            contentDescription = stringResource(
                                if (ticks == ChatListTicks.READ) R.string.chat_tick_read
                                else R.string.chat_tick_delivered
                            ),
                            modifier = Modifier.size(14.dp),
                            tint = if (ticks == ChatListTicks.READ) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(4.dp))
                    }
                    // #25/#27: отдельный бейдж упоминаний «@N» важнее общего счётчика; только группы/каналы.
                    if (chat.mentionUnreadCount > 0 && (chat.type == "GROUP" || chat.type == "CHANNEL")) {
                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                            Text("@" + chat.mentionUnreadCount.toString())
                        }
                    } else if (unread > 0) {
                        Badge { Text(unread.toString()) }
                    }
                }
            }
        }
    )
}

@Composable
internal fun AssignFolderDialog(
    vm: MainViewModel,
    chat: ChatResponse,
    folders: List<ChatFolderResponse>,
    onDismiss: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_assign_folder)) },
        text = {
            Column {
                val currentId = chat.chatFolderId
                for (folder in folders) {
                    Row(
                        Modifier.fillMaxWidth()
                            .combinedClickable(onClick = {
                                scope.launch {
                                    runCatching { vm.api.assignFolder(chat.id, folder.id) }
                                    onDone()
                                }
                            })
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null)
                        Text(folder.title, modifier = Modifier.padding(start = 12.dp).weight(1f))
                        if (currentId == folder.id) Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    }
                }
                if (currentId != null) {
                    Row(
                        Modifier.fillMaxWidth()
                            .combinedClickable(onClick = {
                                scope.launch {
                                    runCatching { vm.api.assignFolder(chat.id, null) }
                                    onDone()
                                }
                            })
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null)
                        Text(stringResource(R.string.chat_remove_from_folder), modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

// ---------------- Contacts tab ----------------
