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
        ru.spiritus.android.legacy.components.CropSquareDialog(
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
        ru.spiritus.android.legacy.components.ConfirmDialog(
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
        ru.spiritus.android.legacy.components.ConfirmDialog(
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
internal fun ProfileNavRow(label: String, onClick: () -> Unit) {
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
