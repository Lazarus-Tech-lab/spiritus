package ru.spiritus.android.ui

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.VideoTrim
import java.io.File

private fun fmtMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * #167: обрезка видео перед отправкой. Превью играет выбранный отрезок; «Готово» — новый файл
 * в кэше (без перекодирования, начало — по ближайшему ключевому кадру), [onTrimmed] получает его Uri.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoTrimDialog(uri: Uri, onDismiss: () -> Unit, onTrimmed: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var durationMs by remember(uri) { mutableLongStateOf(0L) }
    var range by remember(uri) { mutableStateOf(0f..0f) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var videoView by remember { mutableStateOf<VideoView?>(null) }

    LaunchedEffect(uri) {
        val d = withContext(Dispatchers.IO) { VideoTrim.durationMs(context, uri) }
        durationMs = d
        range = 0f..d.toFloat()
    }
    // Превью: зацикленно играем выбранный отрезок.
    LaunchedEffect(videoView, range) {
        val v = videoView ?: return@LaunchedEffect
        v.seekTo(range.start.toInt())
        v.start()
        while (true) {
            kotlinx.coroutines.delay(200)
            if (v.currentPosition >= range.endInclusive.toInt()) v.seekTo(range.start.toInt())
        }
    }

    Dialog(onDismissRequest = { if (!working) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            setVideoURI(uri)
                            setOnPreparedListener { it.setVolume(0f, 0f); it.isLooping = true }
                            videoView = this
                        }
                    },
                    onRelease = { it.stopPlayback() },
                    modifier = Modifier.fillMaxWidth()
                )
                if (working) CircularProgressIndicator()
            }
            if (durationMs > 0) {
                val (s, e) = VideoTrim.clampRange(range.start.toLong(), range.endInclusive.toLong(), durationMs)
                Text(
                    stringResource(R.string.video_trim_range, fmtMs(s), fmtMs(e), fmtMs(e - s)),
                    color = Color.White, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp)
                )
                RangeSlider(
                    value = range,
                    onValueChange = { range = it },
                    valueRange = 0f..durationMs.toFloat(),
                    enabled = !working,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                    )
                )
            }
            if (failed) Text(stringResource(R.string.video_trim_failed), color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss, enabled = !working) {
                    Text(stringResource(R.string.common_cancel), color = Color.White)
                }
                TextButton(
                    enabled = !working && durationMs > 0,
                    onClick = {
                        val (s, e) = VideoTrim.clampRange(range.start.toLong(), range.endInclusive.toLong(), durationMs)
                        if (VideoTrim.isFullRange(s, e, durationMs)) { onDismiss(); return@TextButton }
                        working = true
                        failed = false
                        scope.launch {
                            val out = File(context.cacheDir, "shared/${System.nanoTime()}/trimmed.mp4")
                            val ok = withContext(Dispatchers.IO) { VideoTrim.trim(context, uri, s, e, out) }
                            working = false
                            if (ok) {
                                onTrimmed(
                                    androidx.core.content.FileProvider.getUriForFile(
                                        context, "${context.packageName}.fileprovider", out
                                    )
                                )
                            } else failed = true
                        }
                    }
                ) { Text(stringResource(R.string.video_trim_apply), color = Color.White) }
            }
        }
    }
}
