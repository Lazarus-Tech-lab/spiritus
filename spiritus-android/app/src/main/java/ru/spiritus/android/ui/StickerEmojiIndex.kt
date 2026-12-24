package ru.spiritus.android.ui

import ru.spiritus.android.core.CustomCandidate
import ru.spiritus.android.core.EmojiMatch
import ru.spiritus.android.core.HintSticker
import ru.spiritus.android.core.RefreshGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.spiritus.android.data.StickerResponse

/** #169: индекс «эмодзи → стикеры» по установленным и своим пакам; кэш на 10 минут, сбрасывается правками паков. */
object StickerEmojiIndex {
    private const val TTL_MS = 10 * 60_000L
    // #498: после TTL показываем кэш, обновляем фоном; не чаще одного запроса за TTL.
    private val loadGate = RefreshGate(TTL_MS)
    private val hintGate = RefreshGate(TTL_MS)
    private val pubGate = RefreshGate(TTL_MS)
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private suspend fun refresh(gate: RefreshGate, block: suspend () -> Boolean) {
        if (!gate.tryStart(System.currentTimeMillis())) return
        suspend fun run() {
            try { gate.done(System.currentTimeMillis(), block()) }
            catch (e: kotlinx.coroutines.CancellationException) { gate.cancelled(); throw e }
            catch (e: Exception) { gate.done(System.currentTimeMillis(), false) }
        }
        if (gate.hasData) bg.launch { run() } else run()
    }
    @Volatile private var index: Map<String, List<StickerResponse>> = emptyMap()
    /** #319: свои смайлики (паки EMOJI) — отдельно: подсказки в тексте, а не стикеры. */
    @Volatile private var emojiIndex: Map<String, List<Pair<String, StickerResponse>>> = emptyMap()

    /** #461: все свои смайлики для подсказок по слову/имени. */
    @Volatile private var customAll: List<CustomCandidate> = emptyList()

    fun invalidate() { loadGate.invalidate(); hintGate.invalidate(); pubGate.invalidate() }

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

    /** #462: все стикеры (не смайлики) — свои паки и публичные неустановленные — для панели подсказок. */
    @Volatile private var hintAll: List<HintSticker> = emptyList()
    private const val PUBLIC_PACKS_LIMIT = 20

    suspend fun hintCandidates(vm: MainViewModel, withPublic: Boolean): List<HintSticker> {
        load(vm)
        refresh(hintGate) {
            val out = ArrayList<HintSticker>()
            for (pack in vm.api.myStickerPacks()) {
                if (pack.kind == "EMOJI") continue
                val detail = runCatching { vm.api.stickerPackDetail(pack.id) }.getOrNull() ?: continue
                for (s in detail.stickers) out += HintSticker(pack.id, s.id, s.emojis.ifEmpty { EmojiMatch.split(s.emoji.orEmpty()) }, true)
            }
            hintMine = out.toList()
            true
        }
        if (withPublic) refresh(pubGate) {
            val pub = ArrayList<HintSticker>()
            val mine = hintMine.map { it.packId }.toSet()
            for (pack in vm.api.stickerPacksCatalog(kind = "STICKER").filter { it.id !in mine && !it.installedByMe }.take(PUBLIC_PACKS_LIMIT)) {
                val detail = runCatching { vm.api.stickerPackDetail(pack.id) }.getOrNull() ?: continue
                for (s in detail.stickers) pub += HintSticker(pack.id, s.id, s.emojis.ifEmpty { EmojiMatch.split(s.emoji.orEmpty()) }, false)
            }
            hintPublic = pub
            true
        }
        return if (withPublic) hintMine + hintPublic else hintMine
    }

    @Volatile private var hintMine: List<HintSticker> = emptyList()
    @Volatile private var hintPublic: List<HintSticker> = emptyList()

    private suspend fun load(vm: MainViewModel) = refresh(loadGate) {
        val map = HashMap<String, MutableList<StickerResponse>>()
        val all = ArrayList<CustomCandidate>()
        val emojiMap = HashMap<String, MutableList<Pair<String, StickerResponse>>>()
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
        true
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

