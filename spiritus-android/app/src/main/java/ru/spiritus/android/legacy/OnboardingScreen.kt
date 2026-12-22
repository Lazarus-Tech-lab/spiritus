package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ru.spiritus.android.R

private data class PermissionRow(
    val titleRes: Int,
    val descRes: Int,
    val icon: @Composable () -> Unit,
    val isGranted: () -> Boolean,
    val onGrant: () -> Unit,
    val buttonRes: Int = R.string.onboarding_grant
)

fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

fun openBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    runCatching { context.startActivity(intent) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }
}

/**
 * Настройки → Разрешения: ручное управление (ROADMAP 3.1). При первом запуске этот экран
 * больше не показывается — каждое разрешение спрашивается в момент действия.
 * Батарея — только если включено фоновое подключение (3.2).
 */
@Composable
fun PermissionsContent(vm: MainViewModel) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val daemonEnabled by vm.daemonEnabled.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val refresh = refreshTick

    val requestNotif = rememberPermissionRequest(
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray(),
        R.string.perm_notifications_denied
    ) { refreshTick++ }
    val requestMic = rememberPermissionRequest(arrayOf(Manifest.permission.RECORD_AUDIO), R.string.perm_mic_denied) { refreshTick++ }
    val requestCamera = rememberPermissionRequest(arrayOf(Manifest.permission.CAMERA), R.string.perm_camera_denied) { refreshTick++ }
    val requestMedia = rememberPermissionRequest(
        AppPermissions.media(), R.string.perm_media_denied, isGranted = { AppPermissions.hasAnyMedia(it) }
    ) { refreshTick++ }

    val rows = buildList {
        add(PermissionRow(
            R.string.perm_notifications_title, R.string.perm_notifications_desc,
            icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
            isGranted = { Build.VERSION.SDK_INT < 33 || AppPermissions.has(context, Manifest.permission.POST_NOTIFICATIONS) },
            onGrant = requestNotif
        ))
        add(PermissionRow(
            R.string.perm_microphone_title, R.string.perm_microphone_desc,
            icon = { Icon(Icons.Filled.Mic, contentDescription = null) },
            isGranted = { AppPermissions.has(context, Manifest.permission.RECORD_AUDIO) },
            onGrant = requestMic
        ))
        add(PermissionRow(
            R.string.perm_camera_title, R.string.perm_camera_desc,
            icon = { Icon(Icons.Filled.CameraAlt, contentDescription = null) },
            isGranted = { AppPermissions.has(context, Manifest.permission.CAMERA) },
            onGrant = requestCamera
        ))
        add(PermissionRow(
            R.string.perm_media_title, R.string.perm_media_desc,
            icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
            isGranted = { AppPermissions.hasAnyMedia(context) },
            onGrant = requestMedia
        ))
        if (daemonEnabled) {
            add(PermissionRow(
                R.string.perm_battery_title, R.string.perm_battery_desc,
                icon = { Icon(Icons.Filled.BatteryFull, contentDescription = null) },
                isGranted = { isIgnoringBatteryOptimizations(context) },
                onGrant = { openBatteryOptimizationSettings(context) },
                buttonRes = R.string.perm_battery_open
            ))
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(R.string.perm_screen_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        for (row in rows) {
            val granted = remember(row.titleRes, refresh) { row.isGranted() }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.icon()
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(row.titleRes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(row.descRes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        if (granted) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    " " + stringResource(R.string.onboarding_granted),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        } else {
                            Text(
                                stringResource(R.string.onboarding_not_granted),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    if (!granted) {
                        OutlinedButton(onClick = row.onGrant) { Text(stringResource(row.buttonRes)) }
                    }
                }
            }
        }
    }
}
