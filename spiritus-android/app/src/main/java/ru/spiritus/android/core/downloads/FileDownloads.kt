package ru.spiritus.android.core.downloads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Скачивание вложения с прогресс-баром на пузыре файла: пауза сохраняет частичный файл
 * (продолжение — Range, 206), отмена удаляет его. Живёт на уровне процесса — прогресс
 * переживает рекомпозицию и уход со экрана; один ключ [key] — одна активная загрузка.
 */
object FileDownloads {

    /** Прогресс скачивания ключа (обычно — attachmentId) для прогресс-бара на сообщении. */
    data class DownloadState(
        val read: Long,
        val total: Long,
        val paused: Boolean
    ) {
        /** 0..1; null, пока общий размер неизвестен (индeterminate-бар). */
        val fraction: Float?
            get() = if (total > 0) (read.toFloat() / total).coerceIn(0f, 1f) else null
    }

    private val _state = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val state: StateFlow<Map<String, DownloadState>> = _state.asStateFlow()

    private class Pending(
        val block: suspend (report: (Long, Long) -> Unit) -> File,
        val onDone: suspend (File?) -> Unit,
        val cleanup: () -> Unit
    )

    private val pending = mutableMapOf<String, Pending>()
    private val jobs = mutableMapOf<String, Job>()
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Скачивает (или продолжает после паузы) файл ключа [key]: [block] получает колбэк
     * прогресса и возвращает готовый файл; [onDone] — результат (null при ошибке);
     * [cleanup] — уборка частичного файла при отмене. Если загрузка уже идёт — игнор.
     */
    fun start(
        key: String,
        block: suspend (report: (Long, Long) -> Unit) -> File,
        onDone: suspend (File?) -> Unit,
        cleanup: () -> Unit = {}
    ) {
        synchronized(lock) {
            if (jobs[key]?.isActive == true) return
            pending[key] = Pending(block, onDone, cleanup)
            launchLocked(key)
        }
    }

    /** Пауза: частичный файл остаётся, кнопка на пузыре превращается в «продолжить». */
    fun pause(key: String) {
        synchronized(lock) {
            val job = jobs[key] ?: return
            if (job.isActive) {
                _state.update { m ->
                    m[key]?.let { m + (key to it.copy(paused = true)) } ?: m
                }
                job.cancel()
            }
        }
    }

    /** Продолжение после паузы: Range дописывает тот же частичный файл. */
    fun resume(key: String) {
        synchronized(lock) {
            if (jobs[key]?.isActive == true || pending[key] == null) return
            launchLocked(key)
        }
    }

    /** Отмена: обрываем загрузку, удаляем частичный файл и следы из состояния. */
    fun cancel(key: String) {
        synchronized(lock) {
            jobs.remove(key)?.cancel()
            pending.remove(key)?.cleanup?.invoke()
            _state.update { it - key }
        }
    }

    /** Запуск под [lock]: состояние появляется на первом отчёте прогресса (не на мгновенных ответах). */
    private fun launchLocked(key: String) {
        val p = pending.getValue(key)
        // Продолжение после паузы: бар снова активен, не дожидаясь первой порции данных.
        _state.update { m -> m[key]?.let { m + (key to it.copy(paused = false)) } ?: m }
        val job = scope.launch {
            var out: File? = null
            var failed = false
            try {
                out = p.block { read, total ->
                    // Отчёт после паузы/отмены (загрузка ещё не заметила отмену) не должен вернуть прогресс.
                    if (isActive) _state.update { m -> m + (key to DownloadState(read, total, paused = false)) }
                }
            } catch (e: CancellationException) {
                // pause/cancel сами распоряжаются состоянием и pending
                synchronized(lock) { jobs.remove(key) }
                throw e
            } catch (e: Exception) {
                failed = true
            }
            synchronized(lock) {
                jobs.remove(key)
                pending.remove(key)
                _state.update { it - key }
            }
            try {
                p.onDone(if (failed) null else out)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // обработчик результата — best-effort (открытие/сохранение снаружи)
            }
        }
        jobs[key] = job
    }
}
