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
