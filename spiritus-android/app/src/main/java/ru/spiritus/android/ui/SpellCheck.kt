package ru.spiritus.android.ui

import android.content.Context
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Слово (диапазон символов) с ошибкой правописания в проверенном тексте. */
data class SpellRange(val start: Int, val end: Int)

/** Дебаунс: проверяем только «устоявшийся» текст, а не каждый символ. */
private const val SPELL_DEBOUNCE_MS = 400L
/** Сколько вариантов предлагает система на слово. */
private const val SPELL_SUGGESTIONS_LIMIT = 5
/** Системный проверяющий может молча не ответить — не держим поле ввода. */
private const val SPELL_TIMEOUT_MS = 3_000L

/**
 * Проверка правописания через системный SpellChecker (#): Compose не умеет рисовать
 * системные подчёркивания, поэтому ошибки подсвечиваем сами — красным подчёркиванием
 * слова. Если на устройстве нет включённого проверяющего — молча ничего не делает.
 *
 * [ranges] применяются только когда [checkedText] совпадает с текущим текстом поля.
 */
class SpellCheckState internal constructor(context: Context) {
    /** Диапазоны ошибок в [checkedText]. */
    var ranges by mutableStateOf<List<SpellRange>>(emptyList())
        private set

    /** Текст, для которого получены [ranges]. */
    var checkedText by mutableStateOf("")
        private set

    private val manager = context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager
    private var session: SpellCheckerSession? = null
    private var pending: CancellableContinuation<List<SpellRange>?>? = null

    private val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
        override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit

