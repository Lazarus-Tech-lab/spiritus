package ru.spiritus.android.ui.stickers

import android.graphics.drawable.Animatable
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.BitmapCache
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.decodeAnimatedSticker
import ru.spiritus.android.ui.decodeStickerBitmap
import ru.spiritus.android.ui.stickerFileIsAnimated

/**
 * Миниатюра стикера в [ImageView] (панель, список паков, окно пака): файл из общего кэша
 * `sticker_<id>`, анимированный WebP/GIF — с анимацией, иначе — кадр. Переиспользуемые
 * ячейки отсекаются по тегу.
 */
fun ImageView.bindSticker(scope: CoroutineScope, vm: MainViewModel, packId: String, stickerId: String, rev: Int = 0) {
    tag = stickerId
    setImageDrawable(null)
    scope.launch {
        val file = runCatching {
            withContext(Dispatchers.IO) { AttachmentCache.obtain(context, stickerFileKey(stickerId, rev)) { dest -> vm.api.downloadStickerTo(packId, stickerId, dest, rev) } }
        }.getOrNull() ?: return@launch
        if (tag != stickerId) return@launch
        val anim = if (withContext(Dispatchers.IO) { stickerFileIsAnimated(file) }) withContext(Dispatchers.IO) { decodeAnimatedSticker(file) } else null
        if (tag != stickerId) return@launch
        if (anim != null) { setImageDrawable(anim); (anim as? Animatable)?.start(); return@launch }
        val key = "sticker:${file.absolutePath}"
        val bmp = BitmapCache.get(key) ?: withContext(Dispatchers.IO) { decodeStickerBitmap(file) }?.also { BitmapCache.put(key, it) }
        if (tag == stickerId) setImageBitmap(bmp)
    }
}

/** Ключ файла стикера в кэше: id+rev (#511), префикс `sticker2_` (старый `sticker_` со шлейфом не используется). */
fun stickerFileKey(stickerId: String, rev: Int): String =
    if (rev > 0) "sticker2_${stickerId}_r$rev" else "sticker2_$stickerId"
