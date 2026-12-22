package ru.spiritus.android.legacy.components

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.spiritus.android.R

/** Emoji categories shown in the picker (unicode sequences, no assets needed). */
val EmojiCategories: List<Pair<Int, List<String>>> = listOf(
    R.string.emoji_smileys to listOf(
        "😀", "😁", "😂", "🤣", "😃", "😄", "😅", "😆", "😉", "😊", "😋", "😎",
        "😍", "😘", "🥰", "😗", "😙", "😚", "🙂", "🤗", "🤩", "🤔", "🤨", "😐",
        "😑", "😶", "🙄", "😏", "😣", "😥", "😮", "🤐", "😯", "😪", "😫", "🥱",
        "😴", "😌", "😛", "😜", "😝", "🤤", "😒", "😓", "😔", "😕", "🙃", "🫠",
        "😬", "🫡", "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶", "🥴", "😵",
        "🤯", "🤠", "🥳", "🥸", "😈", "👿", "👹", "👺", "💀", "👻", "👽", "🤖",
        "💩", "😺", "😸", "😹", "😻", "😼", "😽", "🙀", "😿", "😾"
    ),
    R.string.emoji_people to listOf(
        "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞", "🫰", "🤟",
        "🤘", "🤙", "👈", "👉", "👆", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛",
        "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏", "💪", "👀", "👁️", "👅",
        "👄", "💋", "🧠", "🫀", "🦷", "👶", "🧒", "👦", "👧", "🧑", "👱‍♂️", "👱‍♀️",
        "🧔", "👵", "👴", "👮‍♂️", "🕵️‍♂️", "👷‍♂️", "👨‍🎤", "👩‍🎤", "🧑‍🏫", "👨‍💻", "👩‍💻",
        "🧑‍🚀", "👨‍🚀", "👩‍🚀"
    ),
    R.string.emoji_hearts to listOf(
        "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔", "❣️", "💕",
        "💞", "💓", "💗", "💖", "💘", "💝", "💟", "☮️", "☯️", "♈", "♉", "♊",
        "♋", "♌", "♍", "♎", "♏", "♐", "♑", "♒", "♓", "💯", "💢", "💥",
        "💫", "💦", "💨", "💤", "💭", "💬", "🗨️", "🔥", "⭐", "✨", "⚡", "☀️",
        "🌙", "🌍", "🌎", "🌏"
    ),
    R.string.emoji_objects to listOf(
        "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮",
        "🐷", "🐸", "🐵", "🙈", "🙉", "🙊", "🐒", "🐔", "🐧", "🐦", "🦆", "🦅",
        "🦉", "🦇", "🐺", "🐗", "🐴", "🦄", "🐝", "🦋", "🐌", "🐞", "🐜", "🦟",
        "🦗", "🕷️", "🦂", "🐢", "🐍", "🦎", "🦖", "🐙", "🦑", "🦐", "🍇", "🍈",
        "🍉", "🍊", "🍋", "🍌", "🍍", "🥭", "🍎", "🍏", "🍐", "🍑", "🍒", "🍓",
        "🫐", "🥝", "🍅", "🥑", "🍆", "🥔", "🥕", "🌽", "🌶️", "🥒", "🥬", "🥦",
        "🍄", "🥜", "🍞", "🧀", "🥚", "🍳", "🥞", "🧇", "🥓", "🥩", "🍗", "🍖",
        "🌭", "🍔", "🍟", "🍕", "🥪", "🌮", "🌯", "🥗", "🍝", "🍜", "🍛", "🍚",
        "🍩", "🍪", "🎂", "🍰", "🧁", "🍫", "🍬", "🍭", "🍮", "🍯", "🍼", "🥛",
        "☕", "🍵", "🧃", "🥤", "🍺", "🍻", "🥂", "🍷", "🥃", "🍸", "🍹", "🍾",
        "⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🏉", "🎱", "🏓", "🏸", "🥊", "🎮",
        "🕹️", "🎲", "♟️", "🎯", "🎳", "🎡", "🎢", "🎠", "🏇", "🏂", "🏄‍♂️", "🚣‍♀️",
        "🚴‍♀️", "🏆", "🏅", "🥇", "🥈", "🥉", "🎖️", "🎗️", "🎟️", "🎫", "🍿", "📺",
        "📷", "📸", "📹", "🔍", "🔎", "🔐", "🔒", "🔓", "🔑", "🗝️", "🔨", "🛠️",
        "⚒️", "⛏️", "🔧", "🔩", "⚙️", "💣", "🔪", "🗡️", "⚔️", "🛡️", "🚬", "🧸",
        "🪅", "🧨", "🪭", "🪆", "🪩", "💈", "🔮", "🪄", "📿", "🧿", "🧴", "🧹",
        "🧺", "🧻", "🚿", "🛁", "🛀", "🧼", "🪥", "🪒", "🧽", "🧯", "🛒"
    )
)

fun TextFieldValue.insertEmoji(emoji: String): TextFieldValue {
    val start = selection.start.coerceIn(0, text.length)
    val end = selection.end.coerceIn(start, text.length)
    val newText = text.substring(0, start) + emoji + text.substring(end)
    val cursor = start + emoji.length
    return TextFieldValue(newText, TextRange(cursor))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPickerSheet(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var categoryIndex by remember { mutableStateOf(0) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(EmojiCategories) { index, (labelRes, _) ->
                    FilterChip(
                        selected = categoryIndex == index,
                        onClick = { categoryIndex = index },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }
            val emojis = EmojiCategories[categoryIndex].second
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                contentPadding = PaddingValues(12.dp)
            ) {
                items(emojis) { emoji ->
                    Box(
                        Modifier
                            .clickable { onPick(emoji) }
                            .padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(emoji, fontSize = 26.sp)
                    }
                }
            }
        }
    }
}
