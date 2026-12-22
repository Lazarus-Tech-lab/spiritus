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
                                                    ru.spiritus.android.legacy.components.RemoteImage(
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
