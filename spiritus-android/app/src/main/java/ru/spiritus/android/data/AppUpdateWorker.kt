package ru.spiritus.android.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Состояние фонового скачивания обновления (#597) — для плашки над списком чатов. */
sealed interface UpdateState {
    data object Idle : UpdateState
    /** [permille] 0..1000; -1 — размер неизвестен. */
    data class Downloading(val permille: Int) : UpdateState
    data class Ready(val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Запуск/отмена/наблюдение фонового скачивания APK через WorkManager. */
object AppUpdateWork {
    const val UNIQUE = "spiritus-app-update"
    internal const val KEY_URL = "url"
    internal const val KEY_VN = "vn"
    internal const val KEY_VC = "vc"
    internal const val KEY_SIZE = "size"
    internal const val KEY_PERMILLE = "permille"
    internal const val KEY_PATH = "path"
    internal const val KEY_ERROR = "error"
    internal const val MAX_ATTEMPTS = 8

    /** После выдачи права «Установка неизвестных приложений» установить готовый APK при возврате. */
    @Volatile var pendingInstall = false

    fun start(context: Context, info: AppUpdater.UpdateInfo) {
        val app = context.applicationContext
        val request = OneTimeWorkRequestBuilder<AppUpdateWorker>()
            .setInputData(
                workDataOf(
                    KEY_URL to info.apkUrl, KEY_VN to info.versionName,
                    KEY_VC to info.versionCode, KEY_SIZE to info.sizeBytes,
                )
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
        // KEEP: уже идущее скачивание не перезапускаем; завершённое/упавшее — заменяется новым.
        WorkManager.getInstance(app).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, request)
    }

    /** Отмена из плашки: останавливает работу, удаляет `.part` и уведомления. */
    fun cancel(context: Context) {
        val app = context.applicationContext
        WorkManager.getInstance(app).cancelUniqueWork(UNIQUE)
        AppUpdater(app).clearUpdates()
        AppUpdateNotifier.cancelReady(app)
    }

    fun observe(context: Context): Flow<UpdateState> {
        val app = context.applicationContext
        return WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(UNIQUE)
            .map { toState(app, it.firstOrNull()) }
            .distinctUntilChanged()
    }

    private fun toState(app: Context, info: WorkInfo?): UpdateState = when (info?.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED ->
            UpdateState.Downloading(info.progress.getInt(KEY_PERMILLE, -1))
        WorkInfo.State.SUCCEEDED -> {
            val f = info.outputData.getString(KEY_PATH)?.let(::File)
            if (f != null && f.isFile) UpdateState.Ready(f) else UpdateState.Idle
        }
        WorkInfo.State.FAILED -> UpdateState.Failed(info.outputData.getString(KEY_ERROR).orEmpty())
        WorkInfo.State.CANCELLED -> {
            UpdateState.Idle
        }
        null -> UpdateState.Idle
    }

    /** Установить готовый APK (уведомление «Обновление готово»); без права — настройки и повтор в onResume. */
    fun installReady(context: Context) {
        val app = context.applicationContext
        val updater = AppUpdater(app)
        val apk = readyApk(app, updater.installedVersionCode) ?: return
        install(updater, apk)
    }

    fun install(updater: AppUpdater, apk: File) {
        if (updater.canInstall()) { pendingInstall = false; updater.install(apk) }
        else { pendingInstall = true; updater.openInstallPermissionSettings() }
    }

    /** Новейший целиком скачанный `.apk` новее установленной версии. */
    fun readyApk(context: Context, installed: Int): File? =
        File(context.cacheDir, "updates").listFiles()
            ?.filter { it.isFile && !it.name.endsWith(UpdateDownloadLogic.PART_SUFFIX) }
            ?.mapNotNull { f -> UpdateDownloadLogic.fileVersionCode(f.name)?.takeIf { it > installed }?.let { it to f } }
            ?.maxByOrNull { it.first }?.second
}

/**
 * Скачивание APK вне Activity: foreground-воркер (dataSync) с уведомлением о прогрессе,
 * при обрыве сети — `Result.retry()` и докачка по Range.
 */
class AppUpdateWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo() =
        AppUpdateNotifier.foreground(applicationContext, id, inputData.getString(AppUpdateWork.KEY_VN).orEmpty(), null)

    override suspend fun doWork(): Result {
        val vn = inputData.getString(AppUpdateWork.KEY_VN) ?: return Result.failure()
        val vc = inputData.getInt(AppUpdateWork.KEY_VC, 0)
        val url = inputData.getString(AppUpdateWork.KEY_URL) ?: return Result.failure()
        val info = AppUpdater.UpdateInfo(vn, vc, url, inputData.getLong(AppUpdateWork.KEY_SIZE, 0L), null)
        // Foreground из фона на Android 12+ может быть запрещён — работа идёт и так, видна плашка.
        runCatching { setForeground(getForegroundInfo()) }
        val updater = AppUpdater(applicationContext)
        return try {
            var lastPct = -1
            val apk = updater.download(info) { p ->
                val pct = (p * 100).toInt()
                if (pct != lastPct) {
                    lastPct = pct
                    setProgress(workDataOf(AppUpdateWork.KEY_PERMILLE to (p * 1000).toInt()))
                    runCatching { setForeground(AppUpdateNotifier.foreground(applicationContext, id, vn, pct)) }
                }
            }
            AppUpdateNotifier.ready(applicationContext, vn)
            Result.success(workDataOf(AppUpdateWork.KEY_PATH to apk.absolutePath))
        } catch (e: CancellationException) {
            // Отмена пользователем (шторка/плашка) — удаляем .part; остановка системой (сеть, лимиты) — оставляем для докачки.
            if (stopReason == WorkInfo.STOP_REASON_CANCELLED_BY_APP) updater.clearUpdates()
            throw e
        } catch (e: UpdateSizeException) {
            updater.clearUpdates()
            Result.failure(error(e))
        } catch (e: IOException) {
            if (runAttemptCount >= AppUpdateWork.MAX_ATTEMPTS) Result.failure(error(e)) else Result.retry()
        }
    }

    private fun error(e: Exception): Data = workDataOf(AppUpdateWork.KEY_ERROR to (e.message ?: e.javaClass.simpleName))
}
