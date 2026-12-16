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

    @Test
    fun monochromeVectorExists() {
        val f = File("src/main/res/drawable/ic_launcher_monochrome.xml")
        assertTrue("ic_launcher_monochrome.xml отсутствует", f.isFile)
        val xml = f.readText()
        assertTrue("нет pathData силуэта", xml.contains("android:pathData"))
    }
}
