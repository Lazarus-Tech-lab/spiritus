package ru.spiritus.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.spiritus.android.BuildConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Самообновление APK из GitHub Releases (без Google Play).
 *
 * CI при push в основную ветку публикует релиз `android-v<versionName>` с ассетом
 * `spiritus-<versionName>-<versionCode>.apk` (см. .github/workflows/release.yml).
 * Приложение раз в [CHECK_INTERVAL_MS] смотрит последние релизы репозитория
 * [BuildConfig.UPDATE_REPO], и если versionCode в имени APK больше установленного —
 * предлагает скачать и поставить. Установка — системный установщик пакетов:
 * подпись нового APK должна совпадать с установленным, иначе Android откажет.
 */
class AppUpdater(private val context: Context) {

    data class UpdateInfo(
        val versionName: String,
        val versionCode: Int,
        val apkUrl: String,
        val sizeBytes: Long,
        val notes: String?
    )

    @Serializable
    private data class GhAsset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long = 0
    )

    @Serializable
    private data class GhRelease(
        @SerialName("tag_name") val tag: String,
        val body: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<GhAsset> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Обычная проверка TLS (GitHub с публичным CA): CertMonitor здесь не нужен.
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)

    val installedVersionCode: Int
        get() = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt()
            else @Suppress("DEPRECATION") info.versionCode
        }.getOrDefault(0)

    /** Пора ли автоматически проверять (не чаще раза в CHECK_INTERVAL_MS). */
    fun shouldAutoCheck(now: Long = System.currentTimeMillis()): Boolean =
        now - prefs.getLong(KEY_LAST_CHECK, 0L) >= CHECK_INTERVAL_MS

    /** Пользователь нажал «Позже» для этой версии — не напоминать до следующей. */
    fun postpone(versionCode: Int) {
        prefs.edit().putInt(KEY_POSTPONED, versionCode).apply()
    }

    /**
     * Найти обновление новее установленного. [respectPostpone] = false для ручной проверки.
     * Возвращает null, если обновления нет (или сеть недоступна — тихо).
     */
    suspend fun check(respectPostpone: Boolean = true): UpdateInfo? =
        (checkDetailed(respectPostpone) as? CheckResult.Update)?.info

    /** Итог проверки: есть обновление, обновлений нет или проверить не удалось. */
    sealed interface CheckResult {
        data class Update(val info: UpdateInfo) : CheckResult
        data object UpToDate : CheckResult
        data object Failed : CheckResult
    }

    /**
     * То же, что [check], но с различением «обновлений нет» и «сеть недоступна» —
     * нужно ручной проверке из настроек (#127), чтобы не писать «Обновлений нет» при ошибке.
     */
    suspend fun checkDetailed(respectPostpone: Boolean = true): CheckResult = withContext(Dispatchers.IO) {
        val repo = BuildConfig.UPDATE_REPO
        if (repo.isBlank()) return@withContext CheckResult.UpToDate
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases?per_page=15")
            .header("Accept", "application/vnd.github+json")
            .build()
        val releases: List<GhRelease>? = try {
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) null
                else json.decodeFromString<List<GhRelease>>(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            null
        }
        prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        if (releases == null) return@withContext CheckResult.Failed

        val best = releases.asSequence()
            .filter { !it.draft && !it.prerelease }
            .flatMap { rel -> rel.assets.asSequence().mapNotNull { a -> parseApk(a, rel) } }
            .maxByOrNull { it.versionCode }
            ?: return@withContext CheckResult.UpToDate
        if (best.versionCode <= installedVersionCode) return@withContext CheckResult.UpToDate
        if (respectPostpone && prefs.getInt(KEY_POSTPONED, 0) >= best.versionCode) {
            return@withContext CheckResult.UpToDate
        }
        CheckResult.Update(best)
    }

    private fun parseApk(asset: GhAsset, rel: GhRelease): UpdateInfo? {
        val m = APK_NAME.matchEntire(asset.name) ?: return null
        return UpdateInfo(
            versionName = m.groupValues[1],
            versionCode = m.groupValues[2].toIntOrNull() ?: return null,
            apkUrl = asset.url,
            sizeBytes = asset.size,
            notes = rel.body?.takeIf { it.isNotBlank() }
        )
    }

    private val updatesDir: File get() = File(context.cacheDir, "updates")

    /** Готовый `.apk` этой версии с верным размером (если уже скачан — повторно не качаем). */
    fun readyFile(info: UpdateInfo): File? {
        val f = File(updatesDir, UpdateDownloadLogic.targetName(info.versionName, info.versionCode))
        return f.takeIf { it.isFile && UpdateDownloadLogic.isComplete(it.length(), info.sizeBytes) }
    }

    /** Удалить весь кэш обновлений (и `.part`). */
    fun clearUpdates() { updatesDir.listFiles()?.forEach { it.delete() } }

    /** При старте: если установлена версия не старее скачанного файла — чистим `cacheDir/updates`. */
    fun cleanupInstalled() {
        val installed = installedVersionCode
        val files = updatesDir.listFiles() ?: return
        if (files.any { f -> UpdateDownloadLogic.fileVersionCode(f.name)?.let { UpdateDownloadLogic.isStale(it, installed) } == true }) {
            files.forEach { it.delete() }
            AppUpdateNotifier.cancelReady(context)
        }
    }

    /**
     * Скачать APK в кэш: пишем в `.part`, при обрыве докачиваем по `Range`, по готовности
     * переименовываем в `.apk`, только если размер сошёлся. IOException — можно повторить.
     * onProgress(0f..1f).
     */
    suspend fun download(info: UpdateInfo, onProgress: suspend (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = updatesDir.apply { mkdirs() }
        val targetName = UpdateDownloadLogic.targetName(info.versionName, info.versionCode)
        val partName = UpdateDownloadLogic.partName(info.versionName, info.versionCode)
        // Чужие версии в кэше не нужны.
        dir.listFiles()?.forEach { if (it.name != targetName && it.name != partName) it.delete() }
        readyFile(info)?.let { onProgress(1f); return@withContext it }
        val target = File(dir, targetName)
        val part = File(dir, partName)
        val have = UpdateDownloadLogic.resumeFrom(if (part.isFile) part.length() else 0L)
        val req = Request.Builder().url(info.apkUrl).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 416) { part.delete(); throw IOException("HTTP 416") }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty body")
            val offset = UpdateDownloadLogic.appendOffset(have, resp.code, resp.header("Content-Range"))
            val total = UpdateDownloadLogic.expectedTotal(offset, body.contentLength(), info.sizeBytes)
            body.byteStream().use { input ->
                java.io.FileOutputStream(part, offset > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = offset
                    var lastPct = -1
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 1000 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; onProgress((read.toFloat() / total).coerceIn(0f, 1f)) }
                        }
                    }
                }
            }
            val expected = if (info.sizeBytes > 0) info.sizeBytes else total
            // Размер неизвестен нигде (нет sizeBytes и Content-Length) — принимаем непустой файл, как раньше.
            val unknownSize = expected <= 0 && part.length() > 0
            if (!unknownSize && !UpdateDownloadLogic.isComplete(part.length(), expected)) {
                val len = part.length()
                // Недокачано при чистом EOF — повторим (Range допишет); перекос размера — файл битый.
                if (expected > 0 && len < expected) throw IOException("incomplete $len/$expected")
                part.delete()
                throw UpdateSizeException("size $len != $expected")
            }
        }
        target.delete()
        if (!part.renameTo(target)) throw IOException("rename failed")
        target
    }

    /** Есть ли у приложения право ставить APK (Android 8+: «Установка неизвестных приложений»). */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Отдать APK системному установщику. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    companion object {
        const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_POSTPONED = "postponed_version_code"
        /** spiritus-<versionName>-<versionCode>.apk */
        val APK_NAME = Regex("""spiritus-([0-9][0-9A-Za-z.\-]*)-(\d+)\.apk""")
    }
}
