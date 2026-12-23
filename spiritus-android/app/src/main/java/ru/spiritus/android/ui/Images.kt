package ru.spiritus.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp

/**
 * Загрузка картинок с сервера (#253) — замена `RemoteImage`: память ([BitmapCache]) → диск
 * ([DiskImageCache]) → сеть (Bearer при [authenticated]). [transform] — для SECRET (расшифровка):
 * на диске лежат сырые байты (шифротекст), расшифровка — при каждом показе.
 */
object Images {
    suspend fun load(
        context: Context,
        path: String,
        authenticated: Boolean = true,
        transform: ((ByteArray) -> ByteArray?)? = null,
        maxSide: Int = 0,
    ): Bitmap? {
        val key = if (maxSide > 0) "$path#$maxSide" else path
        BitmapCache.get(key)?.let { return it }
        val api = (context.applicationContext as SpiritusApp).container.api
        return withContext(Dispatchers.IO) {
            val cached = runCatching { DiskImageCache.read(context, path) }.getOrNull()
            var bytes = cached ?: runCatching { api.downloadBytes(path, authenticated) }.getOrNull() ?: return@withContext null
            if (cached == null) runCatching { DiskImageCache.write(context, path, bytes) }
            if (transform != null) bytes = runCatching { transform(bytes) }.getOrNull() ?: return@withContext null
            val bmp = decode(bytes, maxSide) ?: return@withContext null
            BitmapCache.put(key, bmp)
            AttachmentAspectStore.put(context, AttachmentAspectStore.attachmentIdFromPath(path), bmp.width, bmp.height)
            bmp
        }
    }

    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? = runCatching {
        if (maxSide <= 0) return@runCatching BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    /** URL аватарки с версией: смена профиля сбрасывает кэш по пути (#48). */
    fun versioned(url: String?, version: String?): String? = when {
        url.isNullOrBlank() -> null
        version != null && !url.contains('?') -> url + "?v=" + java.net.URLEncoder.encode(version, "UTF-8")
        else -> url
    }
}

/**
 * Показать картинку в [ImageView]: предыдущая загрузка этого View отменяется (строки RecyclerView
 * переиспользуются). [onResult] — получилось ли (для заглушек/ошибок).
 */
fun ImageView.loadRemote(
    scope: CoroutineScope,
    path: String?,
    authenticated: Boolean = true,
    transform: ((ByteArray) -> ByteArray?)? = null,
    maxSide: Int = 0,
    onResult: (Bitmap?) -> Unit = {},
) {
    val previous = getTag(R.id.kit_image_path) as? String
    // #290: тот же адрес и картинка уже стоит — ничего не делаем (перепривязка строки ленты при новом
    // сообщении больше не мигает буквой-инициалом).
    if (!path.isNullOrBlank() && path == previous && drawable != null && getTag(R.id.kit_image_job).let { it == null || (it as Job).isCompleted }) {
        onResult((drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap); return
    }
    (getTag(R.id.kit_image_job) as? Job)?.cancel()
    setTag(R.id.kit_image_path, path)
    if (path.isNullOrBlank()) { setImageDrawable(null); onResult(null); return }
    val key = if (maxSide > 0) "$path#$maxSide" else path
    BitmapCache.get(key)?.let { setImageBitmap(it); onResult(it); return }
    // Тот же адрес с новой версией (?v=…) — старую картинку держим, пока не загрузится новая.
    if (previous?.substringBefore('?') != path.substringBefore('?')) setImageDrawable(null)
    val job = scope.launch {
        val bmp = Images.load(context, path, authenticated, transform, maxSide)
        if (getTag(R.id.kit_image_path) == path) {
            if (bmp != null) setImageBitmap(bmp)
            onResult(bmp)
        }
    }
    setTag(R.id.kit_image_job, job)
}
