package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.VideoTrim

private fun fmtMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Кадры-миниатюры ролика для полосы обрезки (MediaMetadataRetriever.release() — minSdk 26). */
@Composable
private fun rememberVideoFrames(uri: Uri, durationMs: Long, count: Int = 8): List<Bitmap> {
    val context = LocalContext.current
    val frames by produceState(emptyList<Bitmap>(), uri, durationMs) {
        if (durationMs <= 0) return@produceState
        value = withContext(Dispatchers.IO) {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                (0 until count).mapNotNull { i ->
                    val tUs = durationMs * 1000 * i / count
                    r.getFrameAtTime(tUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { f ->
                        val h = 96
                        val w = (f.width * h / f.height.coerceAtLeast(1)).coerceAtLeast(1)
                        Bitmap.createScaledBitmap(f, w, h, true).also { if (it !== f) f.recycle() }
                    }
                }
            } catch (e: Exception) {
                emptyList()
            } finally {
                runCatching { r.release() }
            }
        }
    }
    return frames
}

/**
 * #167: обрезка видео прямо под превью — полоса кадров и ползунки начала/конца.
 * Сама обрезка — при отправке ([VideoTrim.trim], без перекодирования).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoTrimBar(
    uri: Uri,
    durationMs: Long,
    range: Pair<Long, Long>,
    onRangeChange: (Pair<Long, Long>) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (durationMs <= VideoTrim.MIN_LENGTH_MS) return
    val frames = rememberVideoFrames(uri, durationMs)
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
            ) {
                frames.forEach { f ->
                    Image(
                        f.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
            RangeSlider(
                value = range.first.toFloat()..range.second.toFloat(),
                onValueChange = { v ->
                    onRangeChange(VideoTrim.clampRange(v.start.toLong(), v.endInclusive.toLong(), durationMs))
                },
                valueRange = 0f..durationMs.toFloat(),
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White.copy(alpha = 0.35f),
                    inactiveTrackColor = Color.Black.copy(alpha = 0.55f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        val (s, e) = range
        Text(
            if (VideoTrim.isFullRange(s, e, durationMs)) fmtMs(durationMs)
            else stringResource(R.string.video_trim_range, fmtMs(s), fmtMs(e), fmtMs(e - s)),
            color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 12.dp, top = 2.dp)
        )
    }
}
