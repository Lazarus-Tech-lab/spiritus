@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.ui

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
import ru.spiritus.android.ui.components.AvatarCircle
import ru.spiritus.android.ui.components.EmptyPlaceholder
import ru.spiritus.android.ui.components.OnlineDot
import ru.spiritus.android.ui.components.apiErrorText
import ru.spiritus.android.ui.components.avatarColorFor
import ru.spiritus.android.ui.components.formatChatListTime
import ru.spiritus.android.ui.components.rememberLocale
import ru.spiritus.android.ui.components.formatDuration
import ru.spiritus.android.ui.theme.ThemeIds
import ru.spiritus.android.ui.theme.ThemeMode
import ru.spiritus.android.ui.theme.VimThemes
import ru.spiritus.android.ui.theme.themeModeLabel

/** Сколько показывать «печатает…» в списке чатов после последнего события (клиент шлёт раз в 4 с) (#60). */
private const val TYPING_SHOW_MS = 6_000L

@Composable
fun MainTabsScreen(
    vm: MainViewModel,
    tab: Int,
    onTabChange: (Int) -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onNewChat: () -> Unit,
    onCreateGroup: () -> Unit,
    onCreateChannel: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenServers: () -> Unit,
    onCertDetails: () -> Unit,
    onOpenStickers: () -> Unit = {},
    onGlobalSearch: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenData: () -> Unit = {},
    onOpenAutoDownload: () -> Unit = {},
    onOpenEditProfile: () -> Unit = {},
    onCheckUpdates: () -> Unit = {}
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = drawerState.isOpen) {
        drawerScope.launch { drawerState.close() }
    }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AppDrawerContent(
                vm = vm,
                onClose = { drawerScope.launch { drawerState.close() } },
                onSelectTab = { index ->
                    drawerScope.launch { drawerState.close() }
                    onTabChange(index)
                },
                onCreateGroup = {
                    drawerScope.launch { drawerState.close() }
                    onCreateGroup()
                },
                onCreateChannel = {
                    drawerScope.launch { drawerState.close() }
                    onCreateChannel()
                },
                onOpenStickers = {
                    drawerScope.launch { drawerState.close() }
                    onOpenStickers()
                },
                onOpenSaved = { chatId ->
                    drawerScope.launch { drawerState.close() }
                    onOpenChat(chatId)
                }
            )
        }
    ) {
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0, onClick = { onTabChange(0) },
                    icon = { Icon(Icons.Filled.ChatBubble, contentDescription = stringResource(R.string.nav_chats)) },
                    label = { Text(stringResource(R.string.nav_chats)) }
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { onTabChange(1) },
                    icon = { Icon(Icons.Filled.PersonSearch, contentDescription = stringResource(R.string.nav_contacts)) },
                    label = { Text(stringResource(R.string.nav_contacts)) }
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { onTabChange(2) },
                    icon = { Icon(Icons.Filled.AccountCircle, contentDescription = stringResource(R.string.nav_profile)) },
                    label = { Text(stringResource(R.string.nav_profile)) }
                )
                NavigationBarItem(
                    selected = tab == 3, onClick = { onTabChange(3) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.nav_settings)) },
                    label = { Text(stringResource(R.string.nav_settings)) }
                )
            }
        },
        floatingActionButton = {
            if (tab == 0) {
                FloatingActionButton(onClick = onNewChat) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.nav_new_chat))
                }
            }
        }
    ) { outerPadding ->
        // Отступ под нижней панелью (NavigationBar) обязателен, иначе контент вкладок
        // (чаты, настройки) уезжает под панель. Верх не берём: у внутренних экранов
        // свои TopAppBar-ы, они сами учитывают статус-бар.
        Box(Modifier.padding(bottom = outerPadding.calculateBottomPadding())) {
            when (tab) {
                0 -> ChatListScreen(
                    vm = vm, onOpenChat = onOpenChat,
                    onMenu = { drawerScope.launch { drawerState.open() } },
                    onGlobalSearch = onGlobalSearch,
                    onNewChat = onNewChat
                )
                1 -> ContactsScreen(
                    vm = vm, onOpenUser = onOpenUser,
                    onCreateGroup = onCreateGroup, onCreateChannel = onCreateChannel
                )
                2 -> ProfileScreen(
                    vm = vm,
                    onOpenEdit = onOpenEditProfile,
                    onOpenSessions = onOpenSessions,
                    onOpenSettings = { onTabChange(3) },
                    onOpenSaved = {
                        drawerScope.launch {
                            var found: String? = null
                            try {
                                var cursor: String? = null
                                var pages = 0
                                while (pages < 3 && found == null) {
                                    val page = vm.api.chats(cursor, 50)
                                    found = page.items.firstOrNull { it.type == "SELF" }?.id
                                    cursor = page.nextCursor ?: break
                                    pages++
                                }
                            } catch (e: Exception) { found = null }
                            if (found != null) onOpenChat(found)
                        }
                    }
                )
                else -> SettingsScreen(
                    vm = vm,
                    onOpenServers = onOpenServers,
                    onCheckUpdates = onCheckUpdates,
                    onOpenLanguage = onOpenLanguage,
                    onOpenTheme = onOpenTheme,
                    onOpenPermissions = onOpenPermissions,
                    onOpenFolders = onOpenFolders,
                    onOpenSessions = onOpenSessions,
                    onOpenAdmin = onOpenAdmin,
                    onCertDetails = onCertDetails,
                    onOpenStickers = onOpenStickers,
                    onOpenNotifications = onOpenNotifications,
                    onOpenData = onOpenData,
                    onOpenAutoDownload = onOpenAutoDownload,
                    onOpenProfile = { onTabChange(2) }
                )
            }
        }
    }
    }
}

