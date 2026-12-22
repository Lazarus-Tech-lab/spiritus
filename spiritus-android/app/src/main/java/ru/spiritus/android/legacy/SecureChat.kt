package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import ru.spiritus.android.MainActivity

/** #69: для SECRET-чата окно помечается FLAG_SECURE (скриншоты/запись/превью в «Недавних» скрыты). */
internal fun requiresSecureFlag(chatType: String?): Boolean = chatType == "SECRET"

/**
 * #69: держит FLAG_SECURE на окне, пока [secure] == true.
 * Общий помощник для всех экранов, где может быть открытый текст SECRET-чата (чат и поиск по нему):
 * экран не должен снимать защиту, пока не размонтируется сам.
 */
@Composable
internal fun SecureWindowEffect(secure: Boolean) {
    val activity = LocalContext.current as? MainActivity
    DisposableEffect(activity, secure) {
        val window = activity?.window
        if (secure) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            // Снимаем безусловно: флаг ставился только на это окно и только при secure.
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
