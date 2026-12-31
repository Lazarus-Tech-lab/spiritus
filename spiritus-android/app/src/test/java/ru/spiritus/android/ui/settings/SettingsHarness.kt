package ru.spiritus.android.ui.settings

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import ru.spiritus.android.MainActivity
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.core.AccountConfig
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.ui.App
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Shell
import java.time.Duration

/** Конфигурации устройств для тестов и снимков «Настроек» (#625). */
object SettingsDevices {
    val all = listOf(
        "phone" to "w390dp-h844dp-xxhdpi",
        "tablet_port" to "w800dp-h1280dp-xxhdpi",
        "tablet_land" to "w1280dp-h800dp-xxhdpi",
    )
}

/** Запуск приложения вошедшим пользователем без сети; на выходе — удобные операции над экраном. */
class SettingsHarness(val qualifiers: String) {
    private val looper get() = shadowOf(Looper.getMainLooper())
    lateinit var activity: MainActivity
    lateinit var app: App
    private var crash: Throwable? = null

    private fun loggedIn() {
        val a = RuntimeEnvironment.getApplication() as SpiritusApp
        val server = ServerConfig("s1", "https://127.0.0.1:1", "https://127.0.0.1:1")
        val accId = AccountConfig.idOf(server.id, "u1")
        runBlocking {
            a.container.settings.upsertServer(server)
            a.container.settings.setCurrentServer(server.id)
            a.container.accounts.upsertBy(server.id, "u1", "User One", "user1", touch = false)
            a.container.accounts.setActive(accId)
        }
        a.container.sessions.saveAccessToken(server.id, "token", accId)
    }

    fun idle(times: Int = 8) { repeat(times) { looper.idleFor(Duration.ofMillis(100)); Thread.sleep(10) } }

    fun <T> run(block: SettingsHarness.() -> T): T {
        loggedIn()
        RuntimeEnvironment.setQualifiers(qualifiers)
        ShadowLog.stream = System.out
        val previous = Thread.currentThread().uncaughtExceptionHandler
        Thread.currentThread().uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, e -> if (crash == null) crash = e }
        try {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            activity = controller.get()
            idle(40)
            app = MainActivity::class.java.getDeclaredField("app").apply { isAccessible = true }.get(activity) as App
            val r = block()
            crash?.let { throw AssertionError("падение", it) }
            controller.pause().stop().destroy()
            return r
        } finally {
            Thread.currentThread().uncaughtExceptionHandler = previous
        }
    }

    /** Вкладка «Настройки» (на телефоне и планшете). */
    fun showSettingsTab() {
        val shell = app.javaClass.getDeclaredField("shell").apply { isAccessible = true }.get(app) as Shell
        shell.home?.section = 2
        idle(10)
    }

    fun open(dest: Dest) { app.openDest(dest, null); idle(10); crash?.let { throw AssertionError("падение на $dest", it) } }

    fun back() { activity.onBackPressedDispatcher.onBackPressed(); idle(6) }

    val root: View get() = activity.window.decorView

    fun texts(): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE && v.text.isNotEmpty()) out += v.text.toString()
            (v as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) walk(g.getChildAt(i)) }
        }
        walk(root)
        return out
    }

    fun save(name: String) {
        val v = root
        val bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        val dir = java.io.File(System.getProperty("snapshotsDir") ?: "build/snapshots").apply { mkdirs() }
        java.io.File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
