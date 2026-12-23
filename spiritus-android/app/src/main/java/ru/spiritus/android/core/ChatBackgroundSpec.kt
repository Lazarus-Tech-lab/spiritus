package ru.spiritus.android.core

import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * #318: описание фона чата — то, что хранится на сервере (поле spec) и пересылается «Поделиться».
 * Цвета — строки «#AARRGGBB». [blur] и [dim] — 0..1 (размытие картинки; затемнение любого фона).
 */
@Serializable
data class ChatBackgroundSpec(
    val type: String = TYPE_COLOR,
    val color: String = "#FFDDE3EC",
    val color2: String? = null,
    val angle: Int = 90,
    val attachmentId: String? = null,
    val blur: Float = 0f,
    val dim: Float = 0f,
    /** #401: фон по размеру экрана — при открытой клавиатуре не сжимается, а обрезается снизу. */
    val fixed: Boolean = false,
) {
    fun colorInt(): Int = parseColor(color)
    fun color2Int(): Int = parseColor(color2 ?: color)

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val TYPE_COLOR = "color"
        const val TYPE_GRADIENT = "gradient"
        const val TYPE_IMAGE = "image"

        /** Префикс сообщения «Поделиться фоном»: остальное — base64url(JSON). */
        const val SHARE_PREFIX = "spiritus-bg:v1:"

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

        fun fromJson(s: String?): ChatBackgroundSpec? =
            s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() }
                ?.takeIf { it.type == TYPE_COLOR || it.type == TYPE_GRADIENT || (it.type == TYPE_IMAGE && it.attachmentId != null) }

        fun parseColor(s: String): Int = runCatching {
            val h = s.removePrefix("#")
            when (h.length) {
                6 -> (0xFF000000 or h.toLong(16)).toInt()
                8 -> h.toLong(16).toInt()
                else -> null
            }
        }.getOrNull() ?: 0xFFDDE3EC.toInt()

        fun colorString(c: Int): String = "#%08X".format(c)

        /** Текст сообщения «Поделиться»: префикс + base64url(JSON). */
        fun shareText(spec: ChatBackgroundSpec): String =
            SHARE_PREFIX + Base64.encodeToString(spec.toJson().toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        /** Разобрать присланный фон из текста сообщения (или null). */
        fun parseShare(body: String?): ChatBackgroundSpec? {
            val t = body?.trim() ?: return null
            if (!t.startsWith(SHARE_PREFIX)) return null
            val raw = runCatching { String(Base64.decode(t.removePrefix(SHARE_PREFIX), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8) }.getOrNull()
            return fromJson(raw)
        }

        /** Палитра сплошных цветов (светлые и тёмные). */
        val PRESET_COLORS = listOf(
            "#FFDDE3EC", "#FFE8DFD3", "#FFD9EAD7", "#FFD7E4F0", "#FFEBD9E8", "#FFF3E7C9",
            "#FF1E2530", "#FF2B2233", "#FF1F2E27", "#FF16263A", "#FF33261F", "#FF0E1116",
        )

        /** Пресеты градиентов (два цвета). */
        val PRESET_GRADIENTS = listOf(
            "#FF8EC5FC" to "#FFE0C3FC", "#FFF6D365" to "#FFFDA085", "#FF84FAB0" to "#FF8FD3F4", "#FFA1C4FD" to "#FFC2E9FB",
            "#FFFBC2EB" to "#FFA6C1EE", "#FF667EEA" to "#FF764BA2", "#FF0F2027" to "#FF2C5364", "#FF232526" to "#FF414345",
        )
    }
}
