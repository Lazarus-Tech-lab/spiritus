package ru.spiritus.android.ui.call

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Outline
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import ru.spiritus.android.call.CallManager
import ru.spiritus.android.call.CallUiState
import ru.spiritus.android.call.VideoTracks
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.call.Corner
import ru.spiritus.android.core.call.PeerCam
import ru.spiritus.android.core.call.PipInsets
import ru.spiritus.android.core.call.SplitSide
import ru.spiritus.android.core.call.splitRects
import ru.spiritus.android.core.call.splitSideForDrop
import ru.spiritus.android.core.call.cornerPosition
import ru.spiritus.android.core.call.nearestCorner
import ru.spiritus.android.ui.kit.dp

/**
 * #469: видео-слой экрана звонка — большой рендерер на весь экран и перетаскиваемая миниатюра, которая
 * прилипает к углам. Треки живут в [CallManager], слой только подписывает рендереры (переживает поворот).
 */
class CallVideoLayer(
    context: Context,
    private val calls: CallManager,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    /** Нижний отступ под панель кнопок (px). */
    private val bottomReserve: Int,
    /** #472: разделение экрана 50/50 доступно только на планшете. */
    private val tablet: Boolean,
    private val onSwap: () -> Unit,
) {
    val big = renderer(context, overlay = false)
    val thumb = renderer(context, overlay = true)

    private var boundBig: VideoTrack? = null
    private var boundThumb: VideoTrack? = null
    private var corner = Corner.BOTTOM_RIGHT
    private var split = SplitSide.NONE
    private var dragging = false
    private var thumbVisible = false
    private val thumbW = 108.dp
    private val thumbH = 144.dp
    private val margin = 12.dp

    /** Большое видео показывается (иначе — аватар). */
    var bigShown = false
        private set

    private val unregister = calls.registerVideoDetach { rebind(null, null) }

    init {
        thumb.layoutParams = FrameLayout.LayoutParams(thumbW, thumbH, android.view.Gravity.TOP or android.view.Gravity.LEFT)
        thumb.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, 12.dp.toFloat()) }
        }
        thumb.clipToOutline = true
        thumb.visibility = View.GONE
        big.visibility = View.GONE
        enableDrag()
        scope.launch {
            corner = Corner.parse(settings.callThumbCorner.first())
            if (tablet) split = SplitSide.parse(settings.callSplitSide.first())
            snap(animate = false)
        }
    }

    private fun renderer(context: Context, overlay: Boolean) = SurfaceViewRenderer(context).apply {
        init(calls.egl.eglBaseContext, null)
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        setEnableHardwareScaler(true)
        if (overlay) setZOrderMediaOverlay(true)
    }

    /** Применить состояние: кто в большом окне, кто в миниатюре, зеркало фронтальной камеры. */
    fun bind(t: VideoTracks, st: CallUiState, pip: Boolean) {
        val localShown = st.camOn && !st.camPaused
        val peerShown = st.peerCam == PeerCam.ON
        val localBig = st.localBig && localShown && !pip
        val bigTrack: VideoTrack?
        val thumbTrack: VideoTrack?
        if (localBig) {
            bigTrack = t.local
            thumbTrack = if (peerShown) t.remote else null
        } else {
            bigTrack = if (peerShown) t.remote else null
            thumbTrack = if (localShown && !pip) t.local else null
        }
        rebind(bigTrack, thumbTrack)
        bigShown = bigTrack != null
        big.visibility = if (bigShown) View.VISIBLE else View.GONE
        thumbVisible = thumbTrack != null
        thumb.visibility = if (thumbVisible) View.VISIBLE else View.GONE
        big.setMirror(localBig && st.frontCam)
        thumb.setMirror(!localBig && st.frontCam)
        if (thumbVisible) thumb.post { snap(animate = false) }
    }

    private fun rebind(newBig: VideoTrack?, newThumb: VideoTrack?) {
        if (newBig !== boundBig) {
            boundBig?.let { runCatching { it.removeSink(big) } }
            newBig?.let { runCatching { it.addSink(big) } }
            boundBig = newBig
        }
        if (newThumb !== boundThumb) {
            boundThumb?.let { runCatching { it.removeSink(thumb) } }
            newThumb?.let { runCatching { it.addSink(thumb) } }
            boundThumb = newThumb
        }
    }

    fun release() {
        unregister()
        rebind(null, null)
        runCatching { big.release() }
        runCatching { thumb.release() }
    }

    private fun insets(): PipInsets {
        val bars = ViewCompat.getRootWindowInsets(thumb)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.tappableElement() or WindowInsetsCompat.Type.displayCutout())
        return PipInsets(bars?.left ?: 0, bars?.top ?: 0, bars?.right ?: 0, (bars?.bottom ?: 0) + bottomReserve)
    }

    private fun snap(animate: Boolean) {
        val parent = thumb.parent as? View ?: return
        if (parent.width == 0) return
        val rects = if (tablet && thumbVisible && bigShown) splitRects(split, parent.width, parent.height, insets().bottom) else null
        if (rects != null) {
            // #472: 50/50 — миниатюра занимает свою половину, большое видео — вторую.
            setBox(thumb, rects.thumb.width, rects.thumb.height)
            setBox(big, rects.big.width, rects.big.height)
            big.translationX = rects.big.left.toFloat(); big.translationY = rects.big.top.toFloat()
            move(rects.thumb.left.toFloat(), rects.thumb.top.toFloat(), animate)
            return
        }
        setBox(thumb, thumbW, thumbH)
        setBox(big, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        big.translationX = 0f; big.translationY = 0f
        val p = cornerPosition(corner, parent.width, parent.height, thumbW, thumbH, insets(), margin)
        move(p.x.toFloat(), p.y.toFloat(), animate)
    }

    private fun move(x: Float, y: Float, animate: Boolean) {
        if (animate) thumb.animate().translationX(x).translationY(y).setDuration(160).start()
        else { thumb.animate().cancel(); thumb.translationX = x; thumb.translationY = y }
    }

    private fun setBox(v: View, w: Int, h: Int) {
        val lp = v.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.width == w && lp.height == h) return
        lp.width = w; lp.height = h
        v.layoutParams = lp
    }

    /** Нужно вызывать при изменении размера родителя (поворот, insets). */
    fun relayout() { if (!dragging) thumb.post { snap(animate = false) } }

    @SuppressLint("ClickableViewAccessibility")
    private fun enableDrag() {
        val slop = ViewConfiguration.get(thumb.context).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startTx = 0f; var startTy = 0f; var moved = false
        thumb.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startTx = v.translationX; startTy = v.translationY
                    moved = false; dragging = true; v.animate().cancel()
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (!moved && (dx * dx + dy * dy) > slop * slop) moved = true
                    if (moved) { v.translationX = startTx + dx; v.translationY = startTy + dy }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    val parent = v.parent as? View
                    if (moved && parent != null) {
                        val cx = v.translationX + v.width / 2f
                        val cy = v.translationY + v.height / 2f
                        val newSplit = splitSideForDrop(cx, cy, parent.width.toFloat(), parent.height.toFloat(), tablet, thumbW / 4f)
                        if (newSplit == SplitSide.NONE) {
                            // Возврат из разделения: угол — по месту отпускания (центр прежней половины).
                            corner = nearestCorner(cx, cy, parent.width.toFloat(), parent.height.toFloat())
                            scope.launch { settings.setCallThumbCorner(corner.name) }
                        }
                        if (newSplit != split) { split = newSplit; scope.launch { settings.setCallSplitSide(newSplit.name) } }
                        snap(animate = true)
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        snap(animate = true)
                        v.performClick()
                        onSwap()
                    }
                }
            }
            true
        }
    }
}
