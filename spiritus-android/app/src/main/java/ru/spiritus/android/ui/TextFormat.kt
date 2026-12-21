package ru.spiritus.android.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatClear
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TextFormat
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.input.TextFieldState
import ru.spiritus.android.R
import ru.spiritus.android.core.TextFormatOps
import ru.spiritus.android.core.TextPatch

/**
 * #148 (A19): кнопка форматирования в поле ввода — выделить текст → выбрать стиль
 * (жирный, курсив, подчёркнутый, зачёркнутый, моно, код, спойлер, цитата, ссылка),
 * как в спеке владельца. Маркеры разметки вставляет [TextFormatOps].
 */
@Composable
internal fun FormatMenuButton(
    state: TextFieldState,
    linkRequest: TextRange?,
    onLinkRequestChange: (TextRange?) -> Unit,
    modifier: Modifier = Modifier,
    showButton: Boolean = true
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    fun toast(resId: Int) {
        Toast.makeText(context, context.getString(resId), Toast.LENGTH_SHORT).show()
    }

    fun apply(patch: TextPatch?) {
        if (patch == null) {
            toast(R.string.fmt_select_text)
            return
        }
        state.edit {
            replace(patch.start, patch.end, patch.text)
            selection = TextRange(patch.selectionStart, patch.selectionEnd)
        }
    }

    fun selected(): TextRange? = state.selection.takeIf { !it.collapsed }

    fun wrapSelection(open: String, close: String) {
        val sel = selected()
        if (sel == null) {
            toast(R.string.fmt_select_text)
            return
        }
        apply(TextFormatOps.wrap(state.text.toString(), sel.start, sel.end, open, close))
    }

    Box(modifier) {
        if (showButton) {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Filled.TextFormat, contentDescription = stringResource(R.string.fmt_menu))
        }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            @Composable
            fun item(icon: ImageVector, label: String, action: () -> Unit) {
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = { expanded = false; action() }
                )
            }
            item(Icons.Filled.FormatBold, stringResource(R.string.fmt_bold)) { wrapSelection("**", "**") }
            item(Icons.Filled.FormatItalic, stringResource(R.string.fmt_italic)) { wrapSelection("__", "__") }
            item(Icons.Filled.FormatUnderlined, stringResource(R.string.fmt_underline)) { wrapSelection("--", "--") }
            item(Icons.Filled.FormatStrikethrough, stringResource(R.string.fmt_strike)) { wrapSelection("~~", "~~") }
            item(Icons.Filled.TextFields, stringResource(R.string.fmt_mono)) { wrapSelection("`", "`") }
            item(Icons.Filled.Code, stringResource(R.string.fmt_code)) { wrapSelection("```\n", "\n```") }
            item(Icons.Filled.VisibilityOff, stringResource(R.string.fmt_spoiler)) { wrapSelection("||", "||") }
            item(Icons.Filled.FormatQuote, stringResource(R.string.fmt_quote)) {
                val sel = selected()
                if (sel == null) {
                    toast(R.string.fmt_select_text)
                    return@item
                }
                apply(TextFormatOps.prefixLines(state.text.toString(), sel.start, sel.end, "> "))
            }
            item(Icons.Filled.FormatClear, stringResource(R.string.fmt_clear)) {
                val sel = selected()
                if (sel == null) {
                    toast(R.string.fmt_select_text)
                    return@item
                }
                // #159: убрать разметку с выделения; нечего очищать — ничего не меняем.
                TextFormatOps.clear(state.text.toString(), sel.start, sel.end)?.let { apply(it) }
            }
            item(Icons.Filled.Link, stringResource(R.string.fmt_link)) {
                val sel = selected()
                if (sel == null) {
                    toast(R.string.fmt_select_text)
                    return@item
                }
                onLinkRequestChange(sel)
            }
        }
    }

    val range = linkRequest
    if (range != null) {
        LinkDialog(
            onDismiss = { onLinkRequestChange(null) },
            onConfirm = { url ->
                onLinkRequestChange(null)
                apply(TextFormatOps.link(state.text.toString(), range.start, range.end, url))
            }
        )
    }
}

