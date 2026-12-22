@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import ru.spiritus.android.legacy.components.AttachmentCache
import ru.spiritus.android.legacy.components.BitmapCache
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.legacy.components.ConfirmDialog
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.apiErrorText
import java.io.File

/** Downloads a sticker WebM once and extracts its first frame as a Bitmap preview. */
@Composable
fun rememberStickerPreview(
    vm: MainViewModel,
    packId: String,
    stickerId: String
): Bitmap? {
    val context = LocalContext.current
    val state by produceState<Bitmap?>(null, packId, stickerId) {
        val memKey = "stickerframe:$stickerId"
        BitmapCache.get(memKey)?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                // Frame disk cache first (survives restarts, no re-extraction).
                val frameFile = AttachmentCache.file(context, "stickerframe_$stickerId.jpg")
                if (frameFile.exists() && frameFile.length() > 0) {
                    BitmapFactory.decodeFile(frameFile.absolutePath)
                } else {
                    // Один ключ на стикер во всех местах (чат, пак, панель) — файл скачивается один раз.
                    val file = AttachmentCache.obtain(context, "sticker_$stickerId") { dest ->
                        vm.api.downloadStickerTo(packId, stickerId, dest)
                    }
                    if (stickerFileIsImage(file)) {
                        // WebP с альфой: кадр через MediaMetadataRetriever даёт чёрный фон.
                        decodeStickerBitmap(file)
                    } else {
                        val retriever = MediaMetadataRetriever()
                        retriever.setDataSource(file.absolutePath)
                        val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        retriever.release()
                        if (frame != null) {
                            runCatching {
                                frameFile.outputStream().use { out ->
                                    frame.compress(Bitmap.CompressFormat.JPEG, 85, out)
                                }
                            }
                        }
                        frame
                    }
                }
            }.getOrNull()
        }
        value?.let { BitmapCache.put(memKey, it) }
    }
    return state
}

@Composable
fun StickerPreviewThumb(
    vm: MainViewModel,
    packId: String,
    sticker: StickerResponse,
    modifier: Modifier = Modifier
) {
    val bitmap = rememberStickerPreview(vm, packId, sticker.id)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
        } else {
            Text(sticker.emoji ?: "🖼", fontSize = 24.sp)
        }
    }
}

