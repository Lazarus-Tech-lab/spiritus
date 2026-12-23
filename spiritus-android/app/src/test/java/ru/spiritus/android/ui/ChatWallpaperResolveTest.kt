package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.core.ChatBackgroundSpec
import ru.spiritus.android.data.ChatResponse

/** #405: свой фон чата → фон от администратора (если не отключён) → свой общий. */
class ChatWallpaperResolveTest {
    private val own = ChatBackgroundSpec(color = "#FF000001")
    private val general = ChatBackgroundSpec(color = "#FF000002")
    private val admin = ChatBackgroundSpec(color = "#FF000003")
    private fun chat(hidden: Boolean = false, wallpaper: ChatBackgroundSpec? = admin) =
        ChatResponse(id = "c", type = "CHANNEL", wallpaper = wallpaper?.toJson(), wallpaperHidden = hidden)

    @Test
    fun order() {
        assertEquals(own, resolveBackground(mapOf("c" to own, null to general), "c", chat()))
        assertEquals(admin, resolveBackground(mapOf(null to general), "c", chat()))
        assertEquals(general, resolveBackground(mapOf(null to general), "c", chat(hidden = true)))
        assertEquals(general, resolveBackground(mapOf(null to general), "c", chat(wallpaper = null)))
        assertEquals(general, resolveBackground(mapOf(null to general), "c", null)) // сведения о чате ещё не пришли
        assertNull(resolveBackground(emptyMap(), "c", chat(hidden = true)))
    }
}
