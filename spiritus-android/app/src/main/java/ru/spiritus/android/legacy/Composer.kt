@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.core.RichKind
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Поле ввода как в Telegram (ROADMAP 2.1):
 * `[😊 | Сообщение…            | 📎] [🎤/⭕ или ➤]`.
 *
 * Принимает картинки/GIF из буфера обмена и с клавиатуры (2.3): [onMediaReceived]
 * получает Uri (их нужно сразу скопировать — право на чтение временное).
 */

@Composable
fun ChatComposer(
    state: RichComposerState,
    panelOpen: Boolean,
    onTogglePanel: () -> Unit,
    onFieldFocused: () -> Unit,
    onAttach: () -> Unit,
    onMediaReceived: (List<Uri>) -> Unit,
    canSend: Boolean,
    sending: Boolean,
    onSend: () -> Unit,
    recordButton: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnMedia by rememberUpdatedState(onMediaReceived)
    val currentOnFocused by rememberUpdatedState(onFieldFocused)
    state.linkRequest?.let { range -> RichLinkDialog(state, range) }
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.weight(1f)
        ) {
            // Кнопки по центру первой строки поля: строка = lineHeight + 2×14 dp, кнопка — 48 dp,
            // ряд выровнен по низу (многострочный ввод растёт вверх) — добираем разницу снизу.
            val fieldLineHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
                MaterialTheme.typography.bodyLarge.lineHeight.toDp()
            }
            val iconBottomPad = ((fieldLineHeight + 28.dp - 48.dp) / 2).coerceAtLeast(0.dp)
            Row(verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = onTogglePanel, modifier = Modifier.padding(bottom = iconBottomPad)) {
                    Icon(
                        if (panelOpen) Icons.Filled.Keyboard else Icons.Filled.EmojiEmotions,
                        contentDescription = stringResource(R.string.emoji_picker),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // #243: системный EditText — стили видны сразу, пункты форматирования в ⋮ меню выделения.
                val formatItems = rememberFormatItems()
                RichTextField(
                    state = state,
                    hint = stringResource(R.string.chat_message_hint),
                    formatItems = formatItems,
                    onFocusChanged = { if (it) currentOnFocused() },
                    onMedia = { currentOnMedia(it) },
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onAttach, modifier = Modifier.padding(bottom = iconBottomPad)) {
                    Icon(
                        Icons.Filled.AttachFile,
                        contentDescription = stringResource(R.string.chat_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        AnimatedContent(
            targetState = canSend,
            transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
            label = "composer-action"
        ) { showSend ->
            if (showSend) {
                FilledIconButton(
                    onClick = onSend,
                    enabled = !sending,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                }
            } else {
                recordButton()
            }
        }
    }
    }
}

/** Подсказка стикеров, когда в поле одно эмодзи (spec 10.4). Вынесено из ChatScreen (#3). */
@Composable
internal fun StickerSuggestionsRow(
    vm: MainViewModel,
    text: String,
    enabled: Boolean,
    visible: Boolean,
    onPick: (packId: String, sticker: ru.spiritus.android.data.StickerResponse) -> Unit,
) {
    val currentText = text
    val singleEmoji = remember(currentText) {
        val t = currentText.trim()
        if (t.isEmpty()) null else {
            val it = java.text.BreakIterator.getCharacterInstance()
            it.setText(t)
            var count = 0
            var first = -1
            var pos = it.first()
            while (pos != java.text.BreakIterator.DONE) {
                if (first < 0) first = pos
                count++
                pos = it.next()
                if (count > 1) break
            }
            if (count == 1 && first >= 0) {
                val cp = t.codePointAt(first)
                if (cp >= 0x2190) t else null
            } else null
        }
    }
    var suggestStickers by remember { mutableStateOf<List<Pair<String, ru.spiritus.android.data.StickerResponse>>>(emptyList()) }
    LaunchedEffect(singleEmoji) {
        val emoji = singleEmoji
        if (emoji == null || !enabled) {
            suggestStickers = emptyList()
        } else {
            delay(350)
            val found = mutableListOf<Pair<String, ru.spiritus.android.data.StickerResponse>>()
            runCatching { vm.api.myStickerPacks() }.onSuccess { packs ->
                for (pack in packs) {
                    runCatching { vm.api.stickerPackDetail(pack.id) }.onSuccess { detail ->
                        detail.stickers.filter { it.emoji == emoji }
                            .forEach { found += pack.id to it }
                    }
                }
            }
            suggestStickers = found.take(12)
        }
    }
    if (suggestStickers.isNotEmpty() && visible) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(suggestStickers, key = { it.second.id }) { (packId, sticker) ->
                StickerPreviewThumb(
                    vm = vm, packId = packId, sticker = sticker,
                    modifier = Modifier.size(60.dp).clip(RoundedCornerShape(12.dp))
                        .clickable { onPick(packId, sticker) }
                )
            }
        }
    }
}

/** Диалог «Добавить ссылку» для выделения (меню ⋮ или Ctrl+K). */
@Composable
internal fun RichLinkDialog(state: RichComposerState, range: TextRange) {
    var url by remember(range) { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { state.linkRequest = null },
        title = { Text(stringResource(R.string.fmt_link_title)) },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = url, onValueChange = { url = it.trim() },
                placeholder = { Text(stringResource(R.string.fmt_link_hint)) },
                singleLine = true
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = url.isNotBlank(),
                onClick = {
                    val full = if (url.contains("://") || url.startsWith("mailto:")) url else "https://$url"
                    state.applyFormat(RichKind.LINK, full, range)
                    state.linkRequest = null
                }
            ) { Text(stringResource(R.string.fmt_link_apply)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { state.linkRequest = null }) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}

/** Пункты форматирования для меню выделения (композер и правка сообщения). */
@Composable
internal fun rememberFormatItems(): List<FormatItem> = listOf(
    FormatItem(RichKind.BOLD, stringResource(R.string.fmt_bold)),
    FormatItem(RichKind.ITALIC, stringResource(R.string.fmt_italic)),
    FormatItem(RichKind.UNDERLINE, stringResource(R.string.fmt_underline)),
    FormatItem(RichKind.STRIKE, stringResource(R.string.fmt_strike)),
    FormatItem(RichKind.CODE, stringResource(R.string.fmt_mono)),
    FormatItem(RichKind.PRE, stringResource(R.string.fmt_code)),
    FormatItem(RichKind.SPOILER, stringResource(R.string.fmt_spoiler)),
    FormatItem(RichKind.QUOTE, stringResource(R.string.fmt_quote)),
    FormatItem(RichKind.LINK, stringResource(R.string.fmt_link)),
    FormatItem(null, stringResource(R.string.fmt_clear))
)
