@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerPackResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.legacy.components.AttachmentCache
import ru.spiritus.android.legacy.components.BitmapCache
import ru.spiritus.android.legacy.components.EmojiCategories
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.apiErrorText
import java.io.File

/** Keyword hints for emoji search (common smileys, RU+EN keywords). */
private val EmojiKeywords: Map<String, String> = mapOf(
    "😀" to "smile happy grin лицо улыбка",
    "😂" to "joy laugh tears смех слезы",
    "🤣" to "rofl laugh смех",
    "😍" to "love heart eyes любовь",
    "😘" to "kiss love поцелуй любовь",
    "🥰" to "love hearts любовь сердечки",
    "😎" to "cool sunglasses очки круто",
    "🤔" to "think thinking думает",
    "😢" to "cry sad слезы грустно",
    "😭" to "cry loud sobbing плач",
    "😡" to "angry mad злость",
    "👍" to "thumb up like лайк хорошо",
    "👎" to "thumb down dislike",
    "👏" to "clap applause аплодисменты",
    "🙏" to "pray thanks please спасибо пожалуйста",
    "🔥" to "fire hot огонь",
    "❤️" to "heart love сердце любовь",
    "💔" to "broken heart сердце разбито",
    "🎉" to "party celebration праздник",
    "🎂" to "birthday cake торт день рождения",
    "⚽" to "football soccer футбол",
    "🐶" to "dog собака щенок",
    "🐱" to "cat кот кошка",
    "🍕" to "pizza пицца",
    "🍔" to "burger бургер",
    "☕" to "coffee tea кофе чай",
    "🍺" to "beer пиво",
    "🌹" to "rose flower роза цветок",
    "☀️" to "sunny sun солнце",
    "🌙" to "moon night луна ночь",
    "⭐" to "star звезда",
    "💯" to "hundred 100 сто",
    "✅" to "check ok галочка ок",
    "❌" to "cross no крест нет",
    "❓" to "question знак вопрос",
    "❗" to "exclamation восклицание",
    "💡" to "idea bulb идея лампочка",
    "🎁" to "gift present подарок",
    "🚀" to "rocket space ракета",
    "😴" to "sleep tired сон спать",
    "🤢" to "sick nausea тошнит",
    "🥳" to "party birthday праздник",
    "🤝" to "handshake deal рукопожатие",
    "👀" to "eyes look взгляд глаза",
    "👋" to "wave hello привет пока"
)

/**
 * Integrated emoji/sticker panel (spec section 10) shown instead of the
 * system keyboard: tabs Emoji/Stickers, search, recents, pack strip,
 * long-press preview. The panel has a fixed height similar to a keyboard.
 */
