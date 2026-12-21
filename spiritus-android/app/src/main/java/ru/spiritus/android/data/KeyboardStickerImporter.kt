package ru.spiritus.android.data

import android.content.Context
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.KeyboardStickers

/**
 * #168: стикер из клавиатуры → обычный стикер мессенджера. Картинка один раз загружается
 * в приватный пак владельца «Из клавиатуры» (isPublic = false — виден только ему),
 * повторная вставка того же файла (SHA-256) берёт уже загруженный стикер.
 * Пак заполнен (120) — создаётся следующий. Таблица хеш → стикер своя на сервер и пользователя.
 */
class KeyboardStickerImporter(
    context: Context,
    private val api: ApiClient,
    serverId: String,
    userId: String
) {
    private val prefs = context.getSharedPreferences(
        "kb_stickers_" + KeyboardStickers.sha256Hex("$serverId|$userId".toByteArray()).take(16),
        Context.MODE_PRIVATE
    )

    /** id стикера, готового к отправке. */
    suspend fun import(bytes: ByteArray, mime: String, packTitle: String): String {
        val hash = KeyboardStickers.sha256Hex(bytes)
        prefs.getString("h:$hash", null)?.let { cached ->
            val packId = prefs.getString("pack", null)
            // Стикер могли удалить из пака вручную — тогда загружаем заново.
            val alive = packId != null && runCatching {
                api.stickerPackDetail(packId).stickers.any { it.id == cached }
            }.getOrDefault(true)
            if (alive) return cached
        }
        val packId = packWithRoom(packTitle)
        val ext = if (mime.contains("png")) "png" else "webp"
        val sticker = api.addStickerBytes(packId, bytes, "keyboard.$ext", mime)
        prefs.edit().putString("h:$hash", sticker.id).apply()
        AppLog.i("kb-sticker", "imported into pack, size=${bytes.size}")
        return sticker.id
    }

    private suspend fun packWithRoom(title: String): String {
        val saved = prefs.getString("pack", null)
        if (saved != null) {
            val detail = runCatching { api.stickerPackDetail(saved) }.getOrNull()
            if (detail != null && detail.stickers.size < MAX_PER_PACK) return saved
        }
        val n = prefs.getInt("pack_n", 0) + 1
        val pack = api.createStickerPack(if (n == 1) title else "$title $n", null, false)
        prefs.edit().putString("pack", pack.id).putInt("pack_n", n).apply()
        return pack.id
    }

    private companion object {
        const val MAX_PER_PACK = 120
    }
}
