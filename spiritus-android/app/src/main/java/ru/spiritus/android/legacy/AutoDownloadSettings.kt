package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo

/**
 * Тип текущей сети с обновлением при её смене (Wi-Fi ⇄ мобильная): политика автозагрузки (#24)
 * применяется в момент загрузки, поэтому значение должно быть свежим, а не «как было при входе».
 */
@Composable
fun rememberIsWifi(): Boolean {
    val context = LocalContext.current
    var wifi by remember { mutableStateOf(NetworkInfo.isWifi(context)) }
    DisposableEffect(context) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private fun refresh() { wifi = NetworkInfo.isWifi(context) }
            override fun onAvailable(network: android.net.Network) = refresh()
            override fun onLost(network: android.net.Network) = refresh()
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) = refresh()
        }
        if (cm != null) runCatching { cm.registerDefaultNetworkCallback(callback) }
        onDispose { if (cm != null) runCatching { cm.unregisterNetworkCallback(callback) } }
    }
    return wifi
}

/** #24: автозагрузка фото/видео/файлов отдельно для Wi-Fi и мобильной сети + лимит размера. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoDownloadSettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val config by vm.settings.autoDownload.collectAsState(initial = AutoDownloadConfig.DEFAULT)

    fun update(transform: (AutoDownloadConfig) -> AutoDownloadConfig) {
        scope.launch { vm.settings.setAutoDownload(transform(config)) }
    }

    Scaffold(topBar = { ExtraTopBar(stringResource(R.string.autodl_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            NetworkSection(
                title = stringResource(R.string.autodl_wifi),
                hint = stringResource(R.string.autodl_wifi_hint),
                enabled = config.wifi,
                onToggle = { kind, on -> update { it.withEnabled(true, kind, on) } }
            )
            NetworkSection(
                title = stringResource(R.string.autodl_mobile),
                hint = stringResource(R.string.autodl_mobile_hint),
                enabled = config.mobile,
                onToggle = { kind, on -> update { it.withEnabled(false, kind, on) } }
            )
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.autodl_limit), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.autodl_limit_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AutoDownloadConfig.LIMIT_CHOICES_MB.forEach { mb ->
                            FilterChip(
                                selected = config.limitMb == mb,
                                onClick = { update { c -> c.copy(limitMb = mb) } },
                                label = {
                                    Text(
                                        if (mb == 0) stringResource(R.string.autodl_limit_none)
                                        else stringResource(R.string.autodl_limit_fmt, mb)
                                    )
                                }
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.autodl_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NetworkSection(
    title: String,
    hint: String,
    enabled: Set<MediaKind>,
    onToggle: (MediaKind, Boolean) -> Unit
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.padding(4.dp))
            KindToggleRow(stringResource(R.string.autodl_photo), MediaKind.PHOTO in enabled) { onToggle(MediaKind.PHOTO, it) }
            KindToggleRow(stringResource(R.string.autodl_video), MediaKind.VIDEO in enabled) { onToggle(MediaKind.VIDEO, it) }
            KindToggleRow(stringResource(R.string.autodl_file), MediaKind.FILE in enabled) { onToggle(MediaKind.FILE, it) }
        }
    }
}

@Composable
private fun KindToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