// ---------------- Chats tab ----------------

/** #100: индикатор подключения к серверу в шапке списка чатов (по SseHub.connectionState). */
@Composable
private fun ConnectionStatusDot(state: SseConnectionState) {
    val (color, labelRes) = when (state) {
        SseConnectionState.CONNECTED -> Color(0xFF43A047) to R.string.conn_status_connected
        SseConnectionState.CONNECTING -> Color(0xFFFFA000) to R.string.conn_status_connecting
        SseConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.error to R.string.conn_status_disconnected
    }
    val description = stringResource(labelRes)
    Box(
        Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = description }
    )
}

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
private fun mediaPreview(last: MessageResponse): String {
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
private fun ChatListItem(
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
private fun AssignFolderDialog(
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

@Composable
fun ContactsScreen(
    vm: MainViewModel,
    onOpenUser: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onCreateChannel: () -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ru.spiritus.android.data.UserResponse>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) {
            results = emptyList(); searched = false; loading = false
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        errorText = null
        try {
            results = vm.api.searchUsers(q)
            searched = true
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    // contentWindowInsets: вложенный Scaffold, inset панели уже во внешнем Box (см. ChatListScreen).
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_contacts)) }) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onCreateGroup, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Group, contentDescription = null)
                    Text(" " + stringResource(R.string.new_chat_group), maxLines = 1)
                }
                OutlinedButton(onClick = onCreateChannel, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Campaign, contentDescription = null)
                    Text(" " + stringResource(R.string.new_chat_channel), maxLines = 1)
                }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_users_hint)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true
            )
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorText != null -> EmptyPlaceholder(errorText!!, Modifier.fillMaxSize())
                !searched -> EmptyPlaceholder(stringResource(R.string.search_users_empty), Modifier.fillMaxSize())
                results.isEmpty() -> EmptyPlaceholder(stringResource(R.string.search_users_no_results), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(results, key = { it.id }) { user ->
                        ListItem(
                            modifier = Modifier.combinedClickable(onClick = { onOpenUser(user.id) }),
                            headlineContent = { Text(user.displayName, fontWeight = FontWeight.SemiBold) },
                            supportingContent = {
                                Text(
                                    "@${user.username}" + (user.statusText?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingContent = {
                                Box {
                                    AvatarCircle(
                                        displayName = user.displayName,
                                        avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                        authenticated = false,
                                        version = user.updatedAt
                                    )
                                    OnlineDot(user.online, Modifier.align(Alignment.BottomEnd))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

// ---------------- My profile tab ----------------

@Composable
fun MyProfileScreen(
    vm: MainViewModel,
    onOpenSessions: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenAdmin: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val self by vm.selfUser.collectAsState()
    val user = self

    var displayName by remember(user?.id) { mutableStateOf(user?.displayName ?: "") }
    var statusText by remember(user?.id) { mutableStateOf(user?.statusText ?: "") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isAdmin by remember { mutableStateOf(false) }
    var showLogout by remember { mutableStateOf(false) }
    var showLogoutAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isAdmin = runCatching { vm.api.adminSettings() }.isSuccess
    }

    var cropSource by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    val avatarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            android.graphics.BitmapFactory.decodeStream(input)
                        }
                    }.getOrNull()
                }
                if (bitmap != null) {
                    cropSource = bitmap
                } else {
                    busy = true
                    try {
                        val updated = vm.api.uploadAvatarFromUri(uri)
                        vm.onProfileUpdated(updated)
                        message = context.getString(R.string.profile_saved)
                    } catch (e: Exception) {
                        errorText = apiErrorText(context, e)
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    fun save() {
        busy = true
        scope.launch {
            try {
                val updated = vm.api.updateMe(
                    displayName.trim().takeIf { it.isNotEmpty() },
                    statusText
                )
                vm.onProfileUpdated(updated)
                message = context.getString(R.string.profile_saved)
                errorText = null
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                busy = false
            }
        }
    }

    // contentWindowInsets: вложенный Scaffold, inset панели уже во внешнем Box (см. ChatListScreen).
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.profile_title)) }) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (user != null) {
                Box {
                    AvatarCircle(
                        displayName = user.displayName,
                        avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                        size = 96.dp,
                        authenticated = false,
                        version = user.updatedAt
                    )
                    OnlineDot(user.online, Modifier.align(Alignment.BottomEnd))
                }
                Text(user.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("@${user.username}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!user.statusText.isNullOrBlank()) {
                    Text(user.statusText, style = MaterialTheme.typography.bodyMedium)
                }
            }

            OutlinedButton(
                onClick = {
                    avatarLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.profile_change_avatar)) }

            if (user?.avatarUrl != null) {
                OutlinedButton(
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                vm.onProfileUpdated(vm.api.deleteAvatar())
                            } catch (e: Exception) {
                                errorText = apiErrorText(context, e)
                            } finally { busy = false }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.profile_remove_avatar)) }
            }

            OutlinedTextField(
                value = displayName, onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.profile_display_name)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = statusText, onValueChange = { if (it.length <= 255) statusText = it },
                label = { Text(stringResource(R.string.profile_status_text)) },
                placeholder = { Text(stringResource(R.string.profile_status_hint)) },
                modifier = Modifier.fillMaxWidth()
            )
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Start))
            }
            if (message != null) {
                Text(message!!, color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.Start))
            }
            Button(onClick = { save() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.common_save))
            }

            Spacer(Modifier.height(8.dp))
            ProfileNavRow(stringResource(R.string.settings_sessions)) { onOpenSessions() }
            ProfileNavRow(stringResource(R.string.settings_folders)) { onOpenFolders() }
            if (isAdmin) {
                ProfileNavRow(stringResource(R.string.settings_admin)) { onOpenAdmin() }
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { showLogout = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.profile_logout))
            }
            TextButton(onClick = { showLogoutAll = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.profile_logout_all))
            }
        }
    }

    cropSource?.let { bitmap ->
        ru.spiritus.android.ui.components.CropSquareDialog(
            source = bitmap,
            onDismiss = { cropSource = null },
            onConfirm = { cropped ->
                cropSource = null
                busy = true
                scope.launch {
                    try {
                        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val stream = java.io.ByteArrayOutputStream()
                            cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, stream)
                            stream.toByteArray()
                        }
                        val updated = vm.api.uploadAvatarBytes(bytes, "avatar.jpg", "image/jpeg")
                        vm.onProfileUpdated(updated)
                        message = context.getString(R.string.profile_saved)
                        errorText = null
                    } catch (e: Exception) {
                        errorText = apiErrorText(context, e)
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }

    if (showLogout) {
        ru.spiritus.android.ui.components.ConfirmDialog(
            title = stringResource(R.string.profile_logout),
            text = stringResource(R.string.profile_logout_confirm),
            confirmText = stringResource(R.string.profile_logout),
            onConfirm = {
                showLogout = false
                scope.launch { vm.logout() }
            },
            onDismiss = { showLogout = false }
        )
    }
    if (showLogoutAll) {
        ru.spiritus.android.ui.components.ConfirmDialog(
            title = stringResource(R.string.profile_logout_all),
            text = stringResource(R.string.profile_logout_all_confirm),
            confirmText = stringResource(R.string.profile_logout_all),
            onConfirm = {
                showLogoutAll = false
                scope.launch { vm.logoutAll() }
            },
            onDismiss = { showLogoutAll = false }
        )
    }
}

@Composable
private fun ProfileNavRow(label: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(Icons.Filled.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------- Settings tab ----------------

@Composable
fun SettingsScreen(
    vm: MainViewModel,
    onOpenServers: () -> Unit,
    onOpenStickers: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenData: () -> Unit = {},
    onOpenAutoDownload: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenLanguage: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenAdmin: () -> Unit,
    onCertDetails: () -> Unit,
    onCheckUpdates: () -> Unit = {}
) {
    val context = LocalContext.current
    val server by vm.currentServer.collectAsState()
    val language by vm.language.collectAsState()
    val themePalette by vm.themePalette.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val daemonEnabled by vm.daemonEnabled.collectAsState()
    val certInfos by vm.api.certMonitor.infos.collectAsState()
    var isAdmin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        isAdmin = runCatching { vm.api.adminSettings() }.isSuccess
    }

    val problems = server?.let {
        vm.api.certMonitor.problemsForUrl(it.apiUrl) + vm.api.certMonitor.problemsForUrl(it.sseUrl)
    } ?: emptySet()
    val cleartext = server?.let {
        vm.api.certMonitor.isCleartext(it.apiUrl) || vm.api.certMonitor.isCleartext(it.sseUrl)
    } ?: false

    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: ""
    }

    fun languageLabel(): String = when (language) {
        "ru" -> context.getString(R.string.language_ru)
        "en" -> context.getString(R.string.language_en)
        else -> context.getString(R.string.language_system)
    }

    fun themeLabel(): String {
        val palette = when (themePalette) {
            ThemeIds.DYNAMIC -> context.getString(R.string.theme_dynamic)
            ThemeIds.MATERIAL -> context.getString(R.string.theme_material)
            else -> VimThemes.firstOrNull { ThemeIds.vim(it.name) == themePalette }?.label ?: themePalette
        }
        return palette + " · " + context.getString(themeModeLabel(themeMode))
    }

    // contentWindowInsets: вложенный Scaffold, inset панели уже во внешнем Box (см. ChatListScreen).
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) }, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val selfForHeader by vm.selfUser.collectAsState()
            selfForHeader?.let { me ->
                Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onOpenProfile)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AvatarCircle(
                            displayName = me.displayName,
                            avatarUrl = me.avatarUrl?.let { vm.api.absoluteUrl(it) },
                            size = 52.dp, authenticated = false, version = me.updatedAt
                        )
                        Column(Modifier.padding(start = 16.dp).weight(1f)) {
                            Text(me.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("@" + me.username, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            SettingsRow(
                icon = { Icon(Icons.Filled.Dns, contentDescription = null) },
                title = stringResource(R.string.settings_server),
                subtitle = server?.let { stringResource(R.string.settings_server_current, it.hostLabel()) } ?: "",
                trailing = {
                    if (problems.isNotEmpty() || cleartext) {
                        IconButton(onClick = onCertDetails) {
                            Icon(Icons.Filled.Warning, contentDescription = stringResource(R.string.cert_details), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                onClick = onOpenServers
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.Language, contentDescription = null) },
                title = stringResource(R.string.settings_language),
                subtitle = languageLabel(),
                onClick = onOpenLanguage
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.Palette, contentDescription = null) },
                title = stringResource(R.string.settings_theme),
                subtitle = themeLabel(),
                onClick = onOpenTheme
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.Security, contentDescription = null) },
                title = stringResource(R.string.settings_permissions),
                subtitle = "",
                onClick = onOpenPermissions
            )
            // #211: прокрутка к последнему сообщению при открытии клавиатуры — по желанию.
            val scrollOnKeyboard by vm.settings.scrollOnKeyboard.collectAsState(initial = true)
            val prefScope = rememberCoroutineScope()
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_scroll_on_keyboard), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_scroll_on_keyboard_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = scrollOnKeyboard,
                        onCheckedChange = { v -> prefScope.launch { vm.settings.setScrollOnKeyboard(v) } }
                    )
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_notifications_daemon), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.settings_notifications_daemon_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = daemonEnabled, onCheckedChange = { vm.setDaemonEnabled(it) })
                }
            }
            SettingsRow(
                icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                title = stringResource(R.string.settings_notifications),
                subtitle = "",
                onClick = onOpenNotifications
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.Storage, contentDescription = null) },
                title = stringResource(R.string.settings_data),
                subtitle = "",
                onClick = onOpenData
            )
            // #24: автозагрузка фото/видео/файлов по Wi-Fi и мобильной сети.
            SettingsRow(
                icon = { Icon(Icons.Filled.CloudDownload, contentDescription = null) },
                title = stringResource(R.string.autodl_title),
                subtitle = "",
                onClick = onOpenAutoDownload
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                title = stringResource(R.string.settings_folders),
                subtitle = "",
                onClick = onOpenFolders
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                title = stringResource(R.string.settings_sessions),
                subtitle = "",
                onClick = onOpenSessions
            )
            SettingsRow(
                icon = { Icon(Icons.Filled.EmojiEvents, contentDescription = null) },
                title = stringResource(R.string.settings_stickers),
                subtitle = "",
                onClick = onOpenStickers
            )
            if (isAdmin) {
                SettingsRow(
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    title = stringResource(R.string.settings_admin),
                    subtitle = "",
                    onClick = onOpenAdmin
                )
            }
            // #127: ручная проверка обновлений (игнорирует «Позже» и интервал).
            SettingsRow(
                icon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                title = stringResource(R.string.settings_check_updates),
                subtitle = "",
                onClick = onCheckUpdates
            )
            // #87: отправить журнал разработчикам (файлом через системное «Поделиться»).
            val logContext = androidx.compose.ui.platform.LocalContext.current
            SettingsRow(
                icon = { Icon(Icons.Filled.BugReport, contentDescription = null) },
                title = stringResource(R.string.settings_send_logs),
                subtitle = stringResource(R.string.settings_send_logs_hint),
                onClick = { shareAppLogs(logContext) }
            )
            var aboutOpen by remember { mutableStateOf(false) }
            SettingsRow(
                icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                title = stringResource(R.string.settings_about),
                subtitle = "",
                onClick = { aboutOpen = true }
            )
            if (aboutOpen) {
                AlertDialog(
                    onDismissRequest = { aboutOpen = false },
                    title = { Text(stringResource(R.string.about_title)) },
                    text = {
                        Text(stringResource(R.string.about_text, versionName, server?.hostLabel() ?: ""))
                    },
                    confirmButton = {
                        TextButton(onClick = { aboutOpen = false }) { Text(stringResource(R.string.common_close)) }
                    }
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.settings_version, versionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            @Suppress("UNUSED_EXPRESSION") certInfos
        }
    }
}