        override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
            val continuation = pending ?: return
            pending = null
            if (continuation.isActive) continuation.resume(parseSpellRanges(results))
        }
    }

    /**
     * Проверяет [text] и обновляет [ranges]/[checkedText]. Дебаунс (перезапуск эффекта
     * поля на новом символе отменяет ожидание) — на стороне вызывающего.
     */
    suspend fun check(text: String) {
        if (text.isBlank()) {
            checkedText = text
            ranges = emptyList()
            return
        }
        val found = withTimeoutOrNull(SPELL_TIMEOUT_MS) { requestSuggestions(text) } ?: return
        checkedText = text
        ranges = found
    }

    /** Закрывает системную сессию (покинули экран). */
    fun close() {
        pending?.cancel()
        pending = null
        session?.close()
        session = null
    }

    private suspend fun requestSuggestions(text: String): List<SpellRange>? = withContext(Dispatchers.IO) {
        val current = sessionOrNull() ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            pending = cont
            cont.invokeOnCancellation { if (pending === cont) pending = null }
            try {
                current.getSentenceSuggestions(arrayOf(TextInfo(text)), SPELL_SUGGESTIONS_LIMIT)
            } catch (e: RuntimeException) {
                if (pending === cont) pending = null
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun sessionOrNull(): SpellCheckerSession? {
        session?.let { return it }
        val manager = manager ?: return null
        // referToSpellCheckerLanguageSettings = true: проверяем на языках из настроек устройства
        val created = try {
            manager.newSpellCheckerSession(null, Locale.getDefault(), listener, true)
        } catch (e: RuntimeException) {
            null
        } ?: return null
        session = created
        return created
    }

    private fun parseSpellRanges(results: Array<out SentenceSuggestionsInfo>?): List<SpellRange> {
        if (results == null) return emptyList()
        val raw = mutableListOf<SpellRange>()
        for (sentence in results) {
            val count = sentence.suggestionsCount
            for (index in 0 until count) {
                val info = sentence.getSuggestionsInfoAt(index) ?: continue
                // Слово уже в словаре (не опечатка/грамматика) — не подсвечиваем.
                val attrs = info.suggestionsAttributes
                val flagged = attrs and (SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
                        SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR) != 0
                if (!flagged && attrs and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY != 0) continue
                val start = sentence.getOffsetAt(index)
                val end = start + sentence.getLengthAt(index)
                if (end > start) raw += SpellRange(start, end)
            }
        }
        return raw
    }
}

/** Проверка правописания для поля ввода с [TextFieldState] (композер чата). */
@Composable
fun rememberSpellCheck(state: TextFieldState): SpellCheckState {
    val context = LocalContext.current
    val spell = remember { SpellCheckState(context) }
    LaunchedEffect(spell, state) {
        snapshotFlow { state.text.toString() }
            .distinctUntilChanged()
            .collectLatest {
                delay(SPELL_DEBOUNCE_MS)
                spell.check(it)
            }
    }
    DisposableEffect(spell) { onDispose { spell.close() } }
    return spell
}

/** Проверка правописания для строкового поля (диалог правки сообщения). */
@Composable
fun rememberSpellCheck(text: String): SpellCheckState {
    val context = LocalContext.current
    val spell = remember { SpellCheckState(context) }
    LaunchedEffect(spell, text) {
        delay(SPELL_DEBOUNCE_MS)
        spell.check(text)
    }
    DisposableEffect(spell) { onDispose { spell.close() } }
    return spell
}

/** Диапазоны, приведённые к границам [textLength]: без вылезания за текст, без пустых, без пересечений. */
internal fun normalizeSpellRanges(raw: List<SpellRange>, textLength: Int): List<SpellRange> {
    if (raw.isEmpty() || textLength <= 0) return emptyList()
    val clipped = raw.mapNotNull { range ->
        val start = range.start.coerceIn(0, textLength)
        val end = range.end.coerceIn(0, textLength)
        if (end > start) SpellRange(start, end) else null
    }.sortedBy { it.start }
    val result = mutableListOf<SpellRange>()
    for (range in clipped) {
        val last = result.lastOrNull()
        if (last != null && range.start <= last.end) {
            result[result.lastIndex] = last.copy(end = maxOf(last.end, range.end))
        } else {
            result += range
        }
    }
    return result
}

/** Добавляет ошибкам красное подчёркивание; диапазоны обрезаются по тексту. */
internal fun AnnotatedString.withSpellErrors(ranges: List<SpellRange>, color: Color): AnnotatedString {
    val normalized = normalizeSpellRanges(ranges, text.length)
    if (normalized.isEmpty()) return this
    val builder = AnnotatedString.Builder(this)
    for (range in normalized) {
        builder.addStyle(
            SpanStyle(color = color, textDecoration = TextDecoration.Underline),
            range.start,
            range.end
        )
    }
    return builder.toAnnotatedString()
}

/**
 * Красные подчёркивания ошибок под текстом: для поля с [TextFieldState] стили через
 * OutputTransformation в этой версии foundation не накладываются, поэтому рисуем сами
 * по геометрии раскладки.
 */
internal fun DrawScope.drawSpellUnderlines(
    layout: TextLayoutResult,
    ranges: List<SpellRange>,
    checkedText: String,
    color: Color,
) {
    val text = layout.layoutInput.text.toString()
    if (ranges.isEmpty() || checkedText != text || text.isEmpty()) return
    val normalized = normalizeSpellRanges(ranges, text.length)
    if (normalized.isEmpty()) return
    val thickness = 2.dp.toPx()
    val lift = 1.dp.toPx()
    for (range in normalized) {
        val firstLine = layout.getLineForOffset(range.start)
        val lastLine = layout.getLineForOffset((range.end - 1).coerceAtMost(text.length - 1))
        for (line in firstLine..lastLine) {
            val x1 = if (line == firstLine) {
                layout.getHorizontalPosition(range.start, true)
            } else {
                layout.getLineLeft(line)
            }
            val x2 = if (line == lastLine && range.end < text.length) {
                layout.getHorizontalPosition(range.end, true)
            } else {
                layout.getLineRight(line)
            }
            if (x2 <= x1) continue
            val y = layout.getLineBottom(line) - lift
            drawLine(color, Offset(x1, y), Offset(x2, y), strokeWidth = thickness, cap = StrokeCap.Round)
        }
    }
}

/**
 * Подсветка ошибок для строкового поля: красное подчёркивание слов с ошибками.
 * Новый экземпляр трансформации при изменении результатов — иначе кэш фильтрации не пересчитается.
 */
@Composable
fun rememberSpellVisualTransformation(spell: SpellCheckState): VisualTransformation {
    val error = MaterialTheme.colorScheme.error
    return remember(spell.ranges, spell.checkedText, error) {
        object : VisualTransformation {
            override fun filter(text: AnnotatedString): TransformedText {
                val styled = if (text.text == spell.checkedText) {
                    text.withSpellErrors(spell.ranges, error)
                } else {
                    text
                }
                return TransformedText(styled, OffsetMapping.Identity)
            }
        }
    }
}
