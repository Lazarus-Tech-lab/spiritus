package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Упоминания @ник в ленте и поле ввода (#27): подсветка с тапом → профиль и подсказки участников.
// Чистая логика (токены/фильтр) — MentionLogic.kt; здесь только Compose.

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import ru.spiritus.android.R
import ru.spiritus.android.core.CodeHighlight
import ru.spiritus.android.core.Hashtags
import ru.spiritus.android.core.collapseQuotes
import ru.spiritus.android.core.CodeTokenKind
import ru.spiritus.android.core.StyleKind
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.legacy.components.AvatarCircle

/**
 * Текст пузыря с подсветкой упоминаний (#27): @ник участника выделяется и по тапу открывает профиль.
 * Детектор тапа работает в Initial-проходе и потребляет только попадание по упоминанию —
 * длинное нажатие (меню) и двойной тап (реакция, #9) на остальной текст не ломаются.
 */
@Composable
internal fun MessageBodyText(
    body: String,
    participants: List<ParticipantResponse>,
    onOpenUser: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** #157: тап по #тегу; null — теги остаются обычным текстом. */
    onHashtag: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    // Разметка стилей (#148): plain — текст без маркеров, span'ы — по plain.
    val parsedFull = remember(body) { TextStyles.parse(body) }
    // #160: длинные цитаты свёрнуты, раскрытие по тапу (ключ — начало цитаты в исходном тексте).
    var expandedQuotes by remember(body) { mutableStateOf<Set<Int>>(emptySet()) }
    val collapse = remember(parsedFull, expandedQuotes) { collapseQuotes(parsedFull, expandedQuotes) }
    val parsed = collapse.parsed
    val mentionSpans = remember(parsed, participants) { findMentionSpans(parsed.plain, participants) }
    // #157: #теги — вне кода и ссылок.
    val hashtagSpans = remember(parsed, onHashtag != null) {
        if (onHashtag == null) emptyList() else Hashtags.find(
            parsed.plain,
            parsed.spans.filter { it.kind == StyleKind.CODE || it.kind == StyleKind.PRE || it.kind == StyleKind.LINK }
                .map { it.start until it.end }
        )
    }
    // Раскрытые спойлеры — по ключу start, пока сообщение отображается.
    var revealed by remember(body) { mutableStateOf<Set<Int>>(emptySet()) }

    val mentionColor = MaterialTheme.colorScheme.primary
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val quoteBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    // #161: цвета подсветки кода.
    val kwColor = MaterialTheme.colorScheme.tertiary
    val strColor = MaterialTheme.colorScheme.secondary
    val commentColor = MaterialTheme.colorScheme.outline
    val numColor = MaterialTheme.colorScheme.primary

    val annotated = remember(parsed, mentionSpans, hashtagSpans, revealed, mentionColor, linkColor, codeBg, quoteBg, kwColor, strColor, commentColor, numColor) {
        buildAnnotatedString {
            append(parsed.plain)
            // Цитата — подложка по строкам блока (отдельного layout у Text нет).
            parsed.quotes.forEach { q ->
                addStyle(SpanStyle(background = quoteBg), q.start, q.end)
            }
            parsed.spans.forEach { s ->
                when (s.kind) {
                    StyleKind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                    StyleKind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                    StyleKind.UNDERLINE ->
                        addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                    StyleKind.STRIKE -> {
                        val alsoUnderline = parsed.spans.any {
                            it.kind == StyleKind.UNDERLINE && it.start < s.end && s.start < it.end
                        }
                        val dec = if (alsoUnderline) {
                            TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                        } else TextDecoration.LineThrough
                        addStyle(SpanStyle(textDecoration = dec), s.start, s.end)
                    }
                    StyleKind.CODE, StyleKind.PRE ->
                        addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), s.start, s.end)
                    // Спойлер спрятан до тапа: прозрачный текст на подложке — видно, что там что-то есть.
                    StyleKind.SPOILER ->
                        if (s.start !in revealed) {
                            addStyle(
                                SpanStyle(
                                    color = Color.Transparent,
                                    background = quoteBg
                                ),
                                s.start, s.end
                            )
                        }
                    StyleKind.LINK ->
                        addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), s.start, s.end)
                }
            }
            // #161: подсветка блоков кода — язык автора или автодетект; иначе без подсветки.
            parsed.spans.filter { it.kind == StyleKind.PRE }.forEach { pre ->
                val code = parsed.plain.substring(pre.start, pre.end)
                val lang = CodeHighlight.resolveLanguage(pre.lang, code)
                CodeHighlight.tokenize(code, lang).forEach { t ->
                    val st = when (t.kind) {
                        CodeTokenKind.KEYWORD -> SpanStyle(color = kwColor, fontWeight = FontWeight.SemiBold)
                        CodeTokenKind.STRING -> SpanStyle(color = strColor)
                        CodeTokenKind.COMMENT -> SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)
                        CodeTokenKind.NUMBER -> SpanStyle(color = numColor)
                        CodeTokenKind.HEADING -> SpanStyle(color = kwColor, fontWeight = FontWeight.Bold)
                    }
                    addStyle(st, pre.start + t.start, pre.start + t.end)
                }
            }
            hashtagSpans.forEach { h -> addStyle(SpanStyle(color = linkColor), h.start, h.end) }
            mentionSpans.forEach { span ->
                addStyle(SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold), span.start, span.end)
            }
        }
    }

    val plainFastPath = parsed.spans.isEmpty() && parsed.quotes.isEmpty() && mentionSpans.isEmpty() && hashtagSpans.isEmpty()
    var layout by remember(body) { mutableStateOf<TextLayoutResult?>(null) }
    val currentOnOpenUser by rememberUpdatedState(onOpenUser)

    // Тапы: ссылка → открыть, спойлер → раскрыть, код → копировать, @ник → профиль.
    val hasTaps = parsed.links.isNotEmpty() || parsed.spoilers.isNotEmpty() || collapse.longQuotes.isNotEmpty() ||
        mentionSpans.isNotEmpty() || hashtagSpans.isNotEmpty() || parsed.spans.any { it.kind == StyleKind.CODE || it.kind == StyleKind.PRE }
    val baseModifier = if (!hasTaps) modifier else modifier.pointerInput(parsed, mentionSpans, hashtagSpans, revealed, collapse) {
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(PointerEventPass.Initial)
                    .changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var result: androidx.compose.ui.input.pointer.PointerInputChange? = null
                    while (result == null) {
                        val change = awaitPointerEvent(PointerEventPass.Initial)
                            .changes.firstOrNull { it.id == down.id } ?: break
                        when {
                            change.changedToUpIgnoreConsumed() -> result = change
                            !change.pressed -> break
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop -> break
                        }
                    }
                    result
                } ?: continue // долгое нажатие/отмена — пузырь обработает сам
                val textLayout = layout ?: continue
                val offset = textLayout.getOffsetForPosition(up.position)

                val link = parsed.links.firstOrNull { offset in it.start until it.end && it.url != null }
                if (link != null) {
                    up.consume()
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url)))
                    }
                    continue
                }
                val spoiler = parsed.spoilers.firstOrNull { offset in it.start until it.end }
                if (spoiler != null) {
                    up.consume()
                    revealed = revealed + spoiler.start
                    continue
                }
                val code = parsed.spans.firstOrNull {
                    (it.kind == StyleKind.CODE || it.kind == StyleKind.PRE) && offset in it.start until it.end
                }
                if (code != null) {
                    up.consume()
                    val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                    clip?.setPrimaryClip(
                        android.content.ClipData.newPlainText(
                            null, parsed.plain.substring(code.start, code.end)
                        )
                    )
                    Toast.makeText(context, context.getString(R.string.fmt_copied), Toast.LENGTH_SHORT).show()
                    continue
                }
                val hashtag = hashtagSpans.firstOrNull { offset in it.start until it.end }
                if (hashtag != null) {
                    up.consume()
                    onHashtag?.invoke(hashtag.tag)
                    continue
                }
                val mention = mentionSpans.firstOrNull { offset in it.start until it.end }
                if (mention != null) {
                    up.consume()
                    currentOnOpenUser(mention.userId)
                    continue
                }
                // Тап по длинной цитате — свернуть/раскрыть (#160).
                val quote = collapse.longQuotes.firstOrNull { offset in it.start until it.end }
                if (quote != null) {
                    up.consume()
                    expandedQuotes =
                        if (quote.key in expandedQuotes) expandedQuotes - quote.key else expandedQuotes + quote.key
                }
            }
        }
    }

    if (plainFastPath) {
        Text(parsed.plain, style = MaterialTheme.typography.bodyLarge, modifier = baseModifier)
        return
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge,
        modifier = baseModifier,
        onTextLayout = { layout = it }
    )
}

/** Подсказки участников при вводе «@» (#27): строки над полем ввода, тап подставляет @username. */
@Composable
internal fun MentionSuggestionsRow(
    vm: MainViewModel,
    candidates: List<ParticipantResponse>,
    onPick: (ParticipantResponse) -> Unit
) {
    if (candidates.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyColumn(Modifier.heightIn(max = 176.dp)) {
            items(candidates, key = { it.userId }) { p ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(p) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    AvatarCircle(
                        displayName = p.displayName,
                        avatarUrl = p.avatarUrl?.let { vm.api.absoluteUrl(it) },
                        size = 36.dp,
                        authenticated = false,
                        version = p.updatedAt
                    )
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(p.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(
                            "@${p.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