@Composable
private fun SettingsRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (trailing != null) trailing()
            Icon(Icons.Filled.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun AppDrawerContent(
    vm: MainViewModel,
    onClose: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onCreateGroup: () -> Unit,
    onCreateChannel: () -> Unit,
    onOpenStickers: () -> Unit,
    onOpenSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val self by vm.selfUser.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val nightSchedule by vm.nightSchedule.collectAsState()
    // Переключатель меняет только режим (#5), палитра остаётся.
    val nightNow = ru.spiritus.android.ui.theme.rememberDarkTheme(themeMode, nightSchedule.first, nightSchedule.second)
    val setNight: (Boolean) -> Unit = { vm.setThemeMode(if (it) ThemeMode.DARK else ThemeMode.LIGHT) }

    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = { onSelectTab(2) }),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val user = self
            AvatarCircle(
                displayName = user?.displayName ?: "?",
                avatarUrl = user?.avatarUrl?.let { vm.api.absoluteUrl(it) },
                size = 56.dp,
                authenticated = false,
                version = user?.updatedAt
            )
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(user?.displayName ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("@" + (user?.username ?: ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        DrawerItem(Icons.Filled.Person, stringResource(R.string.drawer_my_profile)) { onSelectTab(2) }
        DrawerItem(Icons.Filled.Group, stringResource(R.string.drawer_new_group)) { onCreateGroup() }
        DrawerItem(Icons.Filled.Campaign, stringResource(R.string.drawer_new_channel)) { onCreateChannel() }
        DrawerItem(Icons.Filled.PersonSearch, stringResource(R.string.drawer_contacts)) { onSelectTab(1) }
        DrawerItem(Icons.Filled.Bookmark, stringResource(R.string.drawer_saved)) {
            scope.launch {
                var found: String? = null
                try {
                    var cursor: String? = null
                    var pages = 0
                    while (pages < 3 && found == null) {
                        val page = vm.api.chats(cursor, 50)
                        found = page.items.firstOrNull { it.type == "SELF" }?.id
                        cursor = page.nextCursor ?: break
                        pages++
                    }
                } catch (e: Exception) {
                    found = null
                }
                if (found != null) {
                    onOpenSaved(found)
                } else {
                    onClose()
                    Toast.makeText(context, context.getString(R.string.chats_empty), Toast.LENGTH_SHORT).show()
                }
            }
        }
        DrawerItem(Icons.Filled.EmojiEvents, stringResource(R.string.settings_stickers)) { onOpenStickers() }
        DrawerItem(Icons.Filled.Settings, stringResource(R.string.nav_settings)) { onSelectTab(3) }
        DrawerItem(Icons.Filled.Share, stringResource(R.string.drawer_invite)) {
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, context.getString(R.string.invite_text))
            }
            context.startActivity(android.content.Intent.createChooser(intent, null))
            onClose()
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = {
                setNight(!nightNow)
            }).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.DarkMode, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Text(stringResource(R.string.drawer_night_mode), modifier = Modifier.padding(start = 16.dp).weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = nightNow, onCheckedChange = setNight)
        }
        Spacer(Modifier.height(24.dp))
        val versionName = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
        }
        Text(
            stringResource(R.string.drawer_version, versionName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DrawerItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}

/** #87: собрать журнал в файл и открыть «Поделиться» (почта, мессенджер, файлы). */
internal fun shareAppLogs(context: android.content.Context) {
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"
    val file = ru.spiritus.android.core.AppLog.export(context, version ?: "?")
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        putExtra(android.content.Intent.EXTRA_SUBJECT, "Spiritus logs $version")
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        android.content.Intent.createChooser(send, context.getString(R.string.settings_send_logs))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
