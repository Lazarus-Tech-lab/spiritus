package ru.spiritus.android

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #50: тематическая иконка Android 13+ требует <monochrome> в adaptive-icon. */
class ThemedIconTest {
    @Test
    fun adaptiveIconsHaveMonochromeLayer() {
        for (name in listOf("ic_launcher.xml", "ic_launcher_round.xml")) {
            val f = File("src/main/res/mipmap-anydpi-v26/$name")
            assertTrue("$name отсутствует", f.isFile)
            val xml = f.readText()
            assertTrue("$name: нет <monochrome>", xml.contains("<monochrome"))
            assertTrue("$name: monochrome не ссылается на ic_launcher_monochrome",
                xml.contains("@drawable/ic_launcher_monochrome"))
        }
    }

    /** Силуэт — вектор или (#338) PNG на каждую плотность: прозрачные глаза и рот на одноцветном теле. */
    @Test
    fun monochromeLayerExists() {
        val vector = File("src/main/res/drawable/ic_launcher_monochrome.xml")
        if (vector.isFile) {
            assertTrue("нет pathData силуэта", vector.readText().contains("android:pathData"))
            return
        }
        for (d in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            assertTrue("нет ic_launcher_monochrome.png для $d", File("src/main/res/drawable-$d/ic_launcher_monochrome.png").isFile)
            assertTrue("нет ic_stat_note.png для $d", File("src/main/res/drawable-$d/ic_stat_note.png").isFile)
        }
    }
}