@Composable
fun MessagePanel(
    vm: MainViewModel,
    onEmojiPick: (String) -> Unit,
    onStickerPick: (packId: String, stickerId: String) -> Unit,
    onOpenStickerPack: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Открываемся на последней вкладке (обычно стикеры), как в Telegram (ROADMAP 2.1).
    val panelPrefs = remember { context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE) }
    var tab by remember { mutableStateOf(panelPrefs.getString("panel_tab", "emoji") ?: "emoji") }
    LaunchedEffect(tab) { panelPrefs.edit().putString("panel_tab", tab).apply() }
    var search by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .height(340.dp)
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = tab == "emoji",
                onClick = { tab = "emoji" },
                label = { Text(stringResource(R.string.emoji_smileys)) }
            )
            FilterChip(
                selected = tab == "stickers",
                onClick = { tab = "stickers" },
                label = { Text(stringResource(R.string.stickers_title)) }
            )
            FilterChip(
                selected = tab == "gif",
                onClick = { tab = "gif" },
                label = { Text(stringResource(R.string.gif_title)) }
            )
        }
        if (tab != "gif") OutlinedTextField(
            value = search, onValueChange = { search = it },
            placeholder = {
                Text(
                    stringResource(
                        if (tab == "emoji") R.string.global_search_hint else R.string.stickers_search_hint
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true
        )

        if (tab == "emoji") {
            EmojiPanelTab(vm = vm, search = search, onEmojiPick = onEmojiPick)
        } else if (tab == "gif") {
            GifPanelTab(vm = vm, onGifPick = onStickerPick)
        } else {
            StickerPanelTab(
                vm = vm, search = search,
                onStickerPick = { packId, stickerId ->
                    scope.launch { vm.settings.pushStickerRecent("$packId:$stickerId") }
                    onStickerPick(packId, stickerId)
                },
                onOpenStickerPack = onOpenStickerPack
            )
        }
    }
}

@Composable
private fun EmojiPanelTab(vm: MainViewModel, search: String, onEmojiPick: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val recents by vm.settings.emojiRecents.collectAsState(initial = emptyList())
    var categoryIndex by remember { mutableStateOf(0) }

    val q = search.trim().lowercase()
    val emojis = remember(categoryIndex, q) {
        val all = EmojiCategories[categoryIndex].second
        if (q.isEmpty()) all else all.filter { e ->
            e.contains(q) || (EmojiKeywords[e]?.contains(q) == true)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (recents.isNotEmpty() && q.isEmpty()) {
            Text(
                "🕑",
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                style = MaterialTheme.typography.labelLarge
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(recents) { emoji ->
                    Box(
                        Modifier.clickable {
                            scope.launch { vm.settings.pushEmojiRecent(emoji) }
                            onEmojiPick(emoji)
                        }.padding(8.dp)
                    ) { Text(emoji, fontSize = 24.sp) }
                }
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(EmojiCategories.indices.toList()) { index ->
                FilterChip(
                    selected = categoryIndex == index && q.isEmpty(),
                    onClick = { categoryIndex = index },
                    label = { Text(stringResource(EmojiCategories[index].first)) }
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp)
        ) {
            items(emojis) { emoji ->
                Box(
                    Modifier.clickable {
                        scope.launch { vm.settings.pushEmojiRecent(emoji) }
                        onEmojiPick(emoji)
                    }.padding(6.dp),
                    contentAlignment = Alignment.Center
                ) { Text(emoji, fontSize = 26.sp) }
            }
        }
    }
}

private const val STICKER_RECENTS_ID = "__recents__"

@Composable
private fun StickerPanelTab(
    vm: MainViewModel,
    search: String,
    onStickerPick: (String, String) -> Unit,
    onOpenStickerPack: (String) -> Unit
) {
    val context = LocalContext.current
    val panelPrefs = remember { context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE) }
    var packs by remember { mutableStateOf<List<StickerPackResponse>>(emptyList()) }
    var details by remember { mutableStateOf<Map<String, List<StickerResponse>>>(emptyMap()) }
    var selectedPackId by remember { mutableStateOf<String?>(panelPrefs.getString("sticker_panel_pack", null)) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var previewSticker by remember { mutableStateOf<Pair<String, StickerResponse>?>(null) }
    val recents by vm.settings.stickerRecents.collectAsState(initial = emptyList())
    val favorites by vm.settings.stickerFavorites.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        try {
            val mine = vm.api.myStickerPacks()
            packs = mine
            val loaded = mutableMapOf<String, List<StickerResponse>>()
            for (pack in mine) {
                runCatching { vm.api.stickerPackDetail(pack.id) }
                    .onSuccess { loaded[pack.id] = it.stickers.sortedBy { s -> s.sortOrder ?: 0 } }
            }
            details = loaded
            // Выбран последний пункт с прошлого раза; если его больше нет — первый пак.
            val saved = selectedPackId
            val valid = saved == STICKER_RECENTS_ID || mine.any { it.id == saved }
            if (!valid) {
                selectedPackId = mine.firstOrNull()?.id
            }
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(selectedPackId) {
        selectedPackId?.let { panelPrefs.edit().putString("sticker_panel_pack", it).apply() }
    }

    val q = search.trim().lowercase()
    // Недавние: отдельный первый пункт (🕑). Разворачиваем пары "packId:stickerId" в реальные стикеры.
    val recentStickers: List<Pair<String, StickerResponse>> = remember(recents, details) {
        recents.mapNotNull { pair ->
            val parts = pair.split(":")
            if (parts.size != 2) return@mapNotNull null
            val packId = parts[0]
            val sticker = details[packId]?.firstOrNull { it.id == parts[1] } ?: return@mapNotNull null
            packId to sticker
        }
    }
    // #170: одна лента всех паков с заголовками (как в Telegram): «Недавние», затем паки.
    // В поиске — только паки с совпадением по названию (целиком) или по эмодзи (совпавшие стикеры).
    data class Section(val id: String, val title: String, val stickers: List<Pair<String, StickerResponse>>)
    val recentsTitle = stringResource(R.string.stickers_recent)
    val sections: List<Section> = remember(packs, details, recentStickers, q, recentsTitle) {
        val list = mutableListOf<Section>()
        if (recentStickers.isNotEmpty() && q.isEmpty()) list += Section(STICKER_RECENTS_ID, recentsTitle, recentStickers)
        for (pack in packs) {
            val all = (details[pack.id] ?: emptyList()).map { pack.id to it }
            val shown = when {
                q.isEmpty() || pack.title.contains(q, ignoreCase = true) -> all
                else -> all.filter { (_, st) -> (st.emoji ?: "").contains(q, ignoreCase = true) }
            }
            if (shown.isNotEmpty()) list += Section(pack.id, pack.title, shown)
        }
        list
    }
    val starts = remember(sections) { stickerSectionStarts(sections.map { it.stickers.size }) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val currentSection by remember(sections, starts) {
        androidx.compose.runtime.derivedStateOf {
            sections.getOrNull(stickerSectionAt(gridState.firstVisibleItemIndex, starts))?.id
        }
    }
    // Запоминаем секцию, на которой остановились, и открываемся на ней в следующий раз.
    LaunchedEffect(currentSection) { currentSection?.let { selectedPackId = it } }
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(sections) {
        if (restored || sections.isEmpty()) return@LaunchedEffect
        restored = true
        val idx = sections.indexOfFirst { it.id == selectedPackId }
        if (idx > 0) gridState.scrollToItem(starts[idx])
    }

    Column(Modifier.fillMaxSize()) {
        when {
            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            errorText != null -> Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            packs.isEmpty() && recentStickers.isEmpty() -> EmptyPlaceholder(stringResource(R.string.stickers_empty_mine), Modifier.fillMaxSize())
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    state = gridState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (section in sections) {
                        item(
                            key = "h-${section.id}",
                            span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) },
                            contentType = "header"
                        ) {
                            Text(
                                section.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(
                            section.stickers,
                            key = { (pid, st) -> "${section.id}/$pid:${st.id}" },
                            contentType = { "sticker" }
                        ) { (packId, sticker) ->
                            Box(
                                Modifier.aspectRatio(1f).combinedClickable(
                                    onClick = { onStickerPick(packId, sticker.id) },
                                    onLongClick = { previewSticker = packId to sticker }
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
                // Нижняя полоса: тап прокручивает ленту к секции пака, текущая секция подсвечена.
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(sections, key = { it.id }) { section ->
                        val selected = currentSection == section.id
                        val pack = packs.firstOrNull { it.id == section.id }
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable {
                                    val idx = sections.indexOfFirst { it.id == section.id }
                                    if (idx >= 0) scope.launch { gridState.animateScrollToItem(starts[idx]) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val preview = pack?.previewStickerId?.let { pid -> StickerResponse(id = pid, packId = pack.id) }
                            when {
                                section.id == STICKER_RECENTS_ID -> Text("🕑", style = MaterialTheme.typography.titleMedium)
                                preview != null -> StickerPreviewThumb(
                                    vm = vm, packId = pack.id, sticker = preview,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                )
                                else -> Text(section.title.take(1).uppercase(), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    previewSticker?.let { (packId, sticker) ->
        StickerPreviewDialog(
            vm = vm, packId = packId, sticker = sticker,
            isFavorite = "$packId:${sticker.id}" in favorites,
            onDismiss = { previewSticker = null },
            onSend = {
                previewSticker = null
                onStickerPick(packId, sticker.id)
            },
            onToggleFavorite = {
                scope.launch { vm.settings.toggleStickerFavorite("$packId:${sticker.id}") }
                previewSticker = null
            },
            onOpenPack = {
                previewSticker = null
                onOpenStickerPack(packId)
            }
        )
    }
}

@Composable
private fun StickerPreviewDialog(
    vm: MainViewModel,
    packId: String,
    sticker: StickerResponse,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onSend: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenPack: () -> Unit
) {
    val context = LocalContext.current
    val fileState by androidx.compose.runtime.produceState<File?>(null, sticker.id) {
        // Тот же ключ кэша, что в чате и в панели стикеров: файл скачивается один раз.
        value = runCatching {
            withContext(Dispatchers.IO) {
                AttachmentCache.obtain(context, "sticker_${sticker.id}") { dest ->
                    vm.api.downloadStickerTo(packId, sticker.id, dest)
                }
            }
        }.getOrNull()?.takeIf { it.exists() && it.length() > 0 }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier.size(220.dp).clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                val file = fileState
                // Новый стикер — WebP с альфой (Image), старый — WebM (VideoView).
                val isImage = remember(file) { file != null && stickerFileIsImage(file) }
                val animated = remember(file) { file != null && stickerFileIsAnimated(file) }
                val bitmap = if (isImage && file != null) {
                    remember(file) {
                        val key = "sticker:${file.absolutePath}"
                        BitmapCache.get(key) ?: decodeStickerBitmap(file)?.also { BitmapCache.put(key, it) }
                    }
                } else {
                    null
                }
                when {
                    // Анимация играет и в просмотрщике; fallback — статичный кадр/прогресс.
                    animated && file != null -> AnimatedSticker(file.absolutePath, Modifier.fillMaxSize()) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                    bitmap != null -> Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    file != null && !isImage -> AndroidView(
                        factory = { ctx ->
                            android.widget.VideoView(ctx).apply {
                                setVideoPath(file.absolutePath)
                                setOnPreparedListener { it.start() }
                                setOnCompletionListener { seekTo(0); start() }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> CircularProgressIndicator()
                }
            }
            Spacer(Modifier.size(16.dp))
            Button(onClick = onSend, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.sticker_send_desc))
            }
            TextButton(onClick = onToggleFavorite, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (isFavorite) stringResource(R.string.stickers_uninstall)
                    else "★ " + stringResource(R.string.stickers_title)
                )
            }
            TextButton(onClick = onOpenPack, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.stickers_catalog))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.common_close))
            }
        }
    }
}
