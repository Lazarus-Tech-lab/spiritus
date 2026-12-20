package ru.spiritus.android.core.outbox

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import ru.spiritus.android.SpiritusApp
import java.util.concurrent.TimeUnit

/**
 * #31 (B8): обработчик очереди исходящих. Ставится при постановке сообщения и на старте
 * приложения; Constraint CONNECTED — сам факт «пришла сеть» пробуждает воркер,
 * backoff — повтор при обрыве уже во время отправки.
 */
object OutboxWork {
    const val UNIQUE = "spiritus-outbox-send"

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP, request)
    }
}

class OutboxWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as? SpiritusApp)?.container?.repo ?: return Result.success()
        val result = try {
            repo.flush()
        } catch (e: CancellationException) {
            // Процесс гаснут — не ретраим из подхваченной отмены, WorkManager сам перезапустит.
            throw e
        } catch (e: Exception) {
            return Result.retry()
        }
        // waiting > 0 — строки снова ждут сети (обрыв во время отправки): повторим с backoff.
        return if (result.waiting > 0) Result.retry() else Result.success()
    }
}
