package ru.spiritus.android.ui.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.spiritus.android.core.InlineItem
import ru.spiritus.android.core.InlineTrigger
import ru.spiritus.android.core.appendInlineResults
import ru.spiritus.android.core.tagInlineResults
import ru.spiritus.android.data.ApiClient
import ru.spiritus.android.data.InlineBot
import ru.spiritus.android.data.SwitchPm

/** #709: что рисует панель inline-результатов. */
data class InlineUi(
    val visible: Boolean = false,
    val botUsername: String = "",
    val query: String = "",
    val placeholder: String? = null,
    val items: List<InlineItem> = emptyList(),
    val nextOffset: String? = null,
    val switchPm: SwitchPm? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    /** Первая страница получена (или запрос упал) — можно писать «ничего не найдено». */
    val done: Boolean = false,
)

const val INLINE_DEBOUNCE_MS = 400L

/**
 * #709: debounce, кеш `inlineBot` по username (404 — «не inline»), пагинация и отмена inline-запросов.
 * Сетевые вызовы — только из отменяемого [Job]; ответы протухшего запроса отбрасываются по поколению.
 */
class InlineController(
    private val scope: CoroutineScope,
    private val api: ApiClient,
    private val chatId: String,
    private val onChange: (InlineUi) -> Unit,
) {
    var ui = InlineUi(); private set
    private var job: Job? = null
    private var moreJob: Job? = null
    private var generation = 0
    private var current: InlineTrigger? = null
    private val bots = HashMap<String, InlineBot?>()

    private fun set(u: InlineUi) { ui = u; onChange(u) }

    private fun same(a: InlineTrigger?, b: InlineTrigger?) =
        a != null && b != null && a.botUsername.equals(b.botUsername, ignoreCase = true) && a.query == b.query

    /** Новый текст поля: [t] — активный триггер или null (панель закрыть, запросы отменить). */
    fun update(t: InlineTrigger?) {
        if (same(t, current) || (t == null && current == null)) return
        current = t
        generation++
        val gen = generation
        job?.cancel(); moreJob?.cancel()
        if (t == null) { if (ui != InlineUi()) set(InlineUi()); return }
        val key = t.botUsername.lowercase()
        if (bots.containsKey(key) && bots[key] == null) { if (ui != InlineUi()) set(InlineUi()); return }
        // Тот же бот — прежние результаты остаются на экране, пока идёт новый запрос.
        val sameBot = ui.visible && ui.botUsername.equals(t.botUsername, ignoreCase = true)
        if (sameBot) set(ui.copy(query = t.query, loading = true, loadingMore = false))
        job = scope.launch {
            delay(INLINE_DEBOUNCE_MS)
            val bot = if (bots.containsKey(key)) bots[key] else {
                val r = runCatching { api.inlineBot(t.botUsername) }
                if (gen != generation) return@launch
                // 404 и любые другие ошибки кешируем на сессию контроллера: не повторять запрос на каждый ввод.
                val b = r.getOrNull()
                bots[key] = b
                b
            }
            if (gen != generation) return@launch
            if (bot == null) { set(InlineUi()); return@launch }
            if (!sameBot) set(InlineUi(visible = true, botUsername = t.botUsername, query = t.query, placeholder = bot.placeholder?.takeIf { it.isNotBlank() }, loading = true))
            else set(ui.copy(placeholder = bot.placeholder?.takeIf { it.isNotBlank() }))
            val resp = runCatching { api.inlineQuery(t.botUsername, t.query, "", chatId) }.getOrNull()
            if (gen != generation) return@launch
            val qid = resp?.queryId
            val items = if (resp != null && qid != null) tagInlineResults(resp.results, qid) else emptyList()
            set(ui.copy(items = items, nextOffset = resp?.nextOffset?.takeIf { it.isNotEmpty() && qid != null }, switchPm = resp?.switchPm,
                loading = false, loadingMore = false, done = true))
        }
    }

    /** «Ещё»: следующая страница; у каждого результата остаётся queryId своей страницы. */
    fun loadMore() {
        val t = current ?: return
        val offset = ui.nextOffset ?: return
        if (ui.loadingMore || ui.loading) return
        val gen = generation
        set(ui.copy(loadingMore = true))
        moreJob = scope.launch {
            val resp = runCatching { api.inlineQuery(t.botUsername, t.query, offset, chatId) }.getOrNull()
            if (gen != generation) return@launch
            val qid = resp?.queryId
            if (resp == null || qid == null) { set(ui.copy(loadingMore = false)); return@launch }
            set(ui.copy(items = appendInlineResults(ui.items, resp.results, qid), nextOffset = resp.nextOffset?.takeIf { it.isNotEmpty() }, loadingMore = false))
        }
    }

    fun cancel() = update(null)
}
