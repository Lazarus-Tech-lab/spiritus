package ru.spiritus.android.core

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Файловый журнал с ротацией (#87): две части по [maxBytes], самая старая затирается.
 * Пишется в отдельном потоке; строка: «время уровень тег: сообщение».
 */
class LogFileWriter(private val dir: File, private val maxBytes: Long = 512 * 1024) {
    val current: File get() = File(dir, "app.log")
    val previous: File get() = File(dir, "app.log.1")

    @Synchronized
    fun append(line: String) {
        dir.mkdirs()
        if (current.length() + line.length > maxBytes) {
            previous.delete()
            current.renameTo(previous)
        }
        current.appendText(line + "\n")
    }

    /** Весь журнал (старая часть, затем текущая). */
    @Synchronized
    fun readAll(): String = buildString {
        if (previous.exists()) append(previous.readText())
        if (current.exists()) append(current.readText())
    }
}

/**
 * Журнал приложения для отладки (#87). **Не писать сюда текст сообщений и ключи** —
 * дополнительно [sanitize] вычищает токены, длинные base64 и адреса почты.
 */
object AppLog {
    private var writer: LogFileWriter? = null
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "app-log").apply { isDaemon = true } }
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    private val bearer = Regex("""(?i)(bearer\s+)[A-Za-z0-9._\-]+""")
    private val tokenParam = Regex("""(?i)((?:token|access_token|refresh_token|password|secret|key)=)[^&\s]+""")
    private val longBase64 = Regex("""[A-Za-z0-9+/_\-]{40,}={0,2}""")
    private val email = Regex("""[\w.+-]+@[\w-]+\.[\w.]+""")

    fun sanitize(text: String): String = text
        .replace(bearer, "$1***")
        .replace(tokenParam, "$1***")
        .replace(longBase64, "<redacted>")
        .replace(email, "<email>")

    fun init(context: Context) {
        val w = LogFileWriter(File(context.filesDir, "logs"))
        writer = w
        // Падения процесса — в журнал до стандартного обработчика (синхронно, иначе не успеет).
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { w.append(line("E", "crash", "uncaught in ${thread.name}: ${e.stackTraceToString()}")) }
            previous?.uncaughtException(thread, e)
        }
        i("app", "start: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    }

    private fun line(level: String, tag: String, msg: String): String =
        "${synchronized(time) { time.format(Date()) }} $level $tag: ${sanitize(msg)}"

    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
        val text = if (t != null) "$msg | ${t.javaClass.simpleName}: ${t.message}" else msg
        when (level) {
            "E" -> android.util.Log.e(tag, text)
            "W" -> android.util.Log.w(tag, text)
            "I" -> android.util.Log.i(tag, text)
            else -> android.util.Log.d(tag, text)
        }
        val w = writer ?: return
        val l = line(level, tag, text)
        io.execute { runCatching { w.append(l) } }
    }

    fun d(tag: String, msg: String) = write("D", tag, msg, null)
    fun i(tag: String, msg: String) = write("I", tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = write("W", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = write("E", tag, msg, t)

    /** Текст журнала с заголовком об устройстве и версии — для отправки разработчикам. */
    fun export(context: Context, appVersion: String): File {
        val out = File(context.cacheDir, "spiritus-logs.txt")
        val header = "Spiritus $appVersion | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n\n"
        out.writeText(header + (writer?.readAll() ?: ""))
        return out
    }
}