// ---------------- Manager (catalog + mine) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickersScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenPack: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selfUser by vm.selfUser.collectAsState()

    var mine by remember { mutableStateOf<List<StickerPackResponse>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<StickerPackResponse>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var createOpen by remember { mutableStateOf(false) }

    suspend fun reload() {
        try {
            mine = vm.api.myStickerPacks()
            catalog = vm.api.stickerPacksCatalog(query.trim().ifBlank { null })
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }
    // #13: после сохранения стикера из редактора список паков и каталог обновляются
    LaunchedEffect(Unit) { vm.stickerPacksChanged.collect { reload() } }
    LaunchedEffect(query) {
        if (query.isBlank()) return@LaunchedEffect
        delay(350)
        runCatching { vm.api.stickerPacksCatalog(query.trim()) }
            .onSuccess { catalog = it }
            .onFailure { errorText = apiErrorText(context, it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stickers_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    IconButton(onClick = { createOpen = true }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.stickers_create))
                    }
                }
            )
        }
    ) { padding ->
        when {
            loading -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
                item(key = "search") {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.stickers_search_hint)) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        singleLine = true
                    )
                }
                if (errorText != null) {
                    item(key = "error") {
                        Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
                    }
                }
                item(key = "mine_header") {
                    Text(stringResource(R.string.stickers_my), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                }
                if (mine.isEmpty()) {
                    item(key = "mine_empty") {
                        EmptyPlaceholder(stringResource(R.string.stickers_empty_mine), Modifier.fillMaxWidth())
                    }
                } else {
                    items(mine, key = { "mine_" + it.id }) { pack ->
                        StickerPackRow(vm = vm, pack = pack, selfId = selfUser?.id, onClick = { onOpenPack(pack.id) })
                    }
                }
                item(key = "catalog_header") {
                    Text(stringResource(R.string.stickers_catalog), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                }
                val catalogFiltered = catalog.filter { c -> mine.none { it.id == c.id } }
                if (catalogFiltered.isEmpty()) {
                    item(key = "catalog_empty") {
                        EmptyPlaceholder(stringResource(R.string.stickers_empty_mine), Modifier.fillMaxWidth())
                    }
                } else {
                    items(catalogFiltered, key = { "cat_" + it.id }) { pack ->
                        StickerPackRow(vm = vm, pack = pack, selfId = selfUser?.id, onClick = { onOpenPack(pack.id) })
                    }
                }
                item(key = "bottom_spacer") { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    if (createOpen) {
        StickerPackEditDialog(
            vm = vm, existing = null,
            onDismiss = { createOpen = false },
            onSaved = { createOpen = false; scope.launch { reload() } }
        )
    }
}

@Composable
private fun StickerPackRow(
    vm: MainViewModel,
    pack: StickerPackResponse,
    selfId: String?,
    onClick: () -> Unit
) {
    ListItem(
        modifier = Modifier.clickable { onClick() },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pack.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (pack.ownerId == selfId) {
                    Text(" · " + stringResource(R.string.stickers_owner), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        supportingContent = {
            Text(stringResource(R.string.stickers_count, pack.stickerCount), maxLines = 1)
        },
        leadingContent = {
            val previewId = pack.previewStickerId
            if (previewId != null) {
                StickerPreviewThumb(
                    vm = vm, packId = pack.id,
                    sticker = StickerResponse(id = previewId, packId = pack.id),
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) { Text("😀", fontSize = 22.sp) }
            }
        },
        trailingContent = {
            if (pack.installedByMe) {
                Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.stickers_installed), tint = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

// ---------------- Pack detail ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPackScreen(
    vm: MainViewModel,
    packId: String,
    onBack: () -> Unit,
    onOpenEditor: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selfUser by vm.selfUser.collectAsState()

    var pack by remember(packId) { mutableStateOf<StickerPackResponse?>(null) }
    var stickers by remember(packId) { mutableStateOf<List<StickerResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var editOpen by remember { mutableStateOf(false) }
    var deletePackConfirm by remember { mutableStateOf(false) }
    var deleteStickerFor by remember { mutableStateOf<StickerResponse?>(null) }

    suspend fun reload() {
        try {
            val detail = vm.api.stickerPackDetail(packId)
            pack = detail.pack
            stickers = detail.stickers.sortedBy { it.sortOrder ?: 0 }
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(packId) { reload() }
    // #13: редактор/удаление стикера сообщают об изменении пака — перечитываем без возврата по ключу
    LaunchedEffect(packId) { vm.stickerPacksChanged.collect { reload() } }

    val currentPack = pack
    val isOwner = currentPack != null && selfUser?.id == currentPack.ownerId

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(currentPack?.title ?: stringResource(R.string.stickers_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    if (isOwner) {
                        IconButton(onClick = { editOpen = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.stickers_edit))
                        }
                        IconButton(onClick = { deletePackConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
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
            currentPack == null -> Box(Modifier.padding(padding).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorText ?: stringResource(R.string.common_error_generic), color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { loading = true; scope.launch { reload() } }) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
            else -> Column(Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
                Text(currentPack.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                if (!currentPack.description.isNullOrBlank()) {
                    Text(currentPack.description!!, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    stringResource(R.string.stickers_count, currentPack.stickerCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isOwner) {
                        if (currentPack.installedByMe) {
                            OutlinedButton(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching { vm.api.uninstallStickerPack(packId) }
                                            .onSuccess { reload() }
                                            .onFailure { errorText = apiErrorText(context, it) }
                                        busy = false
                                    }
                                },
                                enabled = !busy
                            ) { Text(stringResource(R.string.stickers_uninstall)) }
                        } else {
                            Button(
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        runCatching { vm.api.installStickerPack(packId) }
                                            .onSuccess { reload() }
                                            .onFailure { errorText = apiErrorText(context, it) }
                                        busy = false
                                    }
                                },
                                enabled = !busy
                            ) { Text(stringResource(R.string.stickers_install)) }
                        }
                    }
                    if (isOwner) {
                        OutlinedButton(
                            onClick = onOpenEditor,
                            enabled = !busy
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Text(" " + stringResource(R.string.stickers_add))
                        }
                    }
                }
                if (stickers.isEmpty()) {
                    EmptyPlaceholder(stringResource(R.string.stickers_no_stickers), Modifier.fillMaxWidth())
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(stickers, key = { it.id }) { sticker ->
                            Box(
                                Modifier.aspectRatio(1f)
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = { if (isOwner) deleteStickerFor = sticker }
                                    )
                            ) {
                                StickerPreviewThumb(
                                    vm = vm, packId = packId, sticker = sticker,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (editOpen && currentPack != null) {
        StickerPackEditDialog(
            vm = vm, existing = currentPack,
            onDismiss = { editOpen = false },
            onSaved = { editOpen = false; scope.launch { reload() } }
        )
    }
    if (deletePackConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            text = stringResource(R.string.stickers_delete_pack_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                deletePackConfirm = false
                scope.launch {
                    runCatching { vm.api.deleteStickerPack(packId) }
                    onBack()
                }
            },
            onDismiss = { deletePackConfirm = false }
        )
    }
    deleteStickerFor?.let { sticker ->
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            text = stringResource(R.string.stickers_delete_sticker_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                deleteStickerFor = null
                scope.launch {
                    try {
                        vm.api.deleteSticker(packId, sticker.id)
                        reload()
                    } catch (e: Exception) {
                        errorText = apiErrorText(context, e)
                    }
                }
            },
            onDismiss = { deleteStickerFor = null }
        )
    }
}

@Composable
private fun StickerPackEditDialog(
    vm: MainViewModel,
    existing: StickerPackResponse?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    var isPublic by remember { mutableStateOf(existing?.isPublic ?: true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.stickers_create else R.string.stickers_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = title, onValueChange = { if (it.length <= 64) title = it; errorText = null },
                    label = { Text(stringResource(R.string.stickers_pack_name)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description, onValueChange = { if (it.length <= 512) description = it },
                    label = { Text(stringResource(R.string.stickers_pack_desc)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.stickers_public), modifier = Modifier.weight(1f))
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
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
                                vm.api.createStickerPack(title.trim(), description.trim().ifBlank { null }, isPublic)
                            } else {
                                vm.api.updateStickerPack(existing.id, title.trim(), description.trim().ifBlank { null }, null, isPublic)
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

// ---------------- Pack sheet (тап по стикеру в чате) ----------------

/**
 * Окно стикерпака по тапу на стикер в чате: заголовок, сетка стикеров и «Добавить»/«Убрать».
 * Сознательно не открываем отдельный экран: `ChatScreen` остаётся в композиции, поэтому
 * играющий фоновый плеер (голосовое/видео) не останавливается при тапе на стикер.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPackSheet(
    vm: MainViewModel,
    packId: String,
    onDismiss: () -> Unit,
    onOpenFull: () -> Unit = {},
    /** #170: если задан — тап по стикеру отправляет его в чат (окно закрывается). */
    onSendSticker: ((stickerId: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selfUser by vm.selfUser.collectAsState()

    var pack by remember(packId) { mutableStateOf<StickerPackResponse?>(null) }
    var stickers by remember(packId) { mutableStateOf<List<StickerResponse>>(emptyList()) }
    var loading by remember(packId) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        try {
            val detail = vm.api.stickerPackDetail(packId)
            pack = detail.pack
            stickers = detail.stickers.sortedBy { it.sortOrder ?: 0 }
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(packId) { reload() }

    fun toggleInstall() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val current = pack
                if (current != null && current.installedByMe) vm.api.uninstallStickerPack(packId)
                else vm.api.installStickerPack(packId)
                vm.notifyStickerPacksChanged()
                reload()
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                busy = false
            }
        }
    }

    val currentPack = pack
    val isOwner = currentPack != null && selfUser?.id == currentPack.ownerId

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            when {
                loading -> Box(
                    Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }

                currentPack == null -> Text(
                    errorText ?: stringResource(R.string.common_error_generic),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )

                else -> {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                currentPack.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                stringResource(R.string.stickers_count, currentPack.stickerCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onOpenFull) {
                            Icon(
                                Icons.Filled.OpenInNew,
                                contentDescription = stringResource(R.string.sticker_pack_open)
                            )
                        }
                    }
                    if (!currentPack.description.isNullOrBlank()) {
                        Text(
                            currentPack.description!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    if (errorText != null) {
                        Text(
                            errorText!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    if (stickers.isEmpty()) {
                        EmptyPlaceholder(stringResource(R.string.stickers_no_stickers), Modifier.fillMaxWidth())
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxWidth().height(300.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(stickers, key = { it.id }) { sticker ->
                                Box(
                                    Modifier.aspectRatio(1f).then(
                                        if (onSendSticker != null) {
                                            Modifier.clip(RoundedCornerShape(12.dp)).clickable { onSendSticker(sticker.id) }
                                        } else Modifier
                                    )
                                ) {
                                    StickerPreviewThumb(
                                        vm = vm, packId = packId, sticker = sticker,
                                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isOwner) {
                            if (currentPack.installedByMe) {
                                OutlinedButton(
                                    onClick = { toggleInstall() },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.stickers_uninstall)) }
                            } else {
                                Button(
                                    onClick = { toggleInstall() },
                                    enabled = !busy,
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.stickers_install)) }
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenFull,
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(R.string.sticker_pack_open)) }
                    }
                }
            }
        }
    }
}

// ---------------- Picker sheet (in chat) ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPickerSheet(
    vm: MainViewModel,
    onDismiss: () -> Unit,
    onPick: (stickerId: String) -> Unit
) {
    val context = LocalContext.current
    var packs by remember { mutableStateOf<List<StickerPackResponse>>(emptyList()) }
    var selectedPackId by remember { mutableStateOf<String?>(null) }
    var stickers by remember { mutableStateOf<List<StickerResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            packs = vm.api.myStickerPacks()
            selectedPackId = packs.firstOrNull()?.id
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    val packId = selectedPackId
    LaunchedEffect(packId) {
        if (packId == null) { stickers = emptyList(); return@LaunchedEffect }
        runCatching { vm.api.stickerPackDetail(packId) }
            .onSuccess { stickers = it.stickers.sortedBy { s -> s.sortOrder ?: 0 } }
            .onFailure { errorText = apiErrorText(context, it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            if (loading) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            } else if (packs.isEmpty()) {
                EmptyPlaceholder(stringResource(R.string.stickers_empty_mine), Modifier.fillMaxWidth())
            } else {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(packs, key = { it.id }) { pack ->
                        FilterChip(
                            selected = selectedPackId == pack.id,
                            onClick = { selectedPackId = pack.id },
                            label = { Text(pack.title, maxLines = 1) }
                        )
                    }
                }
                if (packId != null) {
                    if (stickers.isEmpty()) {
                        EmptyPlaceholder(stringResource(R.string.stickers_no_stickers), Modifier.fillMaxWidth())
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(stickers, key = { it.id }) { sticker ->
                                Box(
                                    Modifier.aspectRatio(1f)
                                        .clickable { onPick(sticker.id) }
                                ) {
                                    StickerPreviewThumb(
                                        vm = vm, packId = packId, sticker = sticker,
                                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))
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
