package ru.spiritus.android.ui.snapshots

import android.app.Application
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.R
import ru.spiritus.android.ui.chats.ChatListMode
import ru.spiritus.android.ui.chats.ChatRow
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.menuRow
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.SAVED_AVATAR_COLOR
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.settingsRow
import ru.spiritus.android.ui.widgets.switchRow

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class KitSnapshotTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun enabled() = Snapshots.requireEnabled()

    private fun rows(dark: Boolean): LinearLayout {
        Snapshots.theme(dark)
        return ctx.vbox {
            bg { it.bg }
            addView(row("Избранное", "Ссылка на сборку", "12:48", 0, saved = true))
            addView(row("Анна Котова", "Посмотрела макеты, всё ок", "12:41", 2))
            addView(row("Команда Spiritus", "Игорь: релиз вечером", "12:05", 7))
            addView(row("Игорь Лебедев", "печатает…", "10:12", 0))
            addView(row("Очень длинное имя чата, которое не помещается в строку", "И превью тоже очень длинное, оно должно обрезаться", "вчера", 128))
        }
    }

    private fun row(title: String, preview: String, time: String, unread: Int, saved: Boolean = false) = ChatRow(ctx).apply {
        setMode(ChatListMode.PHONE)
        bindBackground(saved, false)
        this.title.text = title
        this.preview.text = preview
        this.time.text = time
        if (saved) avatar.setIcon(R.drawable.ic_bookmark, SAVED_AVATAR_COLOR)
        else avatar.set(title, title, null, kotlinx.coroutines.MainScope())
        badge.visibility = if (unread > 0) android.view.View.VISIBLE else android.view.View.GONE
        badge.text = unread.toString()
        badge.background = ru.spiritus.android.ui.kit.roundRect(ru.spiritus.android.ui.kit.Theme.palette.accent, 11f.dp)
        badge.setTextColor(ru.spiritus.android.ui.kit.Theme.palette.onAccent)
        channelIcon.visibility = android.view.View.GONE
        mutedIcon.visibility = android.view.View.GONE
        ticks.visibility = android.view.View.GONE
        pinIcon.visibility = android.view.View.GONE
    }

    /** #45: канал и под ним — соединённая линией строка «Комментарии канала». */
    @Test fun channelWithComments() {
        Snapshots.requireEnabled()
        Snapshots.theme(false)
        val p = ru.spiritus.android.ui.kit.Theme.palette
        val line = ru.spiritus.android.ui.kit.blend(p.line, p.muted, 0.5f)
        val col = ctx.vbox {
            bg { it.bg }
            addView(row("Новости проекта", "Вышла версия 1.25", "21:40", 0).apply { tree = ChatRow.Tree.PARENT; treeColor = line })
            addView(row("Комментарии канала", "Анна: отличные новости!", "21:52", 3).apply {
                tree = ChatRow.Tree.CHILD; treeColor = line
                avatar.cornerRadius = 14f.dp
                avatar.setIcon(R.drawable.ic_comment, 0xFF6B4A9E.toInt())
            })
            addView(row("Алиса", "До завтра!", "20:10", 0))
        }
        Snapshots.save("channel_with_comments", col, 390)
    }

    @Test fun chatRowsLight() = Snapshots.save("chat_rows_light", rows(false), 390)
    @Test fun chatRowsDark() = Snapshots.save("chat_rows_dark", rows(true), 390)

    @Test fun settings() {
        Snapshots.theme(false)
        val col = ctx.vbox {
            bg { it.surf }
            setPadding(12.dp, 12.dp, 12.dp, 12.dp)
            settingsGroup("Общение") {
                settingsRow("Уведомления") {}
                settingsRow("Папки чатов") {}
                settingsRow("Пригласить друзей") {}
            }
            settingsGroup("Внешний вид") {
                settingsRow("Оформление", "Spiritus · Как в системе") {}
                switchRow("Прокрутка вниз при клавиатуре", checked = true) {}
            }
        }
        Snapshots.save("settings_light", col, 390, background = ru.spiritus.android.ui.kit.Theme.palette.surf)
    }

    @Test fun menu() {
        Snapshots.theme(false)
        val col = ctx.vbox {
            bg { it.bg }
            listOf(MenuItem("Профиль", R.drawable.ic_person) {}, MenuItem("Закрепить чат", R.drawable.ic_pin) {},
                MenuItem("Выключить уведомления", R.drawable.ic_bell_off) {}, MenuItem("Удалить чат", R.drawable.ic_trash, danger = true) {})
                .forEach { addView(menuRow(ctx, it, 52.dp, 22.dp, Type.Body) {}) }
        }
        Snapshots.save("sheet_menu", col, 390)
    }
}
