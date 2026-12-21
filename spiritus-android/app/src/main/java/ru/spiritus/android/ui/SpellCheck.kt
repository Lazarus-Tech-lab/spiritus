package ru.spiritus.android.ui

import android.content.Context
import android.os.Looper
import android.util.Log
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
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private const val SPELL_TAG = "SpellCheck"

/** Слово (диапазон символов) с ошибкой правописания в проверенном тексте. */
data class SpellRange(val start: Int, val end: Int)

/** Ответ системного проверяющего: диапазоны ошибок и текст, для которого они получены. */
internal data class SpellAnswer(val text: String, val ranges: List<SpellRange>)

/** Дебаунс: проверяем только «устоявшийся» текст, а не каждый символ. */
private const val SPELL_DEBOUNCE_MS = 400L
/** Сколько вариантов предлагает система на слово. */
private const val SPELL_SUGGESTIONS_LIMIT = 5
/** Системный проверяющий может молча не ответить — не держим проверку вечно. */
private const val SPELL_TIMEOUT_MS = 3_000L

/**
 * Проверка правописания через системный SpellChecker (#182): Compose не умеет рисовать
 * системные подчёркивания, поэтому ошибки подсвечиваем сами — красным подчёркиванием
 * слова. Если на устройстве нет включённого проверяющего — молча ничего не делает.
 *
 * Устройство работы (всё важнее, чем кажется):
 *  - сессия создаётся **на потоке с Looper**: устаревший перегруз
 *    `TextServicesManager.newSpellCheckerSession` делает `new HandlerExecutor(new Handler())`
 *    на вызывающем потоке, а на `Dispatchers.IO` луппера нет — фреймворк бросает
 *    `RuntimeException`, и сессия никогда не создаётся;
 *  - язык берётся из настроек проверяющего (`locale = null` при
 *    `referToSpellCheckerLanguageSettings = true`), как у системного TextView, а не из
 *    `Locale.getDefault()` — иначе при несовпадении языков сессия тоже возвращается `null`;
 *  - проверки выполняются строго последовательно (очередь + один запрос в полёте), чтобы
 *    ответ на один текст не был подставлен вместо результата другого.
 *
 * [SpellCheckState.ranges] применяются только когда [SpellCheckState.checkedText]
 * совпадает с текущим текстом поля.
 */
class SpellCheckState internal constructor(context: Context, scope: CoroutineScope) {
    /** Диапазоны ошибок в [checkedText]. */
    var ranges by mutableStateOf<List<SpellRange>>(emptyList())
        private set

    /** Текст, для которого получены [ranges]. */
    var checkedText by mutableStateOf("")
        private set

    private val manager = context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager

    @Volatile
    private var session: SpellCheckerSession? = null

    @Volatile
    private var pending: CancellableContinuation<SpellAnswer?>? = null

    /** Текст запроса, который сейчас в полёте (нужен, чтобы не принять чужой ответ за свой). */
    @Volatile
    private var pendingText: String? = null

    private var warnedNoSession = false

