package ru.spiritus.android.core.call

import ru.spiritus.android.core.KeyFingerprint
import java.security.MessageDigest

/**
 * #470: эмодзи защиты звонка. Считаются от DTLS-отпечатков (`a=fingerprint`) обеих сторон,
 * взятых из локального и удалённого SDP; в каноническом порядке (сортировка), поэтому
 * у собеседников совпадают — при P2P и через TURN. Подмена DTLS-сертификата посредником
 * даст другие эмодзи.
 */
object CallSecurity {
    const val COUNT = 4

    /** Отпечаток DTLS из SDP (`a=fingerprint:sha-256 AA:BB:…`), в нижнем регистре; null — нет. */
    fun fingerprintOf(sdp: String): String? =
        sdp.lineSequence().map { it.trim() }
            .firstOrNull { it.startsWith("a=fingerprint:") }
            ?.removePrefix("a=fingerprint:")?.trim()?.lowercase()

    /** Эмодзи по двум отпечаткам; симметрична: (A,B) == (B,A). */
    fun emoji(fpA: String, fpB: String): List<String> {
        val (first, second) = if (fpA <= fpB) fpA to fpB else fpB to fpA
        val d = MessageDigest.getInstance("SHA-256").run {
            update(first.toByteArray()); update(0); update(second.toByteArray()); digest()
        }
        return (0 until COUNT).map { KeyFingerprint.EMOJI[(d[it].toInt() and 0xff) % KeyFingerprint.EMOJI.size] }
    }

    fun emojiFromSdp(localSdp: String?, remoteSdp: String?): List<String> {
        val a = localSdp?.let(::fingerprintOf) ?: return emptyList()
        val b = remoteSdp?.let(::fingerprintOf) ?: return emptyList()
        return emoji(a, b)
    }
}