/** Диалог «Добавить ссылку»: адрес вводится отдельно (#148). */
@Composable
private fun LinkDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fmt_link_title)) },
        text = {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.fmt_link_hint)) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank(),
                onClick = { onConfirm(normalizeUrl(url.trim())) }
            ) { Text(stringResource(R.string.fmt_link_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

private fun normalizeUrl(url: String): String =
    if (url.contains("://") || url.startsWith("mailto:")) url else "https://$url"

/** Действие хоткея форматирования (#148). */
internal enum class FormatAction { BOLD, ITALIC, UNDERLINE, STRIKE, MONO, CODE, SPOILER, QUOTE, LINK }

/**
 * Ctrl/Cmd + B/I/U (жирный/курсив/подчёркнутый), Ctrl+Shift+X/M/P (зачёркнутый/моно/спойлер),
 * Ctrl+K (ссылка) — шорты из спеки владельца. null — событие не наше, текстовое поле обработает само.
 */
internal fun formatActionFor(event: KeyEvent, state: TextFieldState): FormatAction? {
    if (event.type != KeyEventType.KeyDown) return null
    if (!(event.isCtrlPressed || event.isMetaPressed) || event.isAltPressed) return null
    val action = when {
        event.key == Key.B && !event.isShiftPressed -> FormatAction.BOLD
        event.key == Key.I && !event.isShiftPressed -> FormatAction.ITALIC
        event.key == Key.U && !event.isShiftPressed -> FormatAction.UNDERLINE
        event.key == Key.X && event.isShiftPressed -> FormatAction.STRIKE
        event.key == Key.M && event.isShiftPressed -> FormatAction.MONO
        event.key == Key.P && event.isShiftPressed -> FormatAction.SPOILER
        event.key == Key.K && !event.isShiftPressed -> FormatAction.LINK
        else -> return null
    }
    // Ссылка открывает диалог — там выбор текста проверяется отдельно.
    if (action != FormatAction.LINK && state.selection.collapsed) return null
    return action
}

/** Применить стиль к выделению. false — нечего применять (или это LINK, его ведёт Composable). */
internal fun applyFormatAction(action: FormatAction, state: TextFieldState): Boolean {
    if (action == FormatAction.LINK || action == FormatAction.QUOTE) return false
    val sel = state.selection
    if (sel.collapsed) return false
    val (open, close) = when (action) {
        FormatAction.BOLD -> "**" to "**"
        FormatAction.ITALIC -> "__" to "__"
        FormatAction.UNDERLINE -> "--" to "--"
        FormatAction.STRIKE -> "~~" to "~~"
        FormatAction.MONO -> "`" to "`"
        FormatAction.CODE -> "```\n" to "\n```"
        FormatAction.SPOILER -> "||" to "||"
        else -> return false
    }
    val patch = TextFormatOps.wrap(state.text.toString(), sel.start, sel.end, open, close) ?: return false
    state.edit {
        replace(patch.start, patch.end, patch.text)
        selection = TextRange(patch.selectionStart, patch.selectionEnd)
    }
    return true
}

/** Модификатор поля ввода: перехват шортов до текстового поля (#148). */
internal fun Modifier.formatShortcuts(state: TextFieldState, onLink: (TextRange) -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        val action = formatActionFor(event, state) ?: return@onPreviewKeyEvent false
        if (action == FormatAction.LINK) {
            val sel = state.selection
            if (sel.collapsed) return@onPreviewKeyEvent false
            onLink(sel)
            true
        } else {
            applyFormatAction(action, state)
        }
    }

/** #217: стиль из плавающего меню выделения (кроме LINK — его ведёт диалог). */
internal fun applyFormatFromMenu(action: FormatAction?, state: TextFieldState): Boolean {
    val sel = state.selection
    if (sel.collapsed) return false
    val patch = when (action) {
        null -> TextFormatOps.clear(state.text.toString(), sel.start, sel.end)
        FormatAction.QUOTE -> TextFormatOps.prefixLines(state.text.toString(), sel.start, sel.end, "> ")
        FormatAction.LINK -> return false
        else -> return applyFormatAction(action, state)
    } ?: return false
    state.edit {
        replace(patch.start, patch.end, patch.text)
        selection = TextRange(patch.selectionStart, patch.selectionEnd)
    }
    return true
}
