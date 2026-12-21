package ru.spiritus.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoCorrect
import ru.spiritus.android.core.Correction

/**
 * Откат автокоррекции в поле ввода на TextFieldState (у Compose нет SuggestionSpan):
 * запоминаем замены слов клавиатурой ([AutoCorrect.detect]), подчёркиваем их, по тапу на слово
 * показываем «↶ исходное».
 */
class AutoCorrectRevertState(private val state: TextFieldState) {
    var corrections by mutableStateOf<List<Correction>>(emptyList())
        private set
    /** Исправление под курсором после тапа по слову — показываем чип отката. */
    var active by mutableStateOf<Correction?>(null)
        private set
    private var skipNext = false

    internal fun onChange(old: String, new: String, oldSel: TextRange, newSel: TextRange) {
        if (old != new) {
            var list = AutoCorrect.shift(corrections, old, new)
            if (!skipNext) {
                AutoCorrect.detect(old, new, oldSel.min, oldSel.max)?.let { c ->
                    list = (list.filter { it.end <= c.start || it.start >= c.end } + c).takeLast(MAX)
                }
            }
            skipNext = false
            corrections = list
            active = null
        } else if (newSel.collapsed && newSel != oldSel) {
            // Текст тот же, курсор переставили — это тап по тексту.
            active = AutoCorrect.at(corrections, newSel.start)
        } else if (!newSel.collapsed) {
            active = null
        }
    }

    fun revert(c: Correction) {
        val text = state.text.toString()
        if (c.end > text.length) return
        skipNext = true
        state.edit {
            replace(c.start, c.end, c.original)
            selection = TextRange(c.start + c.original.length)
        }
        corrections = corrections - c
        active = null
    }

    fun clear() {
        corrections = emptyList()
        active = null
    }

    private companion object {
        const val MAX = 8
    }
}

@Composable
fun rememberAutoCorrectRevert(state: TextFieldState): AutoCorrectRevertState {
    val holder = remember(state) { AutoCorrectRevertState(state) }
    LaunchedEffect(holder) {
        var prevText = state.text.toString()
        var prevSel = state.selection
        snapshotFlow { state.text.toString() to state.selection }.collect { (text, sel) ->
            if (text.isEmpty()) holder.clear() else holder.onChange(prevText, text, prevSel, sel)
            prevText = text
            prevSel = sel
        }
    }
    return holder
}

/** Чип «↶ исходное слово» над полем ввода. */
@Composable
fun AutoCorrectRevertChip(holder: AutoCorrectRevertState, modifier: Modifier = Modifier) {
    val active = holder.active
    AnimatedVisibility(visible = active != null, modifier = modifier) {
        val c = active ?: return@AnimatedVisibility
        AssistChip(
            onClick = { holder.revert(c) },
            label = { Text(stringResource(R.string.autocorrect_revert, c.original)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null) },
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
