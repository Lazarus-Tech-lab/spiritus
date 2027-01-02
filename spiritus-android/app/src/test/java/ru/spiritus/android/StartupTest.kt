package ru.spiritus.android

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.ui.Dest
import java.time.Duration

/**
 * #271: запуск приложения целиком в JVM — сборка и юнит-тесты по отдельным экранам не ловят
 * падения View при создании главного экрана. Сервер недоступен (запросы падают сразу),
 * UI обязан это пережить. Неперехваченное исключение главного потока проваливает тест.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = StartupTestApp::class)
class StartupTest {
    private var crash: Throwable? = null

    private fun countLists(v: View): Int = (if (v is RecyclerView) 1 else 0) +
        ((v as? ViewGroup)?.let { g -> (0 until g.childCount).sumOf { countLists(g.getChildAt(it)) } } ?: 0)

    private fun launch(qualifiers: String? = null, expectMain: Boolean = false) {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        ShadowLog.stream = System.out
        val previous = Thread.currentThread().uncaughtExceptionHandler
        Thread.currentThread().uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> if (crash == null) crash = e }
        try {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            var lists = 0
            val until = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < until && crash == null) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
                Thread.sleep(30)
                lists = countLists(controller.get().window.decorView)
            }
            crash?.let { throw AssertionError("падение при запуске", it) }
            if (expectMain) assertTrue("главный экран не построен", lists > 0)
            if (expectMain && !System.getProperty("snapshots").isNullOrBlank()) {
                // #292: разделы планшета — без списка чатов.
                val app = MainActivity::class.java.getDeclaredField("app").apply { isAccessible = true }.get(controller.get())
                val shell = app.javaClass.getDeclaredField("shell").apply { isAccessible = true }.get(app) as ru.spiritus.android.ui.Shell
                for ((tab, name) in listOf(1 to "profile", 2 to "settings")) {
                    shell.home?.section = tab
                    repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
                    val root = controller.get().window.decorView
                    val bmp = android.graphics.Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                    root.draw(android.graphics.Canvas(bmp))
                    val dir = java.io.File(System.getProperty("snapshotsDir") ?: "build/snapshots").apply { mkdirs() }
                    java.io.File(dir, "${if (qualifiers != null) "tablet" else "phone"}_$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                }
                shell.home?.section = 0
            }
            if (expectMain && !System.getProperty("snapshots").isNullOrBlank()) {
                val root = controller.get().window.decorView
                val bmp = android.graphics.Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                root.draw(android.graphics.Canvas(bmp))
                val dir = java.io.File(System.getProperty("snapshotsDir") ?: "build/snapshots").apply { mkdirs() }
                java.io.File(dir, "startup_${qualifiers?.substringBefore('-') ?: "phone"}.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            controller.pause().stop().destroy()
        } finally {
            Thread.currentThread().uncaughtExceptionHandler = previous
        }
    }

    private fun loggedIn() {
        val app = RuntimeEnvironment.getApplication() as SpiritusApp
        val server = ServerConfig("s1", "https://127.0.0.1:1", "https://127.0.0.1:1")
        // #492: вход = аккаунт (server, user) + токен по паре ключей.
        val accId = ru.spiritus.android.core.AccountConfig.idOf(server.id, "u1")
        runBlocking {
            app.container.settings.upsertServer(server)
            app.container.settings.setCurrentServer(server.id)
            app.container.accounts.upsertBy(server.id, "u1", "User One", "user1", touch = false)
            app.container.accounts.setActive(accId)
        }
        app.container.sessions.saveAccessToken(server.id, "token", accId)
    }

    @Test fun freshInstall() = launch()

    @Test fun loggedInPhone() { loggedIn(); launch(expectMain = true) }

    @Test fun loggedInTablet() { loggedIn(); launch("sw800dp-w1280dp-h800dp-land", expectMain = true) }

    /** Все экраны поверх главного: ни один не должен падать при создании (сеть недоступна). */
    private val allDests = listOf(
        Dest.Chat("c1"), Dest.Chat("c1", "m1"), Dest.Chat("c1", null, "t1"), Dest.Topics("c1"), Dest.SharePicker, Dest.ChatInfo("c1"), Dest.Comments("c1", "p1", "пост"),
        Dest.ChannelComments("c1"), Dest.UserProfile("u1"), Dest.NewChat, Dest.Contacts, Dest.CreateGroup, Dest.CreateChannel,
        Dest.NowPlayingApps, Dest.Folders, Dest.Sessions, Dest.ChangePassword, Dest.Accounts, Dest.Admin, Dest.ThemePicker, Dest.LanguagePicker, Dest.Permissions,
        Dest.ServerManage, Dest.SearchInChat("c1"), Dest.SearchInChat("c1", "#tag"), Dest.ForwardPicker("c1", listOf("m1")), Dest.ContactShare("u1"),
        Dest.Stickers, Dest.Emojis, Dest.EmojiCatalog, Dest.GlobalSearch, Dest.Notifications, Dest.DataStorage, Dest.AutoDownload, Dest.EditProfile,
        Dest.StickerPack("sp1"), Dest.StickerEditor("sp1"), Dest.StickerEditor("sp1", "st1"), Dest.ReactionSettings,
        Dest.ChatBackground(null), Dest.ChatBackground("c1"), Dest.ChatBackground("c1", forAll = true), Dest.AvatarPrivacy, Dest.CallsPrivacy, Dest.Calls, Dest.CreatePoll("c1"), Dest.SecretKeyVerify("c1"), Dest.InlinePicker("gif_bot", "cats"),
        Dest.InviteLinks("c1"), Dest.Call, Dest.CallSettings,
        Dest.SettingsSection(ru.spiritus.android.ui.SettingsSectionKind.CHATS), Dest.SettingsSection(ru.spiritus.android.ui.SettingsSectionKind.PRIVACY),
        Dest.SettingsSection(ru.spiritus.android.ui.SettingsSectionKind.NOTIFICATIONS), Dest.SettingsSection(ru.spiritus.android.ui.SettingsSectionKind.DATA),
    )

    private fun openAll(qualifiers: String?) {
        loggedIn()
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        ShadowLog.stream = System.out
        val previous = Thread.currentThread().uncaughtExceptionHandler
        Thread.currentThread().uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> if (crash == null) crash = e }
        try {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            val looper = shadowOf(Looper.getMainLooper())
            repeat(40) { looper.idleFor(Duration.ofMillis(100)); Thread.sleep(20) }
            val app = MainActivity::class.java.getDeclaredField("app").apply { isAccessible = true }.get(controller.get()) as ru.spiritus.android.ui.App
            for (dest in allDests) {
                runCatching { app.openDest(dest, null) }.onFailure { throw AssertionError("открытие $dest", it) }
                repeat(8) { looper.idleFor(Duration.ofMillis(100)); Thread.sleep(10) }
                crash?.let { throw AssertionError("падение на $dest", it) }
                controller.get().onBackPressedDispatcher.onBackPressed()
                repeat(4) { looper.idleFor(Duration.ofMillis(100)) }
                crash?.let { throw AssertionError("падение при возврате с $dest", it) }
            }
            controller.pause().stop().destroy()
        } finally {
            Thread.currentThread().uncaughtExceptionHandler = previous
        }
    }

    @Test fun allScreensPhone() = openAll(null)

    @Test fun allScreensTablet() = openAll("sw800dp-w1280dp-h800dp-land")
}

/** Robolectric не запускает androidx.startup — WorkManager инициализируем сами; Keystore — подменный. */
class StartupTestApp : SpiritusApp() {
    override fun onCreate() {
        FakeAndroidKeyStore.install()
        runCatching { androidx.work.WorkManager.initialize(this, androidx.work.Configuration.Builder().build()) }
        super.onCreate()
    }
}
