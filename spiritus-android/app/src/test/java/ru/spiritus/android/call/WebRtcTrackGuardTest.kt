package ru.spiritus.android.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #604: `PeerConnection.getTransceivers()/getReceivers()/getSenders()` в libwebrtc делают `dispose()` обёрткам,
 * выданным прошлым вызовом, вместе с их треками — у `VideoTrack` снимаются sink'и, и видео собеседника гаснет.
 * Удалённые треки берутся из `onTrack`; эти геттеры в коде звонков вызывать нельзя.
 */
class WebRtcTrackGuardTest {
    private val dir = File("src/main/java/ru/spiritus/android/call")

    @Test fun noTransceiverGettersInCallCode() {
        assertTrue("нет каталога ${dir.absolutePath}", dir.isDirectory)
        val bad = Regex("""\.(transceivers|receivers|senders)\b|\.get(Transceivers|Receivers|Senders)\(""")
        dir.walk().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                val code = line.substringBefore("//").trimStart()
                if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                assertFalse("${f.name}:${i + 1}: $line", bad.containsMatchIn(code))
            }
        }
    }

    @Test fun remoteTracksComeFromOnTrack() {
        val src = File(dir, "WebRtcSession.kt").readText()
        assertTrue(src.contains("override fun onTrack(transceiver: RtpTransceiver)"))
    }
}
