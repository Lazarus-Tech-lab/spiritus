package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.legacy.components.apiErrorText

/** Название личного пака, в котором хранятся GIF пользователя (#174). */
internal const val GIF_PACK_TITLE = "GIF"

/**
 * #174: раздел GIF в панели. Свои GIF хранятся в личном приватном паке «GIF» (бэкенд
 * превращает GIF в анимированный WebP-стикер), поэтому отправка идёт по обычному пути стикеров.
 * Поиск по сторонним сервисам пока не делается (исследование — #175).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GifPanelTab(vm: MainViewModel, onGifPick: (packId: String, stickerId: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val self by vm.selfUser.collectAsState()
    var pack by remember { mutableStateOf<StickerPackResponse?>(null) }
    var gifs by remember { mutableStateOf<List<StickerResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<StickerResponse?>(null) }

    suspend fun reload() {
        try {
            val mine = vm.api.myStickerPacks().firstOrNull {
                it.title == GIF_PACK_TITLE && it.ownerId == self?.id
            }
            pack = mine
            gifs = if (mine == null) emptyList()
            else vm.api.stickerPackDetail(mine.id).stickers.sortedByDescending { it.sortOrder ?: 0 }
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }
    LaunchedEffect(self?.id) { reload() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: error("empty")
                val target = pack ?: vm.api.createStickerPack(GIF_PACK_TITLE, null, false).also { pack = it }
                vm.api.addStickerBytes(target.id, bytes, "gif.gif", "image/gif")
                vm.notifyStickerPacksChanged()
                reload()
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Button(
            onClick = { picker.launch("image/gif") },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).then(Modifier), strokeWidth = 2.dp)
            else Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.gif_add))
        }
        errorText?.let {
            Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            gifs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.gif_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(gifs, key = { it.id }) { gif ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).combinedClickable(
                            onClick = { pack?.let { onGifPick(it.id, gif.id) } },
                            onLongClick = { deleteTarget = gif }
                        )
                    ) {
                        StickerPreviewThumb(
                            vm = vm, packId = gif.packId, sticker = gif,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }

    deleteTarget?.let { gif ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.gif_delete_title)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        runCatching { vm.api.deleteSticker(gif.packId, gif.id) }
                        vm.notifyStickerPacksChanged()
                        reload()
                    }
                }) { Text(stringResource(R.string.gif_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
}
