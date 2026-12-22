package ru.spiritus.android.legacy.theme

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R

@StringRes
fun themeModeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_mode_system
    ThemeMode.LIGHT -> R.string.theme_mode_light
    ThemeMode.DARK -> R.string.theme_mode_dark
    ThemeMode.SCHEDULE -> R.string.theme_mode_schedule
}

/** Выбор режима темы (#5): как в системе / светлая / тёмная / по расписанию + интервал ночи. */
@Composable
fun ThemeModeSelector(
    mode: ThemeMode,
    nightFrom: Int,
    nightTo: Int,
    onMode: (ThemeMode) -> Unit,
    onSchedule: (from: Int, to: Int) -> Unit
) {
    val context = LocalContext.current
    fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(
            context,
            { _, h, m -> onPicked(h * 60 + m) },
            initial / 60, initial % 60,
            DateFormat.is24HourFormat(context)
        ).show()
    }
    Column {
        for (m in ThemeMode.entries) {
            Row(
                Modifier.fillMaxWidth().clickable { onMode(m) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = mode == m, onClick = { onMode(m) })
                Text(stringResource(themeModeLabel(m)), Modifier.padding(start = 8.dp))
            }
        }
        if (mode == ThemeMode.SCHEDULE) {
            Row(Modifier.padding(start = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.theme_schedule_dark_from), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { pickTime(nightFrom) { onSchedule(it, nightTo) } }) {
                    Text(ThemePrefs.formatMinutes(nightFrom))
                }
                Text(stringResource(R.string.theme_schedule_to), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { pickTime(nightTo) { onSchedule(nightFrom, it) } }) {
                    Text(ThemePrefs.formatMinutes(nightTo))
                }
            }
        }
    }
}
