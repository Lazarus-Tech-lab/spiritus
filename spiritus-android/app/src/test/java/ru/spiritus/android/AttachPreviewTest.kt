package ru.spiritus.android

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.ui.chat.AttachPreview
import ru.spiritus.android.ui.chat.EditMode

/** #589: окно вложений собирается; тап по инструменту под картинкой отдаёт нужный режим редактора. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class AttachPreviewTest {
    private fun find(v: View, desc: String): View? {
        if (desc == v.contentDescription?.toString()) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), desc)?.let { return it }
        return null
    }

    @Test fun toolsOpenEditorInMode() {
        val app = RuntimeEnvironment.getApplication()
        val modes = ArrayList<EditMode>()
        val overlay = AttachPreview(app, CoroutineScope(Dispatchers.Unconfined), listOf(Uri.parse("content://x/1")), "",
            onEditPhoto = { _, m, _ -> modes += m }, onSend = {})
        val v = overlay.view
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 1920)
        assertNotNull(v)
        for ((res, _) in listOf(R.string.photo_edit_crop to EditMode.CROP, R.string.photo_edit_draw to EditMode.DRAW, R.string.photo_edit_text to EditMode.TEXT)) {
            find(v, app.getString(res))!!.performClick()
        }
        assertEquals(listOf(EditMode.CROP, EditMode.DRAW, EditMode.TEXT), modes)
    }
}
