package ru.spiritus.android.core

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer

/**
 * #167: обрезка видео перед отправкой без перекодирования (MediaExtractor → MediaMuxer):
 * быстро и без потери качества; начало прилипает к ближайшему предыдущему ключевому кадру.
 */
object VideoTrim {
    const val MIN_LENGTH_MS = 1_000L

    /** Нормализовать выбранный диапазон: в пределах ролика, не короче [MIN_LENGTH_MS]. */
    fun clampRange(startMs: Long, endMs: Long, durationMs: Long): Pair<Long, Long> {
        if (durationMs <= MIN_LENGTH_MS) return 0L to durationMs.coerceAtLeast(0)
        var s = startMs.coerceIn(0, durationMs)
        var e = endMs.coerceIn(0, durationMs)
        if (e < s) { val t = s; s = e; e = t }
        if (e - s < MIN_LENGTH_MS) {
            e = (s + MIN_LENGTH_MS).coerceAtMost(durationMs)
            s = (e - MIN_LENGTH_MS).coerceAtLeast(0)
        }
        return s to e
    }

    /** Ролик целиком — обрезать нечего. */
    fun isFullRange(startMs: Long, endMs: Long, durationMs: Long): Boolean =
        startMs <= 0 && endMs >= durationMs

    /** MediaMetadataRetriever.close() есть только с API 29 (minSdk 26) — release() вручную. */
    private fun <T> withRetriever(context: Context, uri: Uri, block: (MediaMetadataRetriever) -> T): T? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            block(r)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    fun durationMs(context: Context, uri: Uri): Long =
        withRetriever(context, uri) {
            it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } ?: 0L

    @SuppressLint("WrongConstant")
    fun trim(context: Context, src: Uri, startMs: Long, endMs: Long, out: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(context, src, null)
            out.parentFile?.mkdirs()
            val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val rotation = withRetriever(context, src) {
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
            } ?: 0
            mux.setOrientationHint(rotation)
            val trackMap = HashMap<Int, Int>()
            var maxInput = 1 shl 20
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                extractor.selectTrack(i)
                trackMap[i] = mux.addTrack(format)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxInput = maxOf(maxInput, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
            }
            if (trackMap.isEmpty()) return false
            val startUs = startMs * 1000
            val endUs = endMs * 1000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            mux.start()
            val buffer = ByteBuffer.allocate(maxInput)
            val info = MediaCodec.BufferInfo()
            var firstUs = -1L
            var written = 0
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val time = extractor.sampleTime
                if (time > endUs) break
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (firstUs < 0) firstUs = time
                val dst = trackMap[track]
                if (dst != null) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = (time - firstUs).coerceAtLeast(0)
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    mux.writeSampleData(dst, buffer, info)
                    written++
                }
                extractor.advance()
            }
            mux.stop()
            written > 0 && out.length() > 0
        } catch (e: Exception) {
            AppLog.w("video-trim", "trim failed", e)
            out.delete()
            false
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }
}
