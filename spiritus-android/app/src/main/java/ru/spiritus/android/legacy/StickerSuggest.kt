package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import ru.spiritus.android.core.EmojiMatch
import ru.spiritus.android.data.StickerResponse

/** Индекс «эмодзи → стикеры» по установленным и своим пакам; кэш на 10 минут, сбрасывается правками паков. */
internal object StickerEmojiIndex {
    private const val TTL_MS = 10 * 60_000L
    @Volatile private var loadedAt = 0L
    @Volatile private var index: Map<String, List<StickerResponse>> = emptyMap()

    fun invalidate() { loadedAt = 0L }

    suspend fun forEmoji(vm: MainViewModel, emoji: String): List<StickerResponse> {
        if (System.currentTimeMillis() - loadedAt > TTL_MS) {
            val map = HashMap<String, MutableList<StickerResponse>>()
            runCatching {
                for (pack in vm.api.myStickerPacks()) {
                    val detail = runCatching { vm.api.stickerPackDetail(pack.id) }.getOrNull() ?: continue
                    for (s in detail.stickers) {
                        val e = s.emoji?.let(EmojiMatch::normalize)?.takeIf { it.isNotBlank() } ?: continue
                        map.getOrPut(e) { mutableListOf() } += s
                    }
                }
                index = map
                loadedAt = System.currentTimeMillis()
            }
        }
        return index[EmojiMatch.normalize(emoji)].orEmpty()
    }
}

/** #169: подсказки стикеров, когда в поле ввода ровно один эмодзи; тап отправляет стикер. */
@Composable
internal fun StickerSuggestionsRow(
    vm: MainViewModel,
    text: String,
    onPick: (StickerResponse) -> Unit
) {
    val emoji = EmojiMatch.singleEmoji(text) ?: return
    val items by produceState<List<StickerResponse>>(emptyList(), emoji) { value = StickerEmojiIndex.forEmoji(vm, emoji) }
    if (items.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 2.dp) {
        LazyRow(
            modifier = Modifier.padding(vertical = 6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items, key = { it.id }) { sticker ->
                StickerPreviewThumb(
                    vm = vm, packId = sticker.packId, sticker = sticker,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).clickable { onPick(sticker) }
                )
            }
        }
    }
}
