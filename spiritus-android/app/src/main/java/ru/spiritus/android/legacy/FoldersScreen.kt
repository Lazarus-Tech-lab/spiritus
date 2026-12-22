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

internal fun parseFolderColor(raw: String?): Color? {
    if (raw.isNullOrBlank()) return null
    val hex = raw.removePrefix("#")
    val value = hex.toLongOrNull(16) ?: return null
    return when (hex.length) {
        6 -> Color(0xFF000000 or value)
        8 -> Color(value)
        else -> null
    }
}

internal val folderColorPresets = listOf(
    "#D32F2F", "#F57C00", "#AFB42B", "#388E3C", "#00796B",
    "#0288D1", "#5E35B1", "#C2185B", "#6D4C41", "#455A64"
)

@Composable
internal fun FolderEditDialog(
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
