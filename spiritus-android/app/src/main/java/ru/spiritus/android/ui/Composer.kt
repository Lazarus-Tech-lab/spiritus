@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ru.spiritus.android.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable

/**
 * Поле ввода как в Telegram (ROADMAP 2.1):
 * `[😊 | Сообщение…            | 📎] [🎤/⭕ или ➤]`.
 *
 * Принимает картинки/GIF из буфера обмена и с клавиатуры (2.3): [onMediaReceived]
 * получает Uri (их нужно сразу скопировать — право на чтение временное).
 */
private val VideoMediaType = MediaType("video/*")

@Composable
fun ChatComposer(
    state: TextFieldState,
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
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { if (focused) onFieldFocused() }
    // Проверка правописания: ошибки подчёркиваем сами — системные подчёркивания Compose не рисует.
    val spell = rememberSpellCheck(state)
    val spellError = MaterialTheme.colorScheme.error
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Диалог «Добавить ссылку» — общий для меню форматирования и Ctrl+K (#148).
    var linkRequest by remember { mutableStateOf<TextRange?>(null) }

    // Откат автокоррекции: тап по исправленному слову → «↶ исходное» над полем.
    val autoCorrect = rememberAutoCorrectRevert(state)
    val correctedColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
    AutoCorrectRevertChip(autoCorrect)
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
                // #217: форматирование — в системном меню выделения (⋮), а не боковой кнопкой.
                val formatLabels = listOf(
                    FormatAction.BOLD to stringResource(R.string.fmt_bold),
                    FormatAction.ITALIC to stringResource(R.string.fmt_italic),
                    FormatAction.UNDERLINE to stringResource(R.string.fmt_underline),
                    FormatAction.STRIKE to stringResource(R.string.fmt_strike),
                    FormatAction.MONO to stringResource(R.string.fmt_mono),
                    FormatAction.CODE to stringResource(R.string.fmt_code),
                    FormatAction.SPOILER to stringResource(R.string.fmt_spoiler),
                    FormatAction.QUOTE to stringResource(R.string.fmt_quote),
                    FormatAction.LINK to stringResource(R.string.fmt_link),
                    null to stringResource(R.string.fmt_clear)
                )
                val hostView = androidx.compose.ui.platform.LocalView.current
                val selectionToolbar = remember(hostView, formatLabels) {
                    FormatTextToolbar(hostView, formatLabels) { action ->
                        if (action == FormatAction.LINK) {
                            if (!state.selection.collapsed) linkRequest = state.selection
                        } else {
                            applyFormatFromMenu(action, state)
                        }
                    }
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalTextToolbar provides selectionToolbar
                ) {
                BasicTextField(
                    state = state,
                    // Заглавная буква в начале предложения — как в системных полях ввода.
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 14.dp)
                        .formatShortcuts(state) { linkRequest = it }
                        .contentReceiver { content ->
                            // Только картинки/видео: текстовые вставки (в т.ч. ссылки) остаются обычным текстом.
                            if (!content.hasMediaType(MediaType.Image) && !content.hasMediaType(VideoMediaType)) {
                                return@contentReceiver content
                            }
                            val received = mutableListOf<Uri>()
                            val rest = content.consume { item ->
                                val uri = item.uri
                                if (uri != null) {
                                    received += uri
                                    true
                                } else false
                            }
                            if (received.isNotEmpty()) currentOnMedia(received)
                            rest
                        },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                    onTextLayout = { getResult -> textLayout = getResult() },
                    interactionSource = interaction,
                    decorator = { inner ->
                        Box(
                            Modifier.drawBehind {
                                val layout = textLayout ?: return@drawBehind
                                drawSpellUnderlines(layout, spell.ranges, spell.checkedText, spellError)
                                // Исправленные клавиатурой слова — тонкое серое подчёркивание (как у EditText).
                                drawSpellUnderlines(
                                    layout,
                                    autoCorrect.corrections.map { SpellRange(it.start, it.end) },
                                    state.text.toString(),
                                    correctedColor
                                )
                            }
                        ) {
                            if (state.text.isEmpty()) {
                                Text(
                                    stringResource(R.string.chat_message_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            inner()
                        }
                    }
                )
                }
                IconButton(onClick = onAttach, modifier = Modifier.padding(bottom = iconBottomPad)) {
                    Icon(
                        Icons.Filled.AttachFile,
                        contentDescription = stringResource(R.string.chat_attach),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Стили текста (#148/#217): кнопки нет — пункты в меню выделения; здесь остаётся диалог ссылки.
                FormatMenuButton(state, linkRequest, { linkRequest = it }, Modifier.padding(bottom = iconBottomPad), showButton = false)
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
