package ru.spiritus.android.ui

import ru.spiritus.android.core.CustomCandidate
import ru.spiritus.android.core.EmojiMatch
import ru.spiritus.android.data.StickerResponse

/** #169: индекс «эмодзи → стикеры» по установленным и своим пакам; кэш на 10 минут, сбрасывается правками паков. */
object StickerEmojiIndex {
    private const val TTL_MS = 10 * 60_000L
    @Volatile private var loadedAt = 0L
    @Volatile private var index: Map<String, List<StickerResponse>> = emptyMap()
    /** #319: свои смайлики (паки EMOJI) — отдельно: подсказки в тексте, а не стикеры. */
    @Volatile private var emojiIndex: Map<String, List<Pair<String, StickerResponse>>> = emptyMap()

    /** #461: все свои смайлики для подсказок по слову/имени. */
    @Volatile private var customAll: List<CustomCandidate> = emptyList()

    fun invalidate() { loadedAt = 0L }

    suspend fun allCustoms(vm: MainViewModel): List<CustomCandidate> {
        load(vm)
        return customAll
    }

    suspend fun forEmoji(vm: MainViewModel, emoji: String): List<StickerResponse> {
        load(vm)
        return index[EmojiMatch.searchKey(emoji)].orEmpty()
    }

    /** #319: свои смайлики с этим эмодзи: (packId, смайлик). */
    suspend fun customFor(vm: MainViewModel, emoji: String): List<Pair<String, StickerResponse>> {
        load(vm)
        return emojiIndex[EmojiMatch.searchKey(emoji)].orEmpty()
    }

    private suspend fun load(vm: MainViewModel) {
        if (System.currentTimeMillis() - loadedAt <= TTL_MS) return
        val map = HashMap<String, MutableList<StickerResponse>>()
        val all = ArrayList<CustomCandidate>()
        val emojiMap = HashMap<String, MutableList<Pair<String, StickerResponse>>>()
        runCatching {
            for (pack in vm.api.myStickerPacks()) {
                val detail = runCatching { vm.api.stickerPackDetail(pack.id) }.getOrNull() ?: continue
                for (s in detail.stickers) {
                    if (pack.kind == "EMOJI") {
                        val list = s.emojis.ifEmpty { EmojiMatch.split(s.emoji.orEmpty()) }
                        all += CustomCandidate(pack.id, s.id, s.name.orEmpty(), list, s.keywords)
                    }
                    // #317: у стикера может быть несколько эмодзи; ключ — без тона кожи и вариаций.
                    for (e in EmojiMatch.split(s.emoji.orEmpty()).map(EmojiMatch::searchKey).distinct()) {
                        if (pack.kind == "EMOJI") emojiMap.getOrPut(e) { mutableListOf() } += pack.id to s
                        else map.getOrPut(e) { mutableListOf() } += s
                    }
                }
            }
            index = map
            emojiIndex = emojiMap
            customAll = all
            loadedAt = System.currentTimeMillis()
        }
    }
}

/** #319: эмодзи прямо перед курсором, если в поле есть и другой текст (подсказки своих смайликов); иначе null. */
fun emojiBeforeCursor(text: String, cursor: Int): String? {
    if (cursor <= 0 || cursor > text.length) return null
    val before = text.substring(0, cursor)
    val last = EmojiMatch.split(before.takeLast(16)).lastOrNull() ?: return null
    if (!before.endsWith(last)) return null
    val rest = (before.dropLast(last.length) + text.substring(cursor)).trim()
    if (rest.isEmpty() || EmojiMatch.singleEmoji(text.trim()) != null) return null // одиночный эмодзи — это подсказки стикеров
    return last
}

