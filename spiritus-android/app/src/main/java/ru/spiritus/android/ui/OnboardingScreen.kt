package ru.spiritus.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ru.spiritus.android.R

private data class PermissionRow(
    val titleRes: Int,
    val descRes: Int,
    val icon: @Composable () -> Unit,
    val isGranted: () -> Boolean,
    val onGrant: () -> Unit
)

@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Re-evaluate every row's granted state after each resume.
    val refresh = refreshTick

    var permanentDenialHint by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshTick++
        if (!granted) permanentDenialHint = true
    }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshTick++
        if (!granted) permanentDenialHint = true
    }
    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        refreshTick++
        if (results.values.any { !it }) permanentDenialHint = true
    }

    fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun mediaPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun isIgnoringBattery(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    val rows = listOf(
        PermissionRow(
            R.string.perm_notifications_title, R.string.perm_notifications_desc,
            icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
            isGranted = { Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS) },
            onGrant = {
                if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        ),
        PermissionRow(
            R.string.perm_microphone_title, R.string.perm_microphone_desc,
            icon = { Icon(Icons.Filled.Mic, contentDescription = null) },
            isGranted = { has(Manifest.permission.RECORD_AUDIO) },
            onGrant = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        ),
        PermissionRow(
            R.string.perm_media_title, R.string.perm_media_desc,
            icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
            isGranted = { mediaPermissions().all { has(it) } },
            onGrant = { mediaLauncher.launch(mediaPermissions()) }
        ),
        PermissionRow(
            R.string.perm_battery_title, R.string.perm_battery_desc,
            icon = { Icon(Icons.Filled.BatteryFull, contentDescription = null) },
            isGranted = { isIgnoringBattery() },
            onGrant = {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(intent) }
                    .onFailure {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
            }
        )
    )

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.onboarding_subtitle), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (granted) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        " " + stringResource(R.string.onboarding_granted),
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                } else {
                                    Text(
                                        stringResource(R.string.onboarding_not_granted),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                        if (!granted) {
                            val isBattery = row.titleRes == R.string.perm_battery_title
                            OutlinedButton(onClick = row.onGrant) {
                                Text(stringResource(if (isBattery) R.string.perm_battery_open else R.string.onboarding_grant))
                            }
                        }
                    }
                }
            }

            if (permanentDenialHint) {
                Text(
                    stringResource(R.string.perm_open_app_settings_needed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.completeOnboarding() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.onboarding_continue)) }
            TextButton(
                onClick = { vm.completeOnboarding() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.onboarding_skip_all)) }
        }
    }
}
