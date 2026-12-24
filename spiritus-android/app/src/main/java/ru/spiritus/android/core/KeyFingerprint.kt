package ru.spiritus.android.core

import java.security.MessageDigest

/**
 * #29: отпечаток общего ключа секретного чата для сверки «вживую».
 * Считается от обоих публичных ключей, отсортированных лексикографически,
 * поэтому у собеседников выходит одно и то же.
 */
object KeyFingerprint {
    /** 64 различимых эмодзи (6 бит на символ). */
    val EMOJI: List<String> = listOf(
        "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔",
        "🐧", "🐦", "🦆", "🦉", "🐺", "🐴", "🦄", "🐝", "🐛", "🦋", "🐌", "🐞", "🐢", "🐍", "🐙", "🦀",
        "🐠", "🐬", "🐳", "🦈", "🌵", "🌲", "🌴", "🍀", "🍄", "🌹", "🌻", "🌙", "⭐", "🔥", "🌈", "⚡",
        "🍎", "🍌", "🍇", "🍓", "🍒", "🍋", "🥕", "🌽", "🍕", "🍩", "🎈", "🎁", "🔑", "🔔", "⚓", "🚀"
    )

    const val EMOJI_COUNT = 12

    data class Result(val emoji: List<String>, val hex: String)

    private fun digest(a: ByteArray, b: ByteArray): ByteArray {
        val (first, second) = if (compare(a, b) <= 0) a to b else b to a
        return MessageDigest.getInstance("SHA-256").run {
            update(first); update(second); digest()
        }
    }

    private fun compare(a: ByteArray, b: ByteArray): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val d = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return a.size - b.size
    }

    fun compute(pubA: ByteArray, pubB: ByteArray): Result {
        val d = digest(pubA, pubB)
        val emoji = (0 until EMOJI_COUNT).map { i ->
            // 6 бит подряд: бит-позиция i*6
            val bit = i * 6
            val idx = ((d[bit / 8].toInt() and 0xff) shl 8 or (d[bit / 8 + 1].toInt() and 0xff))
                .shr(16 - 6 - bit % 8) and 0x3f
            EMOJI[idx]
        }
        val hex = d.take(16).joinToString("") { "%02x".format(it) }
            .chunked(4).joinToString(" ")
        return Result(emoji, hex)
    }
}