    private val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
        override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) = Unit

        override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
            val continuation = pending ?: return
            val text = pendingText
            pending = null
            pendingText = null
            // Системный колбэк в главном потоке: любое исключение здесь роняет приложение.
            // Проверяющий Samsung на тексте с эмодзи отдаёт null-элементы в массиве.
            val ranges = try {
                parseSpellRanges(results)
            } catch (e: RuntimeException) {
                ru.spiritus.android.core.AppLog.w("SpellCheck", "bad suggestions from spell checker", e)
                emptyList()
            }
            if (continuation.isActive) {
                continuation.resume(text?.let { SpellAnswer(it, ranges) })
            }
        }
    }

    /** Очередь текстов на проверку: конфликтные вводы схлопываются до последнего. */
    private val texts = Channel<String>(Channel.CONFLATED)
    private val worker: Job = scope.launch {
        for (text in texts) {
            delay(SPELL_DEBOUNCE_MS)
            checkOne(text)
        }
    }

    /**
     * Ставит [text] в очередь проверки. Пустой текст сбрасывает подсветку сразу,
     * не дожидаясь очереди.
     */
    fun submit(text: String) {
        if (text.isBlank()) {
            checkedText = text
            ranges = emptyList()
        }
        texts.trySend(text)
    }

    /** Проверяет текст из очереди: запрос к проверяющему и применение результата. */
    private suspend fun checkOne(text: String) {
        if (text.isBlank()) {
            checkedText = text
            ranges = emptyList()
            return
        }
        val answer = withTimeoutOrNull(SPELL_TIMEOUT_MS) { requestSuggestions(text) } ?: return
        // Ответ на устаревший запрос — не применяем (текст уже изменили).
        if (answer.text != text) return
        checkedText = text
        ranges = answer.ranges
    }

    /** Закрывает системную сессию и останавливает обработку (покинули экран). */
    fun close() {
        pending?.cancel()
        pending = null
        pendingText = null
        session?.close()
        session = null
        worker.cancel()
    }

    private suspend fun requestSuggestions(text: String): SpellAnswer? {
        val current = sessionOrNull() ?: return null
        // Без withContext(IO): и сессия, и запрос должны жить на потоке с Looper.
        return suspendCancellableCoroutine { cont ->
            pending = cont
            pendingText = text
            cont.invokeOnCancellation {
                if (pending === cont) {
                    pending = null
                    pendingText = null
                }
            }
            try {
                current.getSentenceSuggestions(arrayOf(TextInfo(text)), SPELL_SUGGESTIONS_LIMIT)
            } catch (e: RuntimeException) {
                if (pending === cont) {
                    pending = null
                    pendingText = null
                }
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private suspend fun sessionOrNull(): SpellCheckerSession? {
        session?.let { return it }
        val manager = manager ?: run {
            warnNoSession("TextServicesManager недоступен")
            return null
        }
        // newSpellCheckerSession создаёт Handler на вызывающем потоке — нужен Looper.
        val created = if (Looper.myLooper() != null) {
            createSession(manager)
        } else {
            withContext(Dispatchers.Main.immediate) { createSession(manager) }
        }
        if (created == null) {
            warnNoSession("сессия не создана: проверяющий выключен или его язык не совпадает с настройками")
            return null
        }
        session = created
        return created
    }

    private fun createSession(manager: TextServicesManager): SpellCheckerSession? = try {
        // locale = null + referToSpellCheckerLanguageSettings = true — фреймворк сам возьмёт
        // текущий язык проверяющего (getCurrentSpellCheckerSubtype), как системный TextView.
        manager.newSpellCheckerSession(null, null, listener, true)
    } catch (e: RuntimeException) {
        warnNoSession("newSpellCheckerSession упал: ${e.message}")
        null
    }

    /** Причина отказа логируется один раз — иначе поле ввода молчит без единой зацепки. */
    private fun warnNoSession(reason: String) {
        if (warnedNoSession) return
        warnedNoSession = true
        Log.w(SPELL_TAG, "проверка правописания недоступна ($reason) — подчёркивания не будут показаны")
    }

    private fun parseSpellRanges(results: Array<out SentenceSuggestionsInfo?>?): List<SpellRange> {
        if (results == null) return emptyList()
        val raw = mutableListOf<SpellRange>()
        for (sentence in results) {
            // #231: элементы массива бывают null (Samsung, текст с эмодзи) — пропускаем.
            if (sentence == null) continue
            val count = sentence.suggestionsCount
            for (index in 0 until count) {
                val info = sentence.getSuggestionsInfoAt(index) ?: continue
                if (!isMisspelled(info.suggestionsAttributes)) continue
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
    val scope = rememberCoroutineScope()
    val spell = remember { SpellCheckState(context, scope) }
    LaunchedEffect(spell, state) {
        snapshotFlow { state.text.toString() }
            .distinctUntilChanged()
            .collect { spell.submit(it) }
    }
    DisposableEffect(spell) { onDispose { spell.close() } }
    return spell
}

/** Проверка правописания для строкового поля (диалог правки сообщения). */
@Composable
fun rememberSpellCheck(text: String): SpellCheckState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spell = remember { SpellCheckState(context, scope) }
    LaunchedEffect(spell, text) { spell.submit(text) }
    DisposableEffect(spell) { onDispose { spell.close() } }
    return spell
}

/**
 * Слово — опечатка, если проверяющий не признал его словарным и при этом пометил ошибкой.
 * Правило системного TextView (`android.widget.SpellChecker`): подсвечиваем только когда
 * `!IN_THE_DICTIONARY && (LOOKS_LIKE_TYPO || LOOKS_LIKE_GRAMMAR_ERROR)`; сюда же относим
 * `HAS_RECOMMENDED_SUGGESTIONS` — предложенные варианты означают, что слово неверное.
 * `attrs == 0` — проверяющий не высказался, подсвечивать нечего.
 */
internal fun isMisspelled(attributes: Int): Boolean {
    if (attributes and SuggestionsInfo.RESULT_ATTR_IN_THE_DICTIONARY != 0) return false
    return attributes and (SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or
            SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR or
            SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS) != 0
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
