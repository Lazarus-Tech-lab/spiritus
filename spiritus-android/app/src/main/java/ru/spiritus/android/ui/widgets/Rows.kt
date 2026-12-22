package ru.spiritus.android.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.UserResponse
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.frame
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.themed
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight

/** Строка человека или чата: аватар, имя 16/600, подпись 14 muted, место справа. */
@SuppressLint("ViewConstructor")
class PersonRow(context: Context, avatarDp: Int = 48, heightDp: Int = 68) : LinearLayout(context) {
    val avatar = AvatarView(context, avatarDp.dp)
    lateinit var name: TextView
    lateinit var sub: TextView
    lateinit var trailing: FrameLayout

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = heightDp.dp
        setPadding(20.dp, 4.dp, 12.dp, 4.dp)
        clipChildren = false
        add(avatar, avatarDp.dp, avatarDp.dp)
        vbox(0, WRAP) {
            weight = 1f
            margins(start = 14.dp, end = 8.dp)
            name = text(null, Type.RowTitle, MATCH) { singleLine() }
            sub = text(null, Type.Preview, MATCH) { singleLine(); color { it.muted }; margins(top = 3.dp) }
        }
        trailing = frame(WRAP, WRAP)
        themed { p -> background = rippleBg(null, 0f, p.ripple) }
    }

    fun setSub(s: CharSequence?) { sub.text = s; sub.visible = !s.isNullOrBlank() }

    fun bind(u: UserResponse, vm: MainViewModel, scope: CoroutineScope, subtitle: CharSequence? = "@${u.username}") {
        name.text = u.displayName
        setSub(subtitle)
        avatar.set(u.displayName, u.id, Images.versioned(u.avatarUrl?.let { vm.api.absoluteUrl(it) }, u.updatedAt), scope)
        avatar.setOnline(u.online)
    }

    fun bind(p: ParticipantResponse, vm: MainViewModel, scope: CoroutineScope, subtitle: CharSequence?) {
        name.text = p.displayName
        setSub(subtitle)
        avatar.set(p.displayName, p.userId, Images.versioned(p.avatarUrl?.let { vm.api.absoluteUrl(it) }, p.updatedAt), scope)
        avatar.setOnline(p.online)
    }

    /** Аватарка как в списке чатов: у личного — фото собеседника, у группы/канала — фото чата (#82). */
    fun bind(c: ChatResponse, vm: MainViewModel, scope: CoroutineScope, subtitle: CharSequence? = null) {
        val selfId = vm.selfUser.value?.id
        val title = c.titleFor(context, selfId)
        name.text = title
        setSub(subtitle)
        avatar.setOnline(false)
        if (c.type == "SELF") { avatar.setIcon(R.drawable.ic_bookmark, SAVED_AVATAR_COLOR); return }
        val other = c.otherParticipant(selfId)
        val personal = c.type == "DIRECT" || c.type == "SECRET"
        val url = if (personal) other?.avatarUrl else c.avatarUrl
        val version = if (personal) other?.updatedAt else c.updatedAt
        avatar.set(title, if (personal) other?.userId ?: c.id else c.id, Images.versioned(url?.let { vm.api.absoluteUrl(it) }, version), scope)
    }
}

/** Название чата для показа («Избранное» — локализованное). */
fun ChatResponse.titleFor(context: Context, selfId: String?): String =
    if (type == "SELF") context.getString(R.string.chat_saved_messages) else displayTitle(selfId).ifBlank { "?" }

/**
 * Адаптер списка из одинаковых строк: [create] строит View один раз, [bind] заполняет его
 * элементом. Нажатия берут элемент из [itemOf] — слушатели ставятся в [create].
 */
class RowsAdapter<T : Any, V : View>(
    private val key: (T) -> Any,
    private val create: (parent: ViewGroup, item: () -> T?) -> V,
    private val bind: (V, T) -> Unit,
) : RecyclerView.Adapter<RowsAdapter.Holder<V>>() {
    class Holder<V : View>(val v: V) : RecyclerView.ViewHolder(v)

    var items: List<T> = emptyList()
        set(value) {
            val old = field
            field = value
            DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = value.size
                override fun areItemsTheSame(a: Int, b: Int) = key(old[a]) == key(value[b])
                override fun areContentsTheSame(a: Int, b: Int) = old[a] == value[b]
            }, old.size < 500 && value.size < 500).dispatchUpdatesTo(this)
        }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder<V> {
        var holder: Holder<V>? = null
        val v = create(parent) { holder?.bindingAdapterPosition?.let { items.getOrNull(it) } }
        if (v.layoutParams == null) v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
        return Holder(v).also { holder = it }
    }

    override fun onBindViewHolder(holder: Holder<V>, position: Int) {
        bind(holder.v, items[position])
    }

    /** Перерисовать всё (сменилось внешнее состояние — выбор, прогресс). */
    @SuppressLint("NotifyDataSetChanged")
    fun refresh() = notifyDataSetChanged()
}

/** Вертикальный список; [onEnd] — подгрузка при подходе к концу. */
fun Context.list(adapter: RecyclerView.Adapter<*>, onEnd: (() -> Unit)? = null): RecyclerView = RecyclerView(this).apply {
    layoutManager = LinearLayoutManager(context)
    itemAnimator = null
    this.adapter = adapter
    clipToPadding = false
    if (onEnd != null) addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            val last = (rv.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
            if (dy >= 0 && last >= (rv.adapter?.itemCount ?: 0) - 6) rv.post(onEnd)
        }
    })
}
