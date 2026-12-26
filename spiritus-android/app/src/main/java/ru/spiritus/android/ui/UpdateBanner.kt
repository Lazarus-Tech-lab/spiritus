package ru.spiritus.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import androidx.work.WorkManager
import ru.spiritus.android.R
import ru.spiritus.android.data.AppUpdateWork
import ru.spiritus.android.data.AppUpdater
import ru.spiritus.android.data.UpdateState
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text

/**
 * #597: плашка над списком чатов — «Обновление скачивается… N%» с ✕ (отмена) или
 * «Обновить приложение» (готово, тап — установка). Не часть списка, свайп папок не трогает.
 */
@SuppressLint("ViewConstructor")
class UpdateBanner(context: Context) : LinearLayout(context) {
    private val label: TextView
    private var state: UpdateState = UpdateState.Idle
    private var scope: CoroutineScope? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        pad(16.dp, 8.dp)
        visibility = View.GONE
        label = text(null, Type.Preview, 0) { color { it.text }; singleLine() }
        (label.layoutParams as LayoutParams).weight = 1f
        iconButton(R.drawable.ic_close, context.getString(R.string.common_cancel)) { dismiss() }
        clickable(fill = { it.soft }) { onTap() }
    }

    private fun dismiss() {
        AppUpdateWork.cancel(context)
        WorkManager.getInstance(context.applicationContext).pruneWork()
    }

    private fun onTap() {
        val s = state
        if (s is UpdateState.Ready) AppUpdateWork.install(AppUpdater(context.applicationContext), s.file)
    }

    private fun render(s: UpdateState) {
        state = s
        when (s) {
            UpdateState.Idle -> visibility = View.GONE
            is UpdateState.Downloading -> {
                visibility = View.VISIBLE
                label.text = if (s.permille < 0) context.getString(R.string.update_banner_downloading_unknown)
                else context.getString(R.string.update_banner_downloading, s.permille / 10)
            }
            is UpdateState.Ready -> { visibility = View.VISIBLE; label.text = context.getString(R.string.update_banner_ready) }
            is UpdateState.Failed -> { visibility = View.VISIBLE; label.text = context.getString(R.string.update_failed, s.message) }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = sc
        val job: Job = sc.launch { AppUpdateWork.observe(context).collect { render(it) } }
        job.start()
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }
}
