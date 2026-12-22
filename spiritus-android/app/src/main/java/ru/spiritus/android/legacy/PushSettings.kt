package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.push.UnifiedPush

/**
 * Секция «Пуш-уведомления» в настройках уведомлений (#11, UnifiedPush).
 * Вкл: выбираем дистрибьютора → шлём ему REGISTER → дистрибьютор присылает endpoint
 * (UpReceiver сохраняет и регистрирует на сервере). Выкл: удаляем регистрацию на сервере.
 * Демон SSE не трогаем — пуш это дополнительный канал.
 */
@Composable
fun PushSettingsSection(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pushEnabled by vm.settings.pushEnabled.collectAsState(initial = false)
    val distributor by vm.settings.pushDistributor.collectAsState(initial = null)
    val endpointUrl by vm.settings.pushEndpointUrl.collectAsState(initial = null)
    val registrationId by vm.settings.pushRegistrationId.collectAsState(initial = null)

    var distributors by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) {
        // queryIntentActivities — синхронный, держим вне main-потока.
        distributors = withContext(Dispatchers.IO) { UnifiedPush.findDistributors(context) }
    }

    fun startRegister(pkg: String) {
        scope.launch {
            val endpointId = vm.settings.ensurePushEndpointId()
            runCatching {
                context.startActivity(
                    UnifiedPush.buildRegisterIntent(
                        pkg, endpointId, context.packageName, UnifiedPush.APP_NAME_FALLBACK
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure {
                Toast.makeText(context, R.string.push_register_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.push_settings_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge
                )
                Switch(checked = pushEnabled, onCheckedChange = { v ->
                    scope.launch {
                        vm.settings.setPushEnabled(v)
                        if (v) {
                            // Уже выбранный дистрибьютор — пере-регистрируем endpoint.
                            vm.settings.pushDistributor.first()?.let(::startRegister)
                        } else {
                            // Best-effort: гасим регистрацию на сервере, локальные данные стираем.
                            vm.settings.pushRegistrationId.first()
                                ?.let { vm.api.deletePushRegistration(it) }
                            vm.settings.clearPush()
                        }
                    }
                })
            }
            Text(
                stringResource(R.string.push_settings_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (pushEnabled) {
                val status = when {
                    registrationId != null -> stringResource(R.string.push_status_registered)
                    endpointUrl != null -> stringResource(R.string.push_status_pending)
                    else -> stringResource(R.string.push_status_none)
                }
                Text(status, style = MaterialTheme.typography.bodyMedium)
                if (distributors.isEmpty()) {
                    Text(
                        stringResource(R.string.push_distributor_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        stringResource(R.string.push_distributor_select),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        distributors.take(6).forEach { (label, pkg) ->
                            OutlinedButton(onClick = {
                                scope.launch { vm.settings.setPushDistributor(pkg) }
                                startRegister(pkg)
                            }) {
                                Text(label)
                            }
                        }
                    }
                }
            }
        }
    }
}