@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

// Обрезка записанного голосового/кружка перед отправкой: волна с ручками и нарезка MP4/M4A.
// Вынесено из ChatScreens.kt (задача #3), поведение не менялось.

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import java.io.File

internal fun cutMediaFile(source: File, startUs: Long, endUs: Long, dest: File): File {
    val extractor = android.media.MediaExtractor()
    val muxer = android.media.MediaMuxer(dest.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        extractor.setDataSource(source.absolutePath)
        val trackMap = mutableMapOf<Int, Int>()
        var haveVideo = false
        var haveAudio = false
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
            when {
                mime.startsWith("video") && !haveVideo -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveVideo = true
                }
                mime.startsWith("audio") && !haveAudio -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveAudio = true
                }
            }
        }
        if (trackMap.isEmpty()) return source
        muxer.start()
        for ((index, _) in trackMap) extractor.selectTrack(index)
        extractor.seekTo(startUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
        while (true) {
            val trackIndex = extractor.sampleTrackIndex
            if (trackIndex < 0) break
            val muxTrack = trackMap[trackIndex]
            if (muxTrack == null) {
                extractor.advance()
                continue
            }
            val ptsUs = extractor.sampleTime
            if (ptsUs > endUs) break
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (ptsUs >= startUs) {
                muxer.writeSampleData(muxTrack, buffer, android.media.MediaCodec.BufferInfo().apply {
                    offset = 0
                    this.size = size
                    presentationTimeUs = ptsUs - startUs
                    flags = if (extractor.sampleFlags and android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) {
                        android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                })
            }
            extractor.advance()
        }
        muxer.stop()
        return if (dest.exists() && dest.length() > 0) dest else source
    } catch (e: Exception) {
        return source
    } finally {
        runCatching { muxer.release() }
        runCatching { extractor.release() }
    }
}

@Composable
internal fun TrimWaveform(
    levels: List<Float>,
    startFrac: Float,
    endFrac: Float,
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.height(44.dp).onSizeChangedCompat { widthPx = it.toFloat() }
    ) {
        WaveformBars(
            levels = levels.ifEmpty { WaveformCodec.placeholder("trim") },
            progress = 1f,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)
        )
        // dimmed regions outside the trim range
        Box(
            Modifier.align(Alignment.CenterStart)
                .width(with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth.value * startFrac).dp })
                .fillMaxHeightCompat()
                .background(Color.Black.copy(alpha = 0.4f))
        )
        Box(
            Modifier.align(Alignment.CenterEnd)
                .width(with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth.value * (1f - endFrac)).dp })
                .fillMaxHeightCompat()
                .background(Color.Black.copy(alpha = 0.4f))
        )
        // handles
        TrimHandle(
            frac = startFrac,
            containerPx = widthPx,
            onFrac = { onStartChange(it.coerceIn(0f, endFrac - 0.03f)) },
            modifier = Modifier.align(Alignment.CenterStart)
        )
        TrimHandle(
            frac = endFrac,
            containerPx = widthPx,
            onFrac = { onEndChange(it.coerceIn(startFrac + 0.03f, 1f)) },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

internal fun Modifier.onSizeChangedCompat(block: (Int) -> Unit): Modifier =
    this.then(Modifier.onSizeChanged { block(it.width) })

internal fun Modifier.fillMaxHeightCompat(): Modifier =
    this.then(Modifier.fillMaxHeight())

@Composable
internal fun androidx.compose.foundation.layout.BoxWithConstraintsScope.TrimHandle(
    frac: Float,
    containerPx: Float,
    onFrac: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val handleWidthPx = with(density) { 18.dp.toPx() }
    val xPx = (frac * containerPx - handleWidthPx / 2f).coerceIn(0f, (containerPx - handleWidthPx).coerceAtLeast(0f))
    Box(
        modifier
            .offset { androidx.compose.ui.unit.IntOffset(xPx.toInt(), 0) }
            .width(18.dp)
            .fillMaxHeightCompat()
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary)
            .pointerInput(frac, containerPx) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val newFrac = ((frac * containerPx) + dragAmount) / containerPx.coerceAtLeast(1f)
                    onFrac(newFrac)
                }
            }
    )
}
