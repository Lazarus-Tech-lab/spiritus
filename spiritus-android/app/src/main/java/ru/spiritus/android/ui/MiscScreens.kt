@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import android.widget.Toast
import android.content.Context
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.cache.ChatCache
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.components.AvatarCircle
import ru.spiritus.android.ui.components.ConfirmDialog
import ru.spiritus.android.ui.components.CropSquareDialog
import ru.spiritus.android.ui.components.EmptyPlaceholder
import ru.spiritus.android.ui.components.OnlineDot
import ru.spiritus.android.ui.components.RemoteImage
import ru.spiritus.android.ui.components.apiErrorText
import ru.spiritus.android.ui.components.avatarColorFor
import ru.spiritus.android.ui.components.formatDateOnly
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.presenceLabel
import ru.spiritus.android.ui.components.rememberLocale
import ru.spiritus.android.ui.theme.ThemeModeSelector
import ru.spiritus.android.ui.theme.rememberDarkTheme
import ru.spiritus.android.ui.theme.themeOptions

@Composable
private fun roleLabelRes(role: String?): Int = when (role) {
    "OWNER" -> R.string.role_owner
    "ADMIN" -> R.string.role_admin
    "POSTER" -> R.string.role_poster
    "SUBSCRIBER" -> R.string.role_subscriber
    else -> R.string.role_member
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatInfoScreen(
    vm: MainViewModel,
    chatId: String,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onSearchInChat: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var chat by remember(chatId) { mutableStateOf<ChatResponse?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var addDialogOpen by remember { mutableStateOf(false) }
    var roleDialogFor by remember { mutableStateOf<ParticipantResponse?>(null) }
    var removeFor by remember { mutableStateOf<ParticipantResponse?>(null) }
    // #82: описание и аватарка GROUP/CHANNEL — админ редактирует через эти диалоги.
    var descDialogOpen by remember { mutableStateOf(false) }
    var photoSheetOpen by remember { mutableStateOf(false) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        try {
            chat = vm.api.chat(chatId)
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    // #82: съёмка/галерея → обрезка квадрат → JPEG на сервер (как аватарка профиля).
    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = File(context.cacheDir, "photos")
                        val latest = dir.listFiles()?.maxByOrNull { it.lastModified() }
                        latest?.let { BitmapFactory.decodeFile(it.absolutePath) }
                    }.getOrNull()
                }
                if (bitmap != null) cropSource = bitmap
            }
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
                if (bitmap != null) cropSource = bitmap
            }
        }
    }

    fun launchCamera() {
        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
        val file = File(dir, "chat_avatar_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        takePictureLauncher.launch(uri)
    }

    LaunchedEffect(chatId) { reload() }
    LaunchedEffect(Unit) {
        // #82: описание/аватарку меняют с других устройств — перечитываем чат по chat.updated.
        SseHub.events.collect { event ->
            if (event is SseHub.SseEvent.Chat && event.payload.chatId == chatId &&
                event.payload.type == ChatEventPayload.CHAT_UPDATED) {
                reload()
            }
        }
    }

    val c = chat
    val myRole = c?.participants?.firstOrNull { it.userId == selfId }?.role
    val isOwner = myRole == "OWNER"
    val isGroupOrChannel = c != null && (c.type == "GROUP" || c.type == "CHANNEL")
    val canManage = isOwner && isGroupOrChannel
    // #82: описание и аватарку GROUP/CHANNEL правит OWNER и ADMIN (как и на бэкенде).
    val canEditProfile = (myRole == "OWNER" || myRole == "ADMIN") && isGroupOrChannel
    val title = when (c?.type) {
        "SELF" -> stringResource(R.string.chat_saved_messages)
        else -> c?.displayTitle(selfId) ?: ""
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_info)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { onSearchInChat(chatId) }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.chat_search_hint))
                    }
                }
            )
        }
    ) { padding ->
        when {
            loading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            errorText != null && c == null -> Box(Modifier.padding(padding).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { loading = true; scope.launch { reload() } }) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
            c != null -> LazyColumn(
                Modifier.padding(padding).fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "header") {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Box {
                            AvatarCircle(
                                displayName = title.ifBlank { "?" },
                                avatarUrl = c.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                size = 88.dp,
                                authenticated = false,
                                version = c.updatedAt
                            )
                            // #82: OWNER/ADMIN меняют аватарку Groups/Channels (камера/галерея/удаление).
                            if (canEditProfile) {
                                IconButton(
                                    onClick = { photoSheetOpen = true },
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(32.dp)
                                        .background(MaterialTheme.colorScheme.surface, CircleShape)
                                ) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = stringResource(R.string.chat_profile_change_avatar),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            when (c.type) {
                                "GROUP" -> stringResource(R.string.chat_group_members, c.participants.size)
                                "CHANNEL" -> stringResource(R.string.chat_channel_subscribers)
                                "SELF" -> stringResource(R.string.chat_saved_messages)
                                "SECRET" -> stringResource(R.string.secret_hint_expires)
                                else -> c.otherParticipant(selfId)?.let { presenceLabel(it.online, it.lastSeenAt) } ?: ""
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (myRole != null) {
                            Text(
                                stringResource(roleLabelRes(myRole)),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (c.type == "CHANNEL") {
                    item(key = "settings") {
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(R.string.chat_allow_comments), style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        stringResource(R.string.chat_allow_comments_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = c.allowComments,
                                    enabled = isOwner,
                                    onCheckedChange = { value ->
                                        scope.launch {
                                            try {
                                                chat = vm.api.updateChannelSettings(chatId, value)
                                            } catch (e: Exception) {
                                                errorText = apiErrorText(context, e)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // #82: описание GROUP/CHANNEL (видят все, правит OWNER/ADMIN).
                if (isGroupOrChannel) {
                    item(key = "description") {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    stringResource(R.string.chat_profile_description),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    c.description ?: stringResource(R.string.chat_profile_no_description),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (c.description == null) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                if (canEditProfile) {
                                    Spacer(Modifier.height(4.dp))
                                    TextButton(onClick = { descDialogOpen = true }) {
                                        Text(stringResource(R.string.chat_profile_edit))
                                    }
                                }
                            }
                        }
                    }
                }

                if (canManage) {
                    item(key = "add") {
                        OutlinedButton(onClick = { addDialogOpen = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Text(" " + stringResource(R.string.chat_add_participant))
                        }
                    }
                }

                item(key = "participants_header") {
                    Text(stringResource(R.string.chat_participants), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                items(c.participants, key = { it.userId }) { p ->
                    ListItem(
                        modifier = Modifier.combinedClickable(
                            onClick = { onOpenUser(p.userId) },
                            onLongClick = { if (canManage && p.userId != selfId) roleDialogFor = p }
                        ),
                        headlineContent = {
                            Text("${p.displayName}  ", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(
                                "@${p.username}" +
                                    (p.role?.let { " · " + context.getString(roleLabelRes(it)) } ?: "") +
                                    (if (p.online) " · " + context.getString(R.string.presence_online) else ""),
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingContent = {
                            Box {
                                AvatarCircle(
                                    displayName = p.displayName,
                                    avatarUrl = p.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                    authenticated = false,
                                    version = p.updatedAt
                                )
                                OnlineDot(p.online, Modifier.align(Alignment.BottomEnd))
                            }
                        },
                        trailingContent = {
                            if (canManage && p.userId != selfId) {
                                IconButton(onClick = { roleDialogFor = p }) {
                                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.chat_change_role))
                                }
                            }
                        }
                    )
                }
                item(key = "created") {
                    Text(
                        stringResource(R.string.chat_created_at) + ": " + formatDateOnly(c.createdAt, locale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (addDialogOpen && c != null) {
        AddParticipantDialog(
            vm = vm, chat = c,
            onDismiss = { addDialogOpen = false },
            onAdded = {
                addDialogOpen = false
                scope.launch { reload() }
            }
        )
    }

    if (descDialogOpen && c != null) {
        var text by remember { mutableStateOf(c.description ?: "") }
        AlertDialog(
            onDismissRequest = { descDialogOpen = false },
            title = { Text(stringResource(R.string.chat_profile_description)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { if (it.length <= 255) text = it },
                        placeholder = { Text(stringResource(R.string.chat_profile_description_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 4,
                        enabled = !busy
                    )
                    Text(
                        "${text.length} / 255",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        descDialogOpen = false
                        busy = true
                        scope.launch {
                            try {
                                chat = vm.api.updateChatProfile(chatId, text.trim())
                                errorText = null
                                Toast.makeText(context, context.getString(R.string.chat_profile_saved), Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                errorText = apiErrorText(context, e)
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { descDialogOpen = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    // #82: аватарка чата — PhotoActionsSheet (камера/галерея/удаление) + обрезка.
    if (photoSheetOpen && c != null) {
        PhotoActionsSheet(
            hasPhoto = c.avatarUrl != null,
            onDismiss = { photoSheetOpen = false },
            onTakePhoto = { launchCamera() },
            onPickGallery = {
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDeletePhoto = {
                busy = true
                scope.launch {
                    try {
                        chat = vm.api.deleteChatAvatar(chatId)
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

    cropSource?.let { bitmap ->
        CropSquareDialog(
            source = bitmap,
            onDismiss = { cropSource = null },
            onConfirm = { cropped ->
                cropSource = null
                busy = true
                scope.launch {
                    try {
                        val bytes = withContext(Dispatchers.IO) {
                            val stream = ByteArrayOutputStream()
                            cropped.compress(Bitmap.CompressFormat.JPEG, 92, stream)
                            stream.toByteArray()
                        }
                        chat = vm.api.uploadChatAvatarBytes(chatId, bytes, "avatar.jpg", "image/jpeg")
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

    roleDialogFor?.let { p ->
        val roles = if (c?.type == "CHANNEL") listOf("OWNER", "ADMIN", "POSTER", "SUBSCRIBER")
        else listOf("OWNER", "MEMBER")
        AlertDialog(
            onDismissRequest = { roleDialogFor = null },
            title = { Text(stringResource(R.string.chat_change_role)) },
            text = {
                Column {
                    Text("${p.displayName} (@${p.username})")
                    Spacer(Modifier.height(8.dp))
                    for (r in roles) {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    try {
                                        chat = vm.api.setParticipantRole(chatId, p.userId, r)
                                    } catch (e: Exception) {
                                        errorText = apiErrorText(context, e)
                                    }
                                }
                                roleDialogFor = null
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = p.role == r, onClick = null)
                            Text(stringResource(roleLabelRes(r)), Modifier.padding(start = 8.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        val target = p
                        roleDialogFor = null
                        removeFor = target
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Text(" " + stringResource(R.string.chat_remove_participant))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { roleDialogFor = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    removeFor?.let { p ->
        ConfirmDialog(
            title = stringResource(R.string.chat_remove_participant),
            text = "${p.displayName} (@${p.username})",
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                removeFor = null
                scope.launch {
                    try {
                        vm.api.removeParticipant(chatId, p.userId)
                        reload()
                    } catch (e: Exception) {
                        errorText = apiErrorText(context, e)
                    }
                }
            },
            onDismiss = { removeFor = null }
        )
    }
}

@Composable
private fun AddParticipantDialog(
    vm: MainViewModel,
    chat: ChatResponse,
    onDismiss: () -> Unit,
    onAdded: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UserResponse>>(emptyList()) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var pendingRole by remember { mutableStateOf("SUBSCRIBER") }

    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        runCatching { vm.api.searchUsers(q) }
            .onSuccess { results = it.filter { u -> chat.participants.none { it2 -> it2.userId == u.id } } }
            .onFailure { errorText = apiErrorText(context, it) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_add_participant)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it; errorText = null },
                    placeholder = { Text(stringResource(R.string.search_users_hint)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                if (chat.type == "CHANNEL") {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (r in listOf("SUBSCRIBER", "POSTER", "ADMIN")) {
                            FilterChip(
                                selected = pendingRole == r,
                                onClick = { pendingRole = r },
                                label = { Text(stringResource(roleLabelRes(r))) }
                            )
                        }
                    }
                }
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(8.dp))
                if (results.isEmpty()) {
                    Text(stringResource(R.string.search_users_empty), style = MaterialTheme.typography.bodyMedium)
                }
                for (user in results) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = busyId == null) {
                                busyId = user.id
                                scope.launch {
                                    try {
                                        vm.api.addParticipant(
                                            chat.id, user.id,
                                            if (chat.type == "CHANNEL") pendingRole else null
                                        )
                                        onAdded()
                                    } catch (e: Exception) {
                                        errorText = apiErrorText(context, e)
                                    } finally {
                                        busyId = null
                                    }
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarCircle(
                            displayName = user.displayName,
                            avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                            size = 40.dp, authenticated = false, version = user.updatedAt
                        )
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(user.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("@${user.username}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        if (busyId == user.id) CircularProgressIndicator(Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        }
    )
}

// ---------------- New chat / create ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onCreateChannel: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_chat_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth().clickable { onCreateGroup() }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Group, contentDescription = null)
                    Text(" " + stringResource(R.string.new_chat_group), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            Card(Modifier.fillMaxWidth().clickable { onCreateChannel() }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Campaign, contentDescription = null)
                    Text(" " + stringResource(R.string.new_chat_channel), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Person, contentDescription = null)
                Text(" " + stringResource(R.string.new_chat_direct), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            Text(stringResource(R.string.search_users_hint), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            UserSearchList(vm = vm, onOpenUser = onOpenUser, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun UserSearchList(
    vm: MainViewModel,
    onOpenUser: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UserResponse>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) { results = emptyList(); searched = false; return@LaunchedEffect }
        delay(350)
        loading = true
        try {
            results = vm.api.searchUsers(q)
            searched = true
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    Column(modifier) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.search_users_hint)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            errorText != null -> Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            !searched -> EmptyPlaceholder(stringResource(R.string.search_users_empty), Modifier.fillMaxWidth())
            results.isEmpty() -> EmptyPlaceholder(stringResource(R.string.search_users_no_results), Modifier.fillMaxWidth())
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(results, key = { it.id }) { user ->
                    ListItem(
                        modifier = Modifier.clickable { onOpenUser(user.id) },
                        headlineContent = { Text(user.displayName, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text("@${user.username}") },
                        leadingContent = {
                            Box {
                                AvatarCircle(
                                    displayName = user.displayName,
                                    avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                    authenticated = false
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateChatScreen(
    vm: MainViewModel,
    type: String,
    onBack: () -> Unit,
    onCreated: (chatId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<UserResponse>>(emptyList()) }
    var loadingSearch by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<List<UserResponse>>(emptyList()) }
    var channelRoles by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val isChannel = type == "CHANNEL"

    LaunchedEffect(query) {
        val q = query.trim().removePrefix("@")
        if (q.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        loadingSearch = true
        runCatching { vm.api.searchUsers(q) }
            .onSuccess { results = it }
            .onFailure { errorText = apiErrorText(context, it) }
        loadingSearch = false
    }

    fun toggle(user: UserResponse) {
        selected = if (selected.any { it.id == user.id }) {
            selected.filter { it.id != user.id }
        } else {
            selected + user
        }
        if (isChannel && user.id !in channelRoles) {
            channelRoles = channelRoles + (user.id to "SUBSCRIBER")
        }
    }

    fun create() {
        busy = true
        scope.launch {
            try {
                val request = if (isChannel) {
                    ru.spiritus.android.data.CreateChatRequest(
                        type = "CHANNEL",
                        title = title.trim(),
                        allowComments = true,
                        participantIds = selected.filter { channelRoles[it.id] == "ADMIN" }.map { it.id },
                        posterIds = selected.filter { channelRoles[it.id] == "POSTER" }.map { it.id },
                        subscriberIds = selected.filter { channelRoles[it.id] == "SUBSCRIBER" }.map { it.id }
                    )
                } else {
                    ru.spiritus.android.data.CreateChatRequest(
                        type = "GROUP",
                        title = title.trim(),
                        participantIds = selected.map { it.id }
                    )
                }
                val created = vm.api.createChat(request)
                busy = false
                onCreated(created.id)
            } catch (e: Exception) {
                busy = false
                errorText = apiErrorText(context, e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isChannel) R.string.new_chat_channel else R.string.new_chat_group)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            OutlinedTextField(
                value = title, onValueChange = { title = it; errorText = null },
                label = { Text(stringResource(if (isChannel) R.string.new_channel_title_hint else R.string.new_group_title_hint)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.chat_pick_participants), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (selected.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                for (user in selected) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarCircle(displayName = user.displayName, avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) }, size = 36.dp, authenticated = false)
                        Column(Modifier.padding(start = 10.dp).weight(1f)) {
                            Text(user.displayName, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            Text("@${user.username}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        if (isChannel) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (r in listOf("SUBSCRIBER", "POSTER", "ADMIN")) {
                                    FilterChip(
                                        selected = channelRoles[user.id] == r,
                                        onClick = { channelRoles = channelRoles + (user.id to r) },
                                        label = { Text(stringResource(roleLabelRes(r)), style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_users_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            if (loadingSearch) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            for (user in results) {
                val isSelected = selected.any { it.id == user.id }
                ListItem(
                    modifier = Modifier.clickable { toggle(user) },
                    headlineContent = { Text(user.displayName, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("@${user.username}") },
                    leadingContent = {
                        AvatarCircle(
                            displayName = user.displayName,
                            avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                            authenticated = false, version = user.updatedAt
                        )
                    },
                    trailingContent = {
                        if (isSelected) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                )
            }
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(16.dp))
            val canCreate = title.isNotBlank() && (isChannel || selected.isNotEmpty()) && !busy
            Button(onClick = { create() }, enabled = canCreate, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.create_chat_btn))
            }
            if (!isChannel && selected.isEmpty()) {
                Text(
                    stringResource(R.string.chat_no_participants_selected),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

// ---------------- User profile ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    vm: MainViewModel,
    userId: String,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onSearchInChat: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val selfUser by vm.selfUser.collectAsState()
    var user by remember(userId) { mutableStateOf<UserResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var openingChat by remember { mutableStateOf(false) }
    var openingSecret by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var avatarViewerOpen by remember { mutableStateOf(false) }
    var mediaTab by remember(userId) { mutableStateOf("MEDIA") }
    var mediaMessages by remember(userId) { mutableStateOf<List<ru.spiritus.android.data.MessageResponse>>(emptyList()) }
    var mediaLoading by remember { mutableStateOf(false) }
    var directChatId by remember(userId) { mutableStateOf<String?>(null) }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scrolledPastHeader by remember {
        androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex > 0 }
    }

    LaunchedEffect(userId) {
        // #31: профиль из кэша показываем мгновенно (без спиннера), сеть догоняет и переписывает.
        val cached = vm.repo.cachedUser(userId)
        if (cached != null && user == null) {
            user = cached
            loading = false
        }
        try {
            user = vm.repo.refreshUser(userId)
        } catch (e: Exception) {
            // При показанном кэше ошибку сети не показываем — тихо обновимся при следующей связи.
            if (user == null) errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(mediaTab, userId) {
        mediaLoading = true
        try {
            // Найти существующий DIRECT с этим пользователем без создания (#57)
            val existingCid = directChatId ?: run {
                try {
                    val chatsPage = vm.api.chats(cursor = null, limit = 200)
                    chatsPage.items.firstOrNull { chat ->
                        chat.type == "DIRECT" && chat.participants.any { it.userId == userId }
                    }?.id
                } catch (e: Exception) { null }
            }
            if (existingCid != null) {
                directChatId = existingCid
                val type = when (mediaTab) {
                    "MEDIA" -> "MEDIA"
                    "DOCUMENTS" -> "DOCUMENTS"
                    "LINKS" -> "LINKS"
                    else -> null
                }
                val hist = vm.api.history(existingCid, type = type, limit = 100)
                mediaMessages = if (mediaTab == "VOICE") {
                    hist.filter { m -> m.attachments.any { it.isAudio } }
                } else hist
            } else {
                mediaMessages = emptyList()
            }
        } catch (e: Exception) {
            mediaMessages = emptyList()
        } finally {
            mediaLoading = false
        }
    }

    fun ensureDirectChat(onReady: (String) -> Unit) {
        scope.launch {
            try {
                val cid = directChatId ?: vm.api.createChat(
                    ru.spiritus.android.data.CreateChatRequest(type = "DIRECT", participantIds = listOf(userId))
                ).id.also { directChatId = it }
                onReady(cid)
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (scrolledPastHeader) {
                        Column {
                            Text(user?.displayName ?: "", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text(
                                presenceLabel(user?.online == true, user?.lastSeenAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.drawer_invite)) },
                                onClick = {
                                    menuOpen = false
                                    val u = user ?: return@DropdownMenuItem
                                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, "@" + u.username)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(intent, null))
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        when {
            loading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            errorText != null && user == null -> Box(Modifier.padding(padding).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onBack) { Text(stringResource(R.string.common_back)) }
                }
            }
            user != null -> {
                val u = user!!
                val density = androidx.compose.ui.platform.LocalDensity.current
                LazyColumn(
                    state = listState,
                    modifier = Modifier.padding(padding).fillMaxSize()
                ) {
                    item(key = "header") {
                        val shrinkDp = if (listState.firstVisibleItemIndex == 0) {
                            with(density) { listState.firstVisibleItemScrollOffset.toDp().value }
                        } else {
                            120f
                        }
                        val avatarSize = (132f - shrinkDp * 0.55f).coerceIn(64f, 132f).dp
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.clickable(enabled = !u.avatarUrl.isNullOrBlank()) { avatarViewerOpen = true }
                            ) {
                                AvatarCircle(
                                    displayName = u.displayName,
                                    avatarUrl = u.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                    size = avatarSize,
                                    authenticated = false,
                                    version = u.updatedAt
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(u.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(
                                presenceLabel(u.online, u.lastSeenAt),
                                color = if (u.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            if (u.lastSeenAt != null && !u.online) {
                                Text(
                                    formatFullDateTime(u.lastSeenAt, locale),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            if (selfUser?.id != u.id) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            openingChat = true
                                            ensureDirectChat { cid ->
                                                openingChat = false
                                                onOpenChat(cid)
                                            }
                                        },
                                        enabled = !openingChat
                                    ) {
                                        if (openingChat) CircularProgressIndicator(Modifier.size(18.dp))
                                        else Icon(Icons.Filled.ChatBubble, contentDescription = null)
                                        Text(" " + stringResource(R.string.profile_chat_short))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            openingSecret = true
                                            scope.launch {
                                                try {
                                                    val chat = vm.api.createChat(
                                                        ru.spiritus.android.data.CreateChatRequest(
                                                            type = "SECRET",
                                                            participantIds = listOf(u.id)
                                                        )
                                                    )
                                                    openingSecret = false
                                                    onOpenChat(chat.id)
                                                } catch (e: Exception) {
                                                    openingSecret = false
                                                    errorText = apiErrorText(context, e)
                                                }
                                            }
                                        },
                                        enabled = !openingSecret
                                    ) {
                                        Icon(Icons.Filled.Lock, contentDescription = null)
                                        if (openingSecret) {
                                            CircularProgressIndicator(modifier = Modifier.padding(start = 8.dp).size(16.dp))
                                        }
                                        Text(" " + stringResource(R.string.secret_start))
                                    }
                                    IconButton(onClick = {
                                        ensureDirectChat { cid -> onSearchInChat(cid) }
                                    }) {
                                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.chat_search_hint))
                                    }
                                }
                            }
                            if (errorText != null) {
                                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                    item(key = "info") {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                stringResource(R.string.profile_info_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Card(Modifier.fillMaxWidth()) {
                                Column {
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("username", "@" + u.username))
                                            Toast.makeText(context, context.getString(R.string.chat_copied), Toast.LENGTH_SHORT).show()
                                        }.padding(horizontal = 16.dp, vertical = 12.dp)
                                    ) {
                                        Column {
                                            Text("@" + u.username, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                            Text(
                                                stringResource(R.string.profile_username_caption),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (!u.statusText.isNullOrBlank()) {
                                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                            Column {
                                                Text(u.statusText, style = MaterialTheme.typography.bodyLarge)
                                                Text(
                                                    stringResource(R.string.profile_about_caption),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    stickyHeader(key = "tabs_header") {
                        androidx.compose.material3.TabRow(
                            selectedTabIndex = listOf("MEDIA", "DOCUMENTS", "LINKS", "VOICE").indexOf(mediaTab).coerceAtLeast(0),
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            for (tab in listOf("MEDIA", "DOCUMENTS", "LINKS", "VOICE")) {
                                androidx.compose.material3.Tab(
                                    selected = mediaTab == tab,
                                    onClick = { mediaTab = tab },
                                    text = {
                                        Text(
                                            stringResource(
                                                when (tab) {
                                                    "MEDIA" -> R.string.chat_filter_media
                                                    "DOCUMENTS" -> R.string.chat_filter_documents
                                                    "LINKS" -> R.string.chat_filter_links
                                                    else -> R.string.media_voice_tab
                                                }
                                            )
                                        )
                                    }
                                )
                            }
                        }
                    }
                    item(key = "tab_content") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            if (mediaLoading) {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            } else if (mediaMessages.isEmpty()) {
                                EmptyPlaceholder(stringResource(R.string.profile_media_empty), Modifier.fillMaxWidth())
                            } else if (mediaTab == "MEDIA") {
                                val mediaAtts = mediaMessages.flatMap { m -> m.attachments.filter { it.isImage || it.isVideo } }
                                if (mediaAtts.isEmpty()) {
                                    EmptyPlaceholder(stringResource(R.string.profile_media_empty), Modifier.fillMaxWidth())
                                } else {
                                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(mediaAtts, key = { it.id }) { att ->
                                            Box(
                                                Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (att.isImage) {
                                                    ru.spiritus.android.ui.components.RemoteImage(
                                                        path = "/api/attachments/${att.id}/content",
                                                        modifier = Modifier.fillMaxSize(),
                                                        authenticated = true
                                                    )
                                                } else {
                                                    Icon(
                                                        androidx.compose.material.icons.Icons.Filled.Movie,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else if (mediaTab == "VOICE") {
                                Column {
                                    for (m in mediaMessages) {
                                        for (att in m.attachments.filter { it.isAudio }) {
                                            VoiceBubble(vm = vm, att = att)
                                        }
                                    }
                                }
                            } else if (mediaTab == "LINKS") {
                                Column {
                                    for (m in mediaMessages) {
                                        if (!m.body.isNullOrBlank()) {
                                            Text(
                                                TextStyles.strip(m.body),
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                maxLines = 3
                                            )
                                        }
                                    }
                                }
                            } else {
                                Column {
                                    for (m in mediaMessages) {
                                        for (att in m.attachments) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    androidx.compose.material.icons.Icons.Filled.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    if (att.isSticker) stringResource(R.string.chat_preview_sticker) else att.fileName,
                                                    modifier = Modifier.padding(start = 12.dp),
                                                    maxLines = 1
                                                )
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
    }

    if (avatarViewerOpen) {
        val u = user
        if (u?.avatarUrl != null) {
            Dialog(
                onDismissRequest = { avatarViewerOpen = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black).clickable { avatarViewerOpen = false },
                    contentAlignment = Alignment.Center
                ) {
                    RemoteImage(
                        path = vm.api.absoluteUrl(u.avatarUrl!!) + "?v=" + (u.updatedAt ?: ""),
                        modifier = Modifier.fillMaxSize(),
                        authenticated = false,
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }
            }
        }
    }
}

// ---------------- Folders ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var folders by remember { mutableStateOf<List<ru.spiritus.android.data.ChatFolderResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<ru.spiritus.android.data.ChatFolderResponse?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<ru.spiritus.android.data.ChatFolderResponse?>(null) }

    suspend fun reload() {
        try {
            val fresh = vm.api.chatFolders()
            folders = fresh
            // Успешную загрузку кладём в кэш: экран «Чаты» и следующий запуск покажут её без сети.
            ChatCache.saveFolders(context, fresh)
            errorText = null
        } catch (e: Exception) {
            // При показанном (кэшированном) списке ошибку не выводим — тихо обновимся позже.
            if (folders.isEmpty()) errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    // cache-first: сначала папки из кэша (мгновенно, без спиннера), затем сеть.
    LaunchedEffect(Unit) {
        folders = ChatCache.loadFolders(context)
        if (folders.isNotEmpty()) loading = false
        reload()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.folders_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { creating = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.folders_new))
                    }
                }
            )
        }
    ) { padding ->
        when {
            loading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            errorText != null && folders.isEmpty() -> Box(Modifier.padding(padding).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error)
            }
            folders.isEmpty() -> EmptyPlaceholder(stringResource(R.string.folders_empty), Modifier.padding(padding).fillMaxSize())
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(folders, key = { it.id }) { folder ->
                    ListItem(
                        headlineContent = { Text(folder.title, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(stringResource(R.string.folders_chats_count, folder.chatCount)) },
                        leadingContent = {
                            Box(
                                Modifier.size(36.dp).clip(CircleShape)
                                    .background(parseFolderColor(folder.color) ?: avatarColorFor(folder.id))
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { editing = folder }) {
                                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.common_edit))
                                }
                                IconButton(onClick = { deleteFor = folder }) {
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    if (creating) {
        FolderEditDialog(
            vm = vm, existing = null,
            onDismiss = { creating = false },
            onSaved = { creating = false; scope.launch { reload() } }
        )
    }
    editing?.let { folder ->
        FolderEditDialog(
            vm = vm, existing = folder,
            onDismiss = { editing = null },
            onSaved = { editing = null; scope.launch { reload() } }
        )
    }
    deleteFor?.let { folder ->
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            text = stringResource(R.string.folders_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                deleteFor = null
                scope.launch {
                    runCatching { vm.api.deleteChatFolder(folder.id) }
                    reload()
                }
            },
            onDismiss = { deleteFor = null }
        )
    }
}

private fun parseFolderColor(raw: String?): Color? {
    if (raw.isNullOrBlank()) return null
    val hex = raw.removePrefix("#")
    val value = hex.toLongOrNull(16) ?: return null
    return when (hex.length) {
        6 -> Color(0xFF000000 or value)
        8 -> Color(value)
        else -> null
    }
}

private val folderColorPresets = listOf(
    "#D32F2F", "#F57C00", "#AFB42B", "#388E3C", "#00796B",
    "#0288D1", "#5E35B1", "#C2185B", "#6D4C41", "#455A64"
)

@Composable
private fun FolderEditDialog(
    vm: MainViewModel,
    existing: ru.spiritus.android.data.ChatFolderResponse?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: folderColorPresets.first()) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.folders_new else R.string.common_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = title, onValueChange = { title = it; errorText = null },
                    label = { Text(stringResource(R.string.folders_title_hint)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.folders_color), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in folderColorPresets) {
                        val c = parseFolderColor(preset) ?: Color.Gray
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(c)
                                .clickable { color = preset },
                            contentAlignment = Alignment.Center
                        ) {
                            if (color == preset) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (title.isBlank() || busy) return@TextButton
                    busy = true
                    scope.launch {
                        try {
                            if (existing == null) {
                                vm.api.createChatFolder(title.trim(), color, null)
                            } else {
                                vm.api.updateChatFolder(existing.id, title.trim(), color, existing.sortOrder)
                            }
                            busy = false
                            onSaved()
                        } catch (e: Exception) {
                            busy = false
                            errorText = apiErrorText(context, e)
                        }
                    }
                },
                enabled = title.isNotBlank() && !busy
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

// ---------------- Sessions ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(vm: MainViewModel, onBack: () -> Unit, onLoggedOut: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val loggedIn by vm.isLoggedIn.collectAsState()

    var sessions by remember { mutableStateOf<List<ru.spiritus.android.data.SessionResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var revokeFor by remember { mutableStateOf<ru.spiritus.android.data.SessionResponse?>(null) }
    var showLogoutAll by remember { mutableStateOf(false) }

    LaunchedEffect(loggedIn) {
        if (!loggedIn) onLoggedOut()
    }

    suspend fun reload() {
        try {
            sessions = vm.api.sessions()
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sessions_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorText != null && sessions.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error)
                }
                sessions.isEmpty() -> EmptyPlaceholder(stringResource(R.string.sessions_empty), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(sessions, key = { it.id }) { s ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    s.deviceName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.sessions_unknown_device),
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            supportingContent = {
                                Column {
                                    if (s.current) {
                                        Text(stringResource(R.string.sessions_current), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                                    }
                                    s.lastActivityAt?.let {
                                        Text(stringResource(R.string.sessions_last_activity, formatFullDateTime(it, locale)), style = MaterialTheme.typography.bodySmall)
                                    }
                                    s.ipAddress?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            trailingContent = {
                                TextButton(onClick = { revokeFor = s }) {
                                    Text(stringResource(R.string.sessions_revoke))
                                }
                            }
                        )
                    }
                }
            }
            if (errorText != null && sessions.isNotEmpty()) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            val all = vm.api.sessions()
                            for (sess in all.filter { !it.current }) {
                                runCatching { vm.api.revokeSession(sess.id) }
                            }
                            reload()
                        } catch (e: Exception) {
                            errorText = apiErrorText(context, e)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) { Text(stringResource(R.string.sessions_revoke_others)) }
            OutlinedButton(
                onClick = { showLogoutAll = true },
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) { Text(stringResource(R.string.profile_logout_all)) }
        }
    }

    revokeFor?.let { s ->
        ConfirmDialog(
            title = stringResource(R.string.sessions_revoke),
            text = s.deviceName ?: stringResource(R.string.sessions_unknown_device),
            confirmText = stringResource(R.string.sessions_revoke),
            onConfirm = {
                revokeFor = null
                scope.launch {
                    try {
                        vm.api.revokeSession(s.id)
                        if (s.current) {
                            vm.logout()
                        } else {
                            reload()
                        }
                    } catch (e: Exception) {
                        errorText = apiErrorText(context, e)
                    }
                }
            },
            onDismiss = { revokeFor = null }
        )
    }
    if (showLogoutAll) {
        ConfirmDialog(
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

// ---------------- Admin ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()

    var maxMb by remember { mutableStateOf("") }
    var updatedAt by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val s = vm.api.adminSettings()
            maxMb = s.maxUploadSizeMb?.toString() ?: ""
            updatedAt = s.updatedAt
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.admin_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        if (loading) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            Column(Modifier.padding(padding).fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = maxMb, onValueChange = { maxMb = it.filter { c -> c.isDigit() }; saved = false; errorText = null },
                    label = { Text(stringResource(R.string.admin_max_upload)) },
                    supportingText = { Text(stringResource(R.string.admin_max_upload_hint)) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                if (updatedAt != null) {
                    Text(
                        formatFullDateTime(updatedAt, locale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error)
                }
                if (saved) {
                    Text(stringResource(R.string.profile_saved), color = MaterialTheme.colorScheme.primary)
                }
                Button(
                    onClick = {
                        val value = maxMb.toIntOrNull()
                        if (value == null || value !in 1..100) {
                            errorText = context.getString(R.string.admin_max_upload_hint)
                            return@Button
                        }
                        busy = true
                        scope.launch {
                            try {
                                val s = vm.api.updateAdminSettings(value)
                                updatedAt = s.updatedAt
                                saved = true
                                errorText = null
                            } catch (e: Exception) {
                                errorText = apiErrorText(context, e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.admin_save))
                }
            }
        }
    }
}

// ---------------- Theme & language pickers ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerScreen(vm: MainViewModel, onBack: () -> Unit) {
    val current by vm.themePalette.collectAsState()
    val mode by vm.themeMode.collectAsState()
    val nightSchedule by vm.nightSchedule.collectAsState()
    val textScale by vm.textScale.collectAsState()
    val options = themeOptions(rememberDarkTheme(mode, nightSchedule.first, nightSchedule.second))
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.theme_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            item(key = "mode_radios") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(stringResource(R.string.theme_mode_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    ThemeModeSelector(
                        mode = mode,
                        nightFrom = nightSchedule.first,
                        nightTo = nightSchedule.second,
                        onMode = vm::setThemeMode,
                        onSchedule = vm::setNightSchedule
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.appearance_text_size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("A", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = textScale,
                            onValueChange = { vm.setTextScale(it) },
                            valueRange = 0.85f..1.3f,
                            steps = 8,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                        )
                        Text("A", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "${(textScale * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.theme_palette_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            items(options, key = { it.id }) { option ->
                val label = option.labelRes?.let { stringResource(it) } ?: option.labelText
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        .clickable { vm.setThemePalette(option.id) },
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(width = 64.dp, height = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(option.previewBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                stringResource(R.string.theme_preview_text),
                                color = option.previewFg,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                    .size(14.dp).clip(CircleShape)
                                    .background(option.previewPrimary)
                            )
                        }
                        Text(label, Modifier.padding(start = 16.dp).weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (current == option.id) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguagePickerScreen(vm: MainViewModel, onBack: () -> Unit) {
    val current by vm.language.collectAsState()
    val options = listOf(
        "system" to stringResource(R.string.language_system),
        "ru" to stringResource(R.string.language_ru),
        "en" to stringResource(R.string.language_en)
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_language)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            for ((id, label) in options) {
                Row(
                    Modifier.fillMaxWidth().clickable { vm.setLanguage(id) }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = current == id, onClick = { vm.setLanguage(id) })
                    Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
