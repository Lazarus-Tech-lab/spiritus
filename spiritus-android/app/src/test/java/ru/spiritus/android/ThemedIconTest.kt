package ru.spiritus.android

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #50: тематическая иконка Android 13+ требует <monochrome> в adaptive-icon.
 * #395: два варианта иконки; у каждого монохром — силуэт ТОГО ЖЕ варианта (обычная и Monet не расходятся).
 */
class ThemedIconTest {
    /** вариант (суффикс ресурсов) → его adaptive-icon. */
    private val variants = mapOf(
        "" to listOf("ic_launcher.xml", "ic_launcher_round.xml"),
        "_minimal" to listOf("ic_launcher_minimal.xml", "ic_launcher_minimal_round.xml"),
    )

    @Test
    fun adaptiveIconsUseOwnVariantLayers() {
        for ((suffix, files) in variants) for (name in files) {
            val f = File("src/main/res/mipmap-anydpi-v26/$name")
            assertTrue("$name отсутствует", f.isFile)
            val xml = f.readText()
            assertTrue("$name: нет <monochrome>", xml.contains("<monochrome"))
            assertTrue("$name: monochrome не из своего варианта", xml.contains("@drawable/ic_launcher${suffix}_monochrome\""))
            assertTrue("$name: foreground не из своего варианта", xml.contains("@drawable/ic_launcher${suffix}_foreground\""))
            assertTrue("$name: фон не из своего варианта", xml.contains("@color/ic_launcher${suffix}_background\""))
        }
    }

    /** Силуэт — PNG на каждую плотность (#338): прозрачные глаза и рот на одноцветном теле; значок уведомлений — минималистичный. */
    @Test
    fun monochromeLayersExist() {
        for (d in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            for (suffix in variants.keys) {
                assertTrue("нет ic_launcher${suffix}_monochrome.png для $d", File("src/main/res/drawable-$d/ic_launcher${suffix}_monochrome.png").isFile)
            }
            assertTrue("нет ic_stat_note.png для $d", File("src/main/res/drawable-$d/ic_stat_note.png").isFile)
        }
        for (suffix in variants.keys) {
            assertTrue("нет ic_launcher${suffix}_foreground.xml", File("src/main/res/drawable/ic_launcher${suffix}_foreground.xml").isFile)
        }
    }

    /** #395: в лаунчер ведут только алиасы, ровно один включён по умолчанию; у MainActivity своего LAUNCHER нет. */
    @Test
    fun launcherAliases() {
        val m = File("src/main/AndroidManifest.xml").readText()
        val main = m.substringAfter("android:name=\".MainActivity\"").substringBefore("</activity>")
        assertTrue("у MainActivity остался LAUNCHER", !main.contains("android.intent.category.LAUNCHER"))
        val std = m.substringAfter("android:name=\".LauncherStandard\"").substringBefore("</activity-alias>")
        val min = m.substringAfter("android:name=\".LauncherMinimal\"").substringBefore("</activity-alias>")
        assertTrue(std.contains("android:enabled=\"true\"") && std.contains("@mipmap/ic_launcher\"") && std.contains("category.LAUNCHER"))
        assertTrue(min.contains("android:enabled=\"false\"") && min.contains("@mipmap/ic_launcher_minimal\"") && min.contains("category.LAUNCHER"))
    }
}
