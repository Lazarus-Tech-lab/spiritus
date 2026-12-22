@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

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
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.ConfirmDialog
import ru.spiritus.android.legacy.components.CropSquareDialog
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.OnlineDot
import ru.spiritus.android.legacy.components.RemoteImage
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.avatarColorFor
import ru.spiritus.android.legacy.components.formatDateOnly
import ru.spiritus.android.legacy.components.formatFullDateTime
import ru.spiritus.android.legacy.components.presenceLabel
import ru.spiritus.android.legacy.components.rememberLocale
import ru.spiritus.android.legacy.theme.ThemeModeSelector
import ru.spiritus.android.legacy.theme.rememberDarkTheme
import ru.spiritus.android.legacy.theme.themeOptions

@Composable
internal fun roleLabelRes(role: String?): Int = when (role) {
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
internal fun AddParticipantDialog(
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
