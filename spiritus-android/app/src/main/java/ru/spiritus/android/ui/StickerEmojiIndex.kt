package ru.spiritus.android.ui

import ru.spiritus.android.core.EmojiMatch
import ru.spiritus.android.data.StickerResponse

/** #169: индекс «эмодзи → стикеры» по установленным и своим пакам; кэш на 10 минут, сбрасывается правками паков. */
object StickerEmojiIndex {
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
