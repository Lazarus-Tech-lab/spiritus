package ru.spiritus.android.ui

import kotlinx.coroutines.launch
import android.content.Context
import java.util.Base64
import kotlin.math.log10
import kotlin.math.max
import ru.spiritus.android.data.AttachmentResponse

/* Медиа в пузырях без UI-фреймворка: волна голосового, прослушанные, кадрирование видео, ключ кэша стикера. */

/**
 * Форма волны голосового (как в Telegram): уровни 0..1, на сервер уходят
 * base64 от ≤100 байт (0..255) — поле `waveform` вложения (бэкенд 1.2.0).
 */
object WaveformCodec {
    const val MAX_POINTS = 100

    /** MediaRecorder.maxAmplitude (0..32767) → 0..1 по логарифмической шкале (−50 дБ..0 дБ). */
    fun normalizeAmplitude(maxAmplitude: Int): Float {
        if (maxAmplitude <= 0) return 0f
        val db = 20.0 * log10(maxAmplitude / 32767.0)
        return ((db + 50.0) / 50.0).toFloat().coerceIn(0f, 1f)
    }

    /** Сжимает ряд до [points] столбиков, беря максимум в каждом отрезке (пики не теряются). */
    fun resample(levels: List<Float>, points: Int): List<Float> {
        if (levels.isEmpty() || points <= 0) return emptyList()
        if (levels.size <= points) return levels
        return List(points) { i ->
            val from = i * levels.size / points
            val to = max(from + 1, (i + 1) * levels.size / points)
            var m = 0f
            for (j in from until to) if (levels[j] > m) m = levels[j]
            m
        }
    }

    /** Часть записи между долями [startFrac]..[endFrac] (для обрезки перед отправкой). */
    fun slice(levels: List<Float>, startFrac: Float, endFrac: Float): List<Float> {
        if (levels.isEmpty()) return levels
        val from = (startFrac.coerceIn(0f, 1f) * levels.size).toInt().coerceIn(0, levels.size - 1)
        val to = (endFrac.coerceIn(0f, 1f) * levels.size).toInt().coerceIn(from + 1, levels.size)
        return levels.subList(from, to)
    }

    fun encode(levels: List<Float>): String? {
        val points = resample(levels, MAX_POINTS)
        if (points.isEmpty()) return null
        val bytes = ByteArray(points.size) { (points[it].coerceIn(0f, 1f) * 255f).toInt().toByte() }
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun decode(waveform: String?): List<Float>? {
        if (waveform.isNullOrBlank()) return null
        val bytes = runCatching { Base64.getDecoder().decode(waveform.trim()) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return bytes.map { (it.toInt() and 0xFF) / 255f }
    }

    /** Псевдо-волна для старых голосовых без `waveform`: стабильная по id. */
    fun placeholder(seed: String, points: Int = 32): List<Float> {
        var h = seed.hashCode()
        return List(points) {
            h = h * 1103515245 + 12345
            0.25f + ((h ushr 16) and 0x7FFF) / 32767f * 0.6f
        }
    }
}

object VoicePlayedStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences("voice_played", Context.MODE_PRIVATE)

    fun isPlayed(context: Context, id: String): Boolean =
        prefs(context).getStringSet("ids", emptySet())?.contains(id) == true

    fun mark(context: Context, id: String) {
        val p = prefs(context)
        val set = (p.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(id)) p.edit().putStringSet("ids", set).apply()
    }

    /**
     * #351: прослушано — локально и на сервере (синхронно на моих устройствах, отправитель увидит). Своё сервер не
     * отмечает; уже отмеченное ([alreadyOnServer]) не шлём повторно.
     */
    fun markListened(context: Context, vm: ru.spiritus.android.ui.MainViewModel, id: String, alreadyOnServer: Boolean) {
        mark(context, id)
        if (alreadyOnServer) return
        kotlinx.coroutines.MainScope().launch { runCatching { vm.api.markListened(id) } }
    }

    /** #351: показывать ли точку «не прослушано»: у получателя — пока он не прослушал, у отправителя — пока не прослушали его. */
    fun unplayedDot(context: Context, att: ru.spiritus.android.data.AttachmentResponse, own: Boolean): Boolean =
        if (own) att.listened == false
        else att.listenedByMe != true && !isPlayed(context, att.id)
}

fun applyVideoTransform(view: android.view.TextureView, videoW: Int, videoH: Int, viewW: Int, viewH: Int, centerCrop: Boolean) {
    if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) return
    // TextureView already stretches the buffer to the view bounds; the
    // transform must supply only the RELATIVE factor vs that default stretch.
    val stretchX = viewW.toFloat() / videoW
    val stretchY = viewH.toFloat() / videoH
    val uniform = if (centerCrop) maxOf(stretchX, stretchY) else minOf(stretchX, stretchY)
    val fx = uniform / stretchX
    val fy = uniform / stretchY
    val matrix = android.graphics.Matrix().apply {
        setScale(fx, fy, viewW / 2f, viewH / 2f)
    }
    view.setTransform(matrix)
}

/**
 * Ключ кэша стикера в чате (#100): предпочитаем stickerId — у снапшота-вложения ([AttachmentResponse.id])
 * он новый при каждой отправке, а стикер один и тот же. Без stickerId (старый сервер) — id вложения.
 * Расширения нет намеренно: один файл (WebP или старый WebM) скачивается один раз во всех местах,
 * а формат определяется по сигнатуре — см. [stickerFileIsImage].
 */
fun stickerCacheKey(att: AttachmentResponse): String =
    "sticker2_${att.stickerId ?: att.id}" // #511: sticker2_ — старый кэш (со шлейфом) отбрасывается
