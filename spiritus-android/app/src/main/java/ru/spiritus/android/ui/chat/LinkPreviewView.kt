package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.net.Uri
import android.text.TextUtils
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.data.LinkPreviewResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.BitmapCache
import ru.spiritus.android.ui.isOpenableWebUrl
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.linkPreviewImagePath

/** #20: карточка превью ссылки под текстом пузыря: картинка, сайт, заголовок, описание. */
@SuppressLint("ViewConstructor")
class LinkPreviewView(context: Context, private val env: BubbleEnv) : LinearLayout(context) {
    /** #508: радиус карточки; картинка внутри скруглена на радиус минус отступ. */
    var cornerRadius: Float = 6f.dp

    private val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, (cornerRadius - 4f.dp).coerceAtLeast(2f.dp))
            }
        }
        clipToOutline = true
    }
    private val site: TextView = context.textView(null, Type.CaptionBold)
    private val title: TextView = context.textView(null, Type.Tab)
    private val desc: TextView = context.textView(null, Type.Preview)
    private var job: Job? = null
    private var url: String? = null
    private var shownKey: String? = null
    private var curKey: String? = null

    init {
        orientation = VERTICAL
        title.maxLines = 2; title.ellipsize = TextUtils.TruncateAt.END
        desc.maxLines = 3; desc.ellipsize = TextUtils.TruncateAt.END
        site.maxLines = 1; site.ellipsize = TextUtils.TruncateAt.END
        addView(image, LayoutParams(MATCH, 150.dp).apply { bottomMargin = 6.dp })
        addView(site); addView(title); addView(desc)
        setOnClickListener {
            val u = url?.takeIf { isOpenableWebUrl(it) } ?: return@setOnClickListener
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        setOnLongClickListener { env.onLongClick(it); true }
    }

    /** [accent] — цвет полоски и названия сайта, [fg] — основной текст пузыря. */
    fun bind(m: MessageResponse, p: LinkPreviewResponse, accent: Int, fg: Int) {
        url = p.url
        setPadding(10.dp, 6.dp, 10.dp, 8.dp)
        background = roundRect(withAlpha(accent, 0.12f), cornerRadius)
        image.invalidateOutline()
        fun set(tv: TextView, s: String?, color: Int) {
            tv.visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE
            tv.text = s?.trim()
            tv.setTextColor(color)
        }
        set(site, p.siteName, accent)
        set(title, p.title, fg)
        set(desc, p.description, withAlpha(fg, 0.85f))
        val key = if (p.imageUrl.isNullOrBlank()) null else "linkpreview:${m.chatId}:${m.id}:${p.imageUrl}"
        if (key == null) {
            job?.cancel(); shownKey = null; curKey = null
            image.setImageDrawable(null); image.visibility = View.GONE
            return
        }
        image.visibility = View.VISIBLE
        curKey = key
        if (key == shownKey) return
        shownKey = null
        job?.cancel()
        image.setImageDrawable(null)
        BitmapCache.get(key)?.let { image.setImageBitmap(it); shownKey = key; return }
        val vm = env.vmOrNull ?: return
        job = env.scope.launch {
            val bmp = try {
                withContext(Dispatchers.IO) {
                    val bytes = vm.api.downloadBytes(linkPreviewImagePath(m.chatId, m.id))
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    var s = 1
                    while (opts.outWidth / (s * 2) >= 800) s *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (curKey != key) return@launch
            if (bmp != null) {
                BitmapCache.put(key, bmp)
                image.setImageBitmap(bmp)
                shownKey = key
            } else {
                image.visibility = View.GONE
            }
        }
    }

    /** Нет превью: отменить загрузку и сбросить состояние (ViewHolder переиспользуется). */
    fun reset() {
        job?.cancel(); job = null
        curKey = null; shownKey = null; url = null
        image.setImageDrawable(null)
    }
}
