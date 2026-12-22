package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.ConfirmDialog
import ru.spiritus.android.legacy.components.CropSquareDialog
import ru.spiritus.android.legacy.components.RemoteImage
import ru.spiritus.android.legacy.components.apiErrorText
import ru.spiritus.android.legacy.components.presenceLabel
import java.io.ByteArrayOutputStream
import java.io.File

// ---------- shared avatar photo flow (spec 1.3 sheet + 1.4 crop) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoActionsSheet(
    hasPhoto: Boolean,
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPickGallery: () -> Unit,
    onDeletePhoto: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            PhotoSheetRow(Icons.Filled.CameraAlt, stringResource(R.string.profile_take_photo)) {
                onDismiss()
                onTakePhoto()
            }
            PhotoSheetRow(Icons.Filled.PhotoLibrary, stringResource(R.string.profile_choose_gallery)) {
                onDismiss()
                onPickGallery()
            }
            if (hasPhoto) {
                PhotoSheetRow(Icons.Filled.Delete, stringResource(R.string.profile_delete_photo), error = true) {
                    onDismiss()
                    onDeletePhoto()
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_cancel))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PhotoSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    error: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            label,
            modifier = Modifier.padding(start = 16.dp),
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

// ---------- My profile (spec 1.1) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    vm: MainViewModel,
    onOpenEdit: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val self by vm.selfUser.collectAsState()
    val user = self

    var menuOpen by remember { mutableStateOf(false) }
    var photoSheetOpen by remember { mutableStateOf(false) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var qrOpen by remember { mutableStateOf(false) }
    var avatarViewerOpen by remember { mutableStateOf(false) }
    var logoutConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    // #47: правка «О себе» по тапу — диалог статуса.
    var statusDialogOpen by remember { mutableStateOf(false) }
    var dialogStatus by remember { mutableStateOf("") }
    var dialogBusy by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    fun saveStatus() {
        if (dialogBusy) return
        dialogBusy = true
        scope.launch {
            try {
                val updated = vm.api.updateMe(null, dialogStatus)
                vm.onProfileUpdated(updated)
                dialogBusy = false
                statusDialogOpen = false
                Toast.makeText(context, context.getString(R.string.profile_saved), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                dialogBusy = false
                dialogError = apiErrorText(context, e)
            }
        }
    }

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
        if (uri != null && context.contentResolver.getType(uri) == "image/gif") {
            // #173: анимированная аватарка (GIF) уходит как есть — кадрирование убило бы анимацию.
            busy = true
            scope.launch {
                try {
                    vm.onProfileUpdated(vm.api.uploadAvatarFromUri(uri))
                    errorText = null
                } catch (e: Exception) {
                    errorText = apiErrorText(context, e)
                } finally {
                    busy = false
                }
            }
        } else if (uri != null) {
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
        val file = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        takePictureLauncher.launch(uri)
    }

    fun shareProfile() {
        val u = user ?: return
        val text = "@${u.username}"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                actions = {
                    IconButton(onClick = onOpenEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.common_edit))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.common_edit)) },
                                onClick = { menuOpen = false; onOpenEdit() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_copy)) },
                                onClick = { menuOpen = false; shareProfile() }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.profile_share_qr)) },
                                onClick = { menuOpen = false; qrOpen = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.profile_switch_account)) },
                                onClick = { menuOpen = false; logoutConfirm = true }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.profile_logout)) },
                                onClick = { menuOpen = false; logoutConfirm = true }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (user != null) {
                Box(
                    Modifier.clickable(enabled = !user.avatarUrl.isNullOrBlank()) { avatarViewerOpen = true }
                ) {
                    AvatarCircle(
                        displayName = user.displayName,
                        avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                        size = 120.dp,
                        authenticated = false,
                        version = user.updatedAt
                    )
                    // #173: в профиле аватарка анимированная, если файл — GIF/анимированный WebP.
                    user.avatarUrl?.let { AnimatedAvatarOverlay(vm, vm.api.absoluteUrl(it), user.updatedAt, 120.dp) }
                }
                Spacer(Modifier.height(16.dp))
                Text(user.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    presenceLabel(user.online, user.lastSeenAt),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { photoSheetOpen = true }, enabled = !busy) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null)
                        Text(" " + stringResource(R.string.profile_change_photo))
                    }
                    OutlinedButton(onClick = onOpenEdit) {
                        Icon(Icons.Filled.Edit, contentDescription = null)
                        Text(" " + stringResource(R.string.common_edit))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.nav_settings))
                    }
                }
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
                }

                Spacer(Modifier.height(28.dp))
                Text(
                    stringResource(R.string.profile_account_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column {
                        ProfileInfoRow(
                            value = "@" + user.username,
                            caption = stringResource(R.string.profile_username_caption)
                        )
                        ProfileInfoRow(
                            value = user.statusText?.takeIf { it.isNotBlank() } ?: "—",
                            caption = stringResource(R.string.profile_about_caption),
                            onClick = {
                                dialogStatus = user?.statusText ?: ""
                                dialogError = null
                                statusDialogOpen = true
                            }
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column {
                        ProfileLinkRow(
                            icon = { Icon(Icons.Filled.Bookmark, contentDescription = null) },
                            label = stringResource(R.string.drawer_saved),
                            onClick = onOpenSaved
                        )
                        ProfileLinkRow(
                            icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                            label = stringResource(R.string.profile_sessions_row),
                            onClick = onOpenSessions
                        )
                        ProfileLinkRow(
                            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                            label = stringResource(R.string.nav_settings),
                            onClick = onOpenSettings
                        )
                    }
                }
            } else {
                CircularProgressIndicator()
            }
        }
    }

    if (photoSheetOpen) {
        PhotoActionsSheet(
            hasPhoto = user?.avatarUrl != null,
            onDismiss = { photoSheetOpen = false },
            onTakePhoto = { launchCamera() },
            onPickGallery = {
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDeletePhoto = {
                busy = true
                scope.launch {
                    try {
                        vm.onProfileUpdated(vm.api.deleteAvatar())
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
                        vm.onProfileUpdated(vm.api.uploadAvatarBytes(bytes, "avatar.jpg", "image/jpeg"))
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

    if (qrOpen && user != null) {
        QrProfileDialog(vm = vm, user = user, onDismiss = { qrOpen = false })
    }

    if (avatarViewerOpen && user?.avatarUrl != null) {
        Dialog(
            onDismissRequest = { avatarViewerOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black).clickable { avatarViewerOpen = false },
                contentAlignment = Alignment.Center
            ) {
                RemoteImage(
                    path = vm.api.absoluteUrl(user!!.avatarUrl!!) + "?v=" + (user!!.updatedAt ?: ""),
                    modifier = Modifier.fillMaxSize(),
                    authenticated = false,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                )
            }
        }
    }

    if (logoutConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.profile_logout),
            text = stringResource(R.string.profile_logout_confirm),
            confirmText = stringResource(R.string.profile_logout),
            onConfirm = {
                logoutConfirm = false
                scope.launch { vm.logout() }
            },
            onDismiss = { logoutConfirm = false }
        )
    }

    // #47: тап по «О себе» — правка статуса без перехода на экран правки.
    if (statusDialogOpen) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        AlertDialog(
            onDismissRequest = { statusDialogOpen = false },
            title = { Text(stringResource(R.string.profile_status_text)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = dialogStatus,
                        onValueChange = { if (it.length <= 255) dialogStatus = it },
                        label = { Text(stringResource(R.string.profile_status_text)) },
                        placeholder = { Text(stringResource(R.string.profile_status_hint)) },
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { saveStatus() })
                    )
                    if (dialogError != null) {
                        Text(
                            dialogError!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { saveStatus() }, enabled = !dialogBusy) {
                    if (dialogBusy) {
                        CircularProgressIndicator(Modifier.size(16.dp))
                    } else {
                        Text(stringResource(R.string.common_save))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { statusDialogOpen = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

@Composable
private fun ProfileInfoRow(value: String, caption: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProfileLinkRow(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(label, modifier = Modifier.padding(start = 16.dp).weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- Edit profile (spec 1.5) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(vm: MainViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val self by vm.selfUser.collectAsState()
    val user = self

    var displayName by remember(user?.id) { mutableStateOf(user?.displayName ?: "") }
    var statusText by remember(user?.id) { mutableStateOf(user?.statusText ?: "") }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var photoSheetOpen by remember { mutableStateOf(false) }
    var cropSource by remember { mutableStateOf<Bitmap?>(null) }
    var logoutConfirm by remember { mutableStateOf(false) }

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
        if (uri != null && context.contentResolver.getType(uri) == "image/gif") {
            // #173: анимированная аватарка (GIF) уходит как есть — кадрирование убило бы анимацию.
            busy = true
            scope.launch {
                try {
                    vm.onProfileUpdated(vm.api.uploadAvatarFromUri(uri))
                    errorText = null
                } catch (e: Exception) {
                    errorText = apiErrorText(context, e)
                } finally {
                    busy = false
                }
            }
        } else if (uri != null) {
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
        val file = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        takePictureLauncher.launch(uri)
    }

    fun save() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val updated = vm.api.updateMe(
                    displayName.trim().ifBlank { null },
                    statusText
                )
                vm.onProfileUpdated(updated)
                busy = false
                Toast.makeText(context, context.getString(R.string.profile_saved), Toast.LENGTH_SHORT).show()
                onBack()
            } catch (e: Exception) {
                busy = false
                errorText = apiErrorText(context, e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_edit_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { save() }, enabled = !busy && displayName.isNotBlank()) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                        else Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.common_save))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (user != null) {
                AvatarCircle(
                    displayName = user.displayName,
                    avatarUrl = user.avatarUrl?.let { vm.api.absoluteUrl(it) },
                    size = 96.dp,
                    authenticated = false,
                    version = user.updatedAt
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { photoSheetOpen = true }) {
                    Text(stringResource(R.string.profile_change_photo))
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = displayName, onValueChange = { displayName = it; errorText = null },
                label = { Text(stringResource(R.string.profile_name_field)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); save() })
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = statusText, onValueChange = { if (it.length <= 255) statusText = it },
                label = { Text(stringResource(R.string.profile_status_text)) },
                placeholder = { Text(stringResource(R.string.profile_status_hint)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3
            )
            Text(
                "${statusText.length} / 255",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
            if (user != null) {
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    ProfileInfoRow(
                        value = "@" + user.username,
                        caption = stringResource(R.string.profile_username_caption)
                    )
                }
            }
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(32.dp))
            OutlinedButton(
                onClick = { logoutConfirm = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(" " + stringResource(R.string.profile_logout), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (photoSheetOpen) {
        PhotoActionsSheet(
            hasPhoto = user?.avatarUrl != null,
            onDismiss = { photoSheetOpen = false },
            onTakePhoto = { launchCamera() },
            onPickGallery = {
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onDeletePhoto = {
                busy = true
                scope.launch {
                    try {
                        vm.onProfileUpdated(vm.api.deleteAvatar())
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
                        vm.onProfileUpdated(vm.api.uploadAvatarBytes(bytes, "avatar.jpg", "image/jpeg"))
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

    if (logoutConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.profile_logout),
            text = stringResource(R.string.profile_logout_confirm),
            confirmText = stringResource(R.string.profile_logout),
            onConfirm = {
                logoutConfirm = false
                scope.launch { vm.logout() }
            },
            onDismiss = { logoutConfirm = false }
        )
    }
}

// ---------- QR profile (spec 1.9) ----------

@Composable
fun QrProfileDialog(vm: MainViewModel, user: UserResponse, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val server by vm.currentServer.collectAsState()
    val linkText = remember(user, server) {
        "@${user.username}" + (server?.let { " · " + it.hostLabel() } ?: "")
    }
    val qrBitmap = remember(linkText) {
        runCatching { encodeQrBitmap(linkText, 640) }.getOrNull()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_close), tint = MaterialTheme.colorScheme.onSurface)
            }
            Box(
                Modifier.size(260.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().padding(12.dp)
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("@" + user.username, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("profile", linkText))
                    Toast.makeText(context, context.getString(R.string.chat_copied), Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.profile_copy_link)) }
                OutlinedButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, linkText)
                    }
                    context.startActivity(Intent.createChooser(intent, null))
                }) { Text(stringResource(R.string.chat_copy)) }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val bmp = qrBitmap ?: return@Button
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { saveQrToGallery(context, bmp, user.username) }
                        Toast.makeText(
                            context,
                            context.getString(if (ok) R.string.profile_qr_saved else R.string.common_error_generic),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                enabled = qrBitmap != null
            ) { Text(stringResource(R.string.profile_save_image)) }
        }
    }
}

private fun encodeQrBitmap(text: String, size: Int): Bitmap {
    val writer = com.google.zxing.qrcode.QRCodeWriter()
    val matrix = writer.encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) {
        for (y in 0 until size) {
            bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
    return bitmap
}

private fun saveQrToGallery(context: Context, bitmap: Bitmap, username: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "spiritus_${username}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Spiritus")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return false
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        true
    }.getOrDefault(false)
}
