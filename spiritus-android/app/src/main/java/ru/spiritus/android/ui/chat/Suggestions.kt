package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import ru.spiritus.android.core.EmojiMatch
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.filterMentionCandidates
import ru.spiritus.android.ui.findActiveMention
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.widgets.PersonRow

/** Участники при вводе «@» (#27): до четырёх строк видно, остальное прокручивается. */
@SuppressLint("ViewConstructor")
class MentionSuggestions(private val screen: AppScreen, private val field: RichEditText) : ScrollView(screen.context) {
    private val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var shown: List<String> = emptyList()

    init { bg { it.bg }; addView(col); visible = false }

    fun update(participants: List<ParticipantResponse>?, selfId: String?) {
        val q = if (participants == null) null else findActiveMention(field.plain, field.selectionStart.coerceAtLeast(0))
        val list = if (q == null) emptyList() else filterMentionCandidates(participants.orEmpty(), selfId, q.query)
        visible = list.isNotEmpty()
        val ids = list.map { it.userId }
        if (ids == shown) return
        shown = ids
        col.removeAllViews()
        for (p in list) col.addView(PersonRow(context, 36, 52).apply {
            bind(p, screen.vm, screen.scope, "@${p.username}")
            // Диапазон считаем в момент нажатия: текст мог измениться.
            setOnClickListener { findActiveMention(field.plain, field.selectionStart)?.let { m -> field.replaceRange(m.start, m.end, "@${p.username} ") } }
        })
        Theme.apply(col)
        layoutParams = layoutParams.apply { height = if (list.size > 4) 208.dp else WRAP }
    }
}

/** Ровно один эмодзи в поле → стикеры с этим эмодзи из моих паков (#169). */
@SuppressLint("ViewConstructor")
class StickerSuggestions(private val screen: AppScreen, private val onPick: (StickerResponse) -> Unit) : HorizontalScrollView(screen.context) {
    private val row = LinearLayout(context).apply { pad(12.dp, 6.dp) }
    private var emoji: String? = null
    private var job: Job? = null

    init { isHorizontalScrollBarEnabled = false; addView(row); visible = false }

    fun update(text: String) {
        val e = EmojiMatch.singleEmoji(text)
        if (e == emoji) return
        emoji = e
        job?.cancel()
        visible = false
        if (e == null) return
        job = screen.launch {
            delay(350)
            val list = StickerEmojiIndex.forEmoji(screen.vm, e).take(24)
            row.removeAllViews()
            for (s in list) row.add(StickerView(context, screen.vm, screen.scope, animate = false), 64.dp, 64.dp) { margins(end = 8.dp); bind(s); setOnClickListener { onPick(s) } }
            Theme.apply(row)
            visible = list.isNotEmpty()
        }
    }
}
