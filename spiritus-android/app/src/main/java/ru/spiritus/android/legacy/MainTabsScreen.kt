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

/** Сколько показывать «печатает…» в списке чатов после последнего события (клиент шлёт раз в 4 с) (#60). */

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
internal fun ConnectionStatusDot(state: SseConnectionState) {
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

@Composable
internal fun AppDrawerContent(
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
    val nightNow = ru.spiritus.android.legacy.theme.rememberDarkTheme(themeMode, nightSchedule.first, nightSchedule.second)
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
internal fun DrawerItem(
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
