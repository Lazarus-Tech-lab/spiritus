package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Файл — GIF или анимированный WebP (признак ANIM в VP8X) по сигнатуре (#173). */
internal fun isAnimatedImage(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    val gif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
    if (gif) return true
    val riff = String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP"
    if (!riff) return false
    val head = String(bytes, 12, minOf(bytes.size - 12, 4096), Charsets.ISO_8859_1)
    return head.contains("ANIM")
}

/**
 * Поверх обычной аватарки рисует анимацию, если картинка анимированная (только крупные
 * места вроде профиля, не списки). Сигнатуру проверяем по скачанным байтам; если анимации
 * нет или API < 28 — ничего не рисуется, остаётся статичная аватарка под ним.
 */
@Composable
internal fun AnimatedAvatarOverlay(vm: MainViewModel, absoluteUrl: String, version: String?, size: Dp) {
    val context = LocalContext.current
    val key = absoluteUrl + "?v=" + (version ?: "")
    val file by produceState<File?>(null, key) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "avatar_anim").apply { mkdirs() }
                val name = "a_" + key.hashCode().toUInt().toString(16)
                val f = File(dir, name)
                val notAnimated = File(dir, "$name.static")
                if (notAnimated.exists()) return@runCatching null
                if (!f.exists()) {
                    val bytes = vm.api.downloadBytes(key, false)
                    if (!isAnimatedImage(bytes)) {
                        // Статичную аватарку больше не скачиваем ради проверки (до смены версии).
                        notAnimated.createNewFile()
                        return@runCatching null
                    }
                    f.writeBytes(bytes)
                }
                f
            }.getOrNull()
        }
    }
    val f = file ?: return
    AnimatedSticker(path = f.path, modifier = Modifier.size(size).clip(CircleShape), fallback = {})
}
