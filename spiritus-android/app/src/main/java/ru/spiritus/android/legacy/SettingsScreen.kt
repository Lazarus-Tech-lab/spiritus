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
internal fun SettingsRow(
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
