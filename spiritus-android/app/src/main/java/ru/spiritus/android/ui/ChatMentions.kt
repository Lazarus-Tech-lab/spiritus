package ru.spiritus.android.ui

// Упоминания @ник в ленте и поле ввода (#27): подсветка с тапом → профиль и подсказки участников.
// Чистая логика (токены/фильтр) — MentionLogic.kt; здесь только Compose.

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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.withTimeoutOrNull
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.components.AvatarCircle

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
    modifier: Modifier = Modifier
) {
    val spans = remember(body, participants) { findMentionSpans(body, participants) }
    if (spans.isEmpty()) {
        Text(body, style = MaterialTheme.typography.bodyLarge, modifier = modifier)
        return
    }
    val mentionColor = MaterialTheme.colorScheme.primary
    val annotated = remember(body, spans, mentionColor) {
        buildAnnotatedString {
            append(body)
            spans.forEach { span ->
                addStyle(
                    SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold),
                    span.start, span.end
                )
            }
        }
    }
    var layout by remember(body) { mutableStateOf<TextLayoutResult?>(null) }
    val currentOnOpenUser by rememberUpdatedState(onOpenUser)
    val tapModifier = modifier.pointerInput(spans) {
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
                val span = spans.firstOrNull { offset in it.start until it.end } ?: continue
                up.consume()
                currentOnOpenUser(span.userId)
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyLarge,
        modifier = tapModifier,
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
