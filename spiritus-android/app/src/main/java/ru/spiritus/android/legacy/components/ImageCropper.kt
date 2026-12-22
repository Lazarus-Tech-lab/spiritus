package ru.spiritus.android.legacy.components

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.spiritus.android.R
import kotlin.math.max

/**
 * Minimal square cropper for avatars: pinch to zoom, drag to position,
 * the visible square is cropped to a new Bitmap on confirm.
 */
@Composable
fun CropSquareDialog(
    source: Bitmap,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit
) {
    var framePx by remember { mutableIntStateOf(0) }
    var rotationDeg by remember(source) { mutableIntStateOf(0) }
    val working = remember(source, rotationDeg) {
        if (rotationDeg == 0) source else {
            val matrix = android.graphics.Matrix().apply { postRotate(rotationDeg.toFloat()) }
            runCatching { Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true) }
                .getOrDefault(source)
        }
    }
    var scale by remember(working) { mutableFloatStateOf(1f) }
    var tx by remember(working) { mutableFloatStateOf(0f) }
    var ty by remember(working) { mutableFloatStateOf(0f) }
    var initialized by remember(working) { mutableStateOf(false) }

    fun coverScale(frame: Int): Float =
        max(frame.toFloat() / working.width, frame.toFloat() / working.height)

    fun clamp(frame: Int) {
        if (frame <= 0) return
        val min = coverScale(frame)
        if (scale < min) scale = min
        val dispW = working.width * scale
        val dispH = working.height * scale
        // Float rounding can leave disp slightly below frame (e.g. by ~6e-5),
        // making frame-disp positive and the coerceIn range empty -> crash.
        // Clamp the lower bound to 0 so the range is always valid.
        tx = tx.coerceIn((frame - dispW).coerceAtMost(0f), 0f)
        ty = ty.coerceIn((frame - dispH).coerceAtMost(0f), 0f)
    }

    LaunchedEffect(framePx, working) {
        if (framePx > 0 && !initialized) {
            scale = coverScale(framePx)
            tx = -(working.width * scale - framePx) / 2f
            ty = -(working.height * scale - framePx) / 2f
            clamp(framePx)
            initialized = true
        }
    }

    fun croppedBitmap(): Bitmap {
        val frame = framePx.toFloat()
        if (frame <= 0f || scale <= 0f) return source
        val size = (frame / scale).toInt().coerceIn(1, minOf(working.width, working.height))
        val left = (-tx / scale).toInt().coerceIn(0, working.width - size)
        val top = (-ty / scale).toInt().coerceIn(0, working.height - size)
        return Bitmap.createBitmap(working, left, top, size, size)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel), tint = Color.White)
                    }
                    Text(
                        stringResource(R.string.profile_change_avatar),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(start = 8.dp)
                    )
                    IconButton(
                        onClick = { onConfirm(croppedBitmap()) },
                        enabled = initialized
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.common_save), tint = Color.White)
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .padding(horizontal = 16.dp)
                            .onSizeChanged { framePx = it.width }
                            .border(2.dp, Color.White)
                            .pointerInput(working, framePx) {
                                if (framePx <= 0) return@pointerInput
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale *= zoom
                                    tx += pan.x
                                    ty += pan.y
                                    clamp(framePx)
                                }
                            }
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            // frame is square: use width == height
                            val frame = size.width
                            if (initialized && scale > 0f) {
                                withTransform({
                                    translate(tx, ty)
                                    scale(scale, scale, pivot = Offset.Zero)
                                }) {
                                    drawImage(working.asImageBitmap())
                                }
                                @Suppress("UNUSED_EXPRESSION") frame
                            }
                        }
                        // corner guides
                        Box(Modifier.size(24.dp).align(Alignment.TopStart))
                        Box(Modifier.size(24.dp).align(Alignment.TopEnd))
                        Box(Modifier.size(24.dp).align(Alignment.BottomStart))
                        Box(Modifier.size(24.dp).align(Alignment.BottomEnd))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                ) {
                    androidx.compose.material3.TextButton(onClick = {
                        rotationDeg = (rotationDeg + 90) % 360
                    }) {
                        Text(stringResource(R.string.profile_rotate), color = Color.White)
                    }
                    androidx.compose.material3.TextButton(onClick = {
                        rotationDeg = 0
                        if (framePx > 0) {
                            scale = coverScale(framePx)
                            tx = -(working.width * scale - framePx) / 2f
                            ty = -(working.height * scale - framePx) / 2f
                            clamp(framePx)
                        }
                    }) {
                        Text(stringResource(R.string.profile_reset), color = Color.White)
                    }
                }
                Spacer(Modifier.size(16.dp))
            }
        }
    }
}
