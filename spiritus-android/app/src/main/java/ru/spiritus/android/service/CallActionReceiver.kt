package ru.spiritus.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ru.spiritus.android.SpiritusApp

/** #468: «Сбросить» во входящем уведомлении — отклоняет звонок, не открывая UI. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_DECLINE) return
        (context.applicationContext as? SpiritusApp)?.container?.calls?.decline()
    }

    companion object {
        const val ACTION_DECLINE = "ru.spiritus.android.CALL_DECLINE"
    }
}
