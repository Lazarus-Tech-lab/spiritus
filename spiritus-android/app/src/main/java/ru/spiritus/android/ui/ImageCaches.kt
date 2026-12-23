package ru.spiritus.android.ui

import android.graphics.Bitmap

/* Кэши вложений и картинок (диск + память), общие для всех экранов. */

// ---------- images ----------

/** Persisted aspect ratios (w/h) per attachment id, so bubbles reserve the
 *  right height before the image arrives and do not jump on (re)load. */
object AttachmentAspectStore {
    private fun prefs(context: android.content.Context) =
        context.getSharedPreferences("img_aspects", android.content.Context.MODE_PRIVATE)

    fun get(context: android.content.Context, attachmentId: String?): Float? {
        if (attachmentId.isNullOrBlank()) return null
        val raw = prefs(context).getString("a_$attachmentId", null) ?: return null
        return raw.toFloatOrNull()
    }

    fun put(context: android.content.Context, attachmentId: String?, width: Int, height: Int) {
        if (attachmentId.isNullOrBlank() || width <= 0 || height <= 0) return
        prefs(context).edit().putString("a_$attachmentId", (width.toFloat() / height.toFloat()).toString()).apply()
    }

    fun attachmentIdFromPath(path: String?): String? {
        if (path == null) return null
        val marker = "/attachments/"
        val idx = path.indexOf(marker)
        if (idx < 0) return null
        val rest = path.substring(idx + marker.length)
        return rest.substringBefore('/').substringBefore('?').takeIf { it.isNotBlank() }
    }
}

/**
 * Persistent on-disk cache for attachment files (stickers, video notes,
 * downloads): lives in filesDir so the system cache evictor cannot drop it.
 * Files are keyed by a caller-provided stable name (usually the attachment id).
 */
object AttachmentCache {
    fun dir(context: android.content.Context): java.io.File =
        java.io.File(context.filesDir, "attachments_cache").apply { mkdirs() }

    fun file(context: android.content.Context, key: String): java.io.File =
        java.io.File(dir(context), key.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    /** Returns the cached file, downloading it via [downloader] on first use. */
    suspend fun obtain(
        context: android.content.Context,
        key: String,
        downloader: suspend (java.io.File) -> Unit
    ): java.io.File {
        val target = file(context, key)
        if (target.exists() && target.length() > 0) return target
        val tmp = java.io.File(dir(context), key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".part")
        downloader(tmp)
        if (tmp.exists() && tmp.length() > 0) {
            tmp.renameTo(target)
        }
        return target
    }
}

/** On-disk cache of downloaded image bytes (survives process restarts). */
object DiskImageCache {
    private fun fileFor(context: android.content.Context, path: String): java.io.File {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(path.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it) } + ".bin"
        val dir = java.io.File(context.cacheDir, "imgcache").apply { mkdirs() }
        return java.io.File(dir, name)
    }

    /** #24: лежит ли картинка уже в кэше — без чтения байтов (нужно для политики автозагрузки). */
    fun has(context: android.content.Context, path: String): Boolean {
        val file = fileFor(context, path)
        return file.exists() && file.length() > 0L
    }

    fun read(context: android.content.Context, path: String): ByteArray? {
        val file = fileFor(context, path)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun write(context: android.content.Context, path: String, bytes: ByteArray) {
        runCatching { fileFor(context, path).writeBytes(bytes) }
    }
}

object BitmapCache {
    private val cache = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean =
            size > 64
    }

    @Synchronized
    fun get(key: String): Bitmap? = cache[key]

    @Synchronized
    fun put(key: String, bitmap: Bitmap) {
        cache[key] = bitmap
    }
}

