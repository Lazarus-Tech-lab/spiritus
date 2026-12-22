package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.CacheCleaner
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.cache.CacheUsageReader
import ru.spiritus.android.core.cache.StorageBreakdown
import ru.spiritus.android.core.cache.StorageStats
import ru.spiritus.android.core.cache.ChatCache
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.legacy.components.AttachmentCache
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.OnlineDot
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.formatFileSize
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExtraTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
            }
        },
        actions = { actions() }
    )
}

// ---------------- Notifications (spec 8.3) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val daemonEnabled by vm.daemonEnabled.collectAsState()
    val dm by vm.settings.notifDm.collectAsState(initial = true)
    val group by vm.settings.notifGroup.collectAsState(initial = true)
    val channel by vm.settings.notifChannel.collectAsState(initial = true)
    val showText by vm.settings.notifShowText.collectAsState(initial = true)

    Scaffold(topBar = { ExtraTopBar(stringResource(R.string.notif_settings_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            NotifToggleRow(stringResource(R.string.settings_notifications_daemon), daemonEnabled) { v ->
                vm.setDaemonEnabled(v)
            }
            // Мягкая подсказка вместо запроса при первом запуске (ROADMAP 3.2).
            val context = androidx.compose.ui.platform.LocalContext.current
            var batteryTick by remember { mutableStateOf(0) }
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
                    if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) batteryTick++
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            val batteryRestricted = remember(batteryTick, daemonEnabled) {
                daemonEnabled && !isIgnoringBatteryOptimizations(context)
            }
            if (batteryRestricted) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.notif_battery_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = { openBatteryOptimizationSettings(context) }) {
                            Text(stringResource(R.string.perm_battery_open))
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            NotifToggleRow(stringResource(R.string.notif_dm), dm) { v ->
                scope.launch { vm.settings.setNotifDm(v) }
            }
            NotifToggleRow(stringResource(R.string.notif_group), group) { v ->
                scope.launch { vm.settings.setNotifGroup(v) }
            }
            NotifToggleRow(stringResource(R.string.notif_channel), channel) { v ->
                scope.launch { vm.settings.setNotifChannel(v) }
            }
            NotifToggleRow(stringResource(R.string.notif_show_text), showText) { v ->
                scope.launch { vm.settings.setNotifShowText(v) }
            }
            // #11: пуш через UnifiedPush-дистрибьютора (демон SSE остаётся страховкой).
            PushSettingsSection(vm)
        }
    }
}

@Composable
private fun NotifToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

// ---------------- Data and storage (spec 8.5, functional subset) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DataStorageScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableStateOf(0) }
    val autoCleanDays by vm.settings.mediaAutoCleanDays.collectAsState(initial = 0)
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    // #100 + #24: размер кэша и разбивка по типам и по чатам — файлы на диске + Room-кэш ленты.
    val stats by produceState<StorageBreakdown?>(initialValue = null, selfId, refreshTick) {
        value = CacheUsageReader.compute(context, selfId)
    }
    val data = stats

    Scaffold(topBar = { ExtraTopBar(stringResource(R.string.data_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.data_cache_size), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.data_storage_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (data == null) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                    } else {
                        Text(formatFileSize(data.total), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (data != null && data.byType.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.data_breakdown), style = MaterialTheme.typography.titleSmall)
                        listOf(
                            StorageStats.TYPE_STICKERS,
                            StorageStats.TYPE_VIDEO,
                            StorageStats.TYPE_IMAGES,
                            StorageStats.TYPE_OTHER
                        ).forEach { bucket ->
                            val size = data.byType[bucket] ?: return@forEach
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(bucketLabel(bucket), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Text(formatFileSize(size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // #24: размер кэша по чатам (топ-12 + всё, что не привязано к чату).
            if (data != null && (data.byChat.isNotEmpty() || data.other > 0)) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.data_by_chat), style = MaterialTheme.typography.titleSmall)
                        data.byChat.take(12).forEach { usage ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    usage.title.ifBlank { stringResource(R.string.chat_attachment) },
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    formatFileSize(usage.size),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (data.other > 0 || data.byChat.size > 12) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.data_by_chat_other),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    formatFileSize(data.other),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.data_auto_clean), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.data_auto_clean_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 7, 30, 90).forEach { d ->
                            FilterChip(
                                selected = autoCleanDays == d,
                                onClick = { scope.launch { vm.settings.setMediaAutoCleanDays(d) } },
                                label = {
                                    Text(if (d == 0) stringResource(R.string.data_days_off) else stringResource(R.string.data_days_fmt, d))
                                }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val removed = withContext(Dispatchers.IO) {
                                    CacheCleaner.autoClean(context, vm.settings, force = true)
                                }
                                refreshTick++
                                Toast.makeText(
                                    context,
                                    context.getString(
                                        if (removed > 0) R.string.data_cleaned_old_n else R.string.data_cleaned_old,
                                        removed
                                    ),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        enabled = autoCleanDays > 0,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.data_clean_old)) }
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            clearDirectory(context.cacheDir)
                            clearDirectory(AttachmentCache.dir(context))
                            ChatCache.clear(context)
                        }
                        refreshTick++
                        Toast.makeText(context, context.getString(R.string.data_cache_cleared), Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.data_clear_cache)) }
        }
    }
}

