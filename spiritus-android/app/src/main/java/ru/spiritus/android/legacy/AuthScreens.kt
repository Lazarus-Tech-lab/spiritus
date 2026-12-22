package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.ApiException
import ru.spiritus.android.legacy.components.apiErrorText

@Composable
fun AuthScreen(
    vm: MainViewModel,
    onChangeServer: () -> Unit,
    onCertProblems: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentServer by vm.currentServer.collectAsState()
    val certInfos by vm.api.certMonitor.infos.collectAsState()

    var isRegister by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf(vm.deviceName) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val server = currentServer
    val problems = server?.let {
        vm.api.certMonitor.problemsForUrl(it.apiUrl) + vm.api.certMonitor.problemsForUrl(it.sseUrl)
    } ?: emptySet()
    val cleartext = server?.let { vm.api.certMonitor.isCleartext(it.apiUrl) } ?: false

    fun submit() {
        if (username.isBlank() || password.isBlank() || (isRegister && displayName.isBlank())) return
        busy = true
        error = null
        scope.launch {
            val result = if (isRegister) {
                vm.register(username, displayName, password, deviceName)
            } else {
                vm.login(username, password, deviceName)
            }
            busy = false
            result.exceptionOrNull()?.let { e ->
                error = if (e is ApiException && e.status == 401 && !isRegister) {
                    context.getString(R.string.auth_wrong_credentials)
                } else {
                    apiErrorText(context, e)
                }
            }
        }
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(
                stringResource(if (isRegister) R.string.auth_register_title else R.string.auth_login_title),
                style = MaterialTheme.typography.titleLarge
            )

            if (server != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        server.hostLabel(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (problems.isNotEmpty() || cleartext) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (problems.isNotEmpty() || cleartext) {
                        IconButton(onClick = onCertProblems) {
                            Icon(Icons.Filled.Warning, contentDescription = stringResource(R.string.cert_details), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = onChangeServer) { Text(stringResource(R.string.settings_server)) }
                }
            }

            OutlinedTextField(
                value = username, onValueChange = { username = it; error = null },
                label = { Text(stringResource(R.string.common_username)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            if (isRegister) {
                OutlinedTextField(
                    value = displayName, onValueChange = { displayName = it; error = null },
                    label = { Text(stringResource(R.string.auth_display_name)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true
                )
            }
            OutlinedTextField(
                value = password, onValueChange = { password = it; error = null },
                label = { Text(stringResource(R.string.auth_password)) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = deviceName, onValueChange = { deviceName = it },
                label = { Text(stringResource(R.string.auth_device_name)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )

            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = { submit() },
                enabled = !busy && username.isNotBlank() && password.isNotBlank() &&
                    (!isRegister || displayName.isNotBlank()),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(if (isRegister) R.string.auth_register_btn else R.string.auth_login_btn))
            }
            TextButton(
                onClick = { isRegister = !isRegister; error = null },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(if (isRegister) R.string.auth_to_login else R.string.auth_to_register)) }

            Spacer(Modifier.height(8.dp))
            // keep the cert flow referenced so recomposition tracks it
            @Suppress("UNUSED_EXPRESSION") certInfos
        }
    }
}
