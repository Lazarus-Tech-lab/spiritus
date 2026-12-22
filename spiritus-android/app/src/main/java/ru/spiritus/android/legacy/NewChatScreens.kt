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
internal fun UserSearchList(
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
