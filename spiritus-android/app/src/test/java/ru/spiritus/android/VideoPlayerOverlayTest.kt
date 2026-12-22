package ru.spiritus.android

import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.ui.chat.VideoPlayerOverlay

/** #265: полноэкранный плеер собирается без падения (файла нет — просто не играет). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class VideoPlayerOverlayTest {
    @Test fun builds() {
        val overlay = VideoPlayerOverlay(RuntimeEnvironment.getApplication(), CoroutineScope(Dispatchers.Unconfined), "/nonexistent.mp4")
        val v: View = overlay.view
        v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 1920)
        assertNotNull(v)
    }
}