@Composable
private fun bucketLabel(bucket: String): String = stringResource(
    when (bucket) {
        StorageStats.TYPE_STICKERS -> R.string.data_type_stickers
        StorageStats.TYPE_VIDEO -> R.string.data_type_video
        StorageStats.TYPE_IMAGES -> R.string.data_type_images
        else -> R.string.data_type_other
    }
)

private fun clearDirectory(dir: File) {
    dir.listFiles()?.forEach { child ->
        if (child.isDirectory) clearDirectory(child)
        child.delete()
    }
}

// ---------------- Global search (spec 2.4, API subset) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenUser: (String) -> Unit
) {
    val context = LocalContext.current
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var query by remember { mutableStateOf("") }
    var chats by remember { mutableStateOf<List<ru.spiritus.android.data.ChatResponse>>(emptyList()) }
    var users by remember { mutableStateOf<List<UserResponse>>(emptyList()) }
    var searchedUsers by remember { mutableStateOf(false) }
    var loadingUsers by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching { vm.api.chats(null, 100) }
            .onSuccess { chats = it.items }
            .onFailure { errorText = apiErrorText(context, it) }
    }
    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) { users = emptyList(); searchedUsers = false; return@LaunchedEffect }
        delay(350)
        loadingUsers = true
        runCatching { vm.api.searchUsers(q) }
            .onSuccess { users = it; searchedUsers = true; errorText = null }
            .onFailure { errorText = apiErrorText(context, it) }
        loadingUsers = false
    }

    val q = query.trim().removePrefix("@").lowercase()
    val matchedChats = if (q.isBlank()) emptyList() else chats.filter { c ->
        // Секретные чаты скрыты и здесь — как и в общем списке, только через профиль.
        if (c.type == "SECRET") return@filter false
        val title = if (c.type == "SELF") context.getString(R.string.chat_saved_messages) else c.displayTitle(selfId)
        title.contains(q, ignoreCase = true) || c.participants.any { it.username.contains(q, ignoreCase = true) }
    }

    Scaffold(topBar = { ExtraTopBar(stringResource(R.string.global_search_title), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.global_search_hint)) },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                singleLine = true
            )
            when {
                q.isBlank() -> EmptyPlaceholder(stringResource(R.string.global_search_hint), Modifier.fillMaxSize())
                errorText != null && matchedChats.isEmpty() && users.isEmpty() ->
                    EmptyPlaceholder(errorText!!, Modifier.fillMaxSize())
                matchedChats.isEmpty() && !searchedUsers && !loadingUsers ->
                    EmptyPlaceholder(stringResource(R.string.search_no_results_global), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (matchedChats.isNotEmpty()) {
                        item(key = "chats_header") {
                            Text(
                                stringResource(R.string.search_chats_section),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(matchedChats, key = { "chat_" + it.id }) { chat ->
                            val title = if (chat.type == "SELF") context.getString(R.string.chat_saved_messages)
                            else chat.displayTitle(selfId)
                            ListItem(
                                modifier = Modifier.clickable { onOpenChat(chat.id) },
                                headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
                                supportingContent = { Text(TextStyles.strip(chat.lastMessage?.body ?: "")) },
                                leadingContent = {
                                    val other = chat.otherParticipant(selfId)
                                    AvatarCircle(
                                        displayName = other?.displayName ?: title,
                                        avatarUrl = other?.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                        authenticated = false,
                                        version = other?.updatedAt
                                    )
                                }
                            )
                        }
                    }
                    item(key = "contacts_header") {
                        Text(
                            stringResource(R.string.search_contacts_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    if (loadingUsers) {
                        item(key = "loading_users") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                    items(users, key = { "user_" + it.id }) { user ->
                        ListItem(
                            modifier = Modifier.clickable { onOpenUser(user.id) },
                            headlineContent = { Text(user.displayName, fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text("@" + user.username) },
                            leadingContent = {
                                Box {
                                    AvatarCircle(
                                        displayName = user.displayName,
                                        avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                        authenticated = false, version = user.updatedAt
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
