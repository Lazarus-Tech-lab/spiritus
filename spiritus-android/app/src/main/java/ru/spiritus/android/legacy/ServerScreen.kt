package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.ServerConfig
import ru.spiritus.android.legacy.components.ConfirmDialog
import java.net.URI
import java.util.UUID

fun normalizeServerUrl(raw: String): String? {
    var url = raw.trim()
    if (url.isEmpty()) return null
    if (!url.contains("://")) {
        val hostPart = url.substringBefore('/')
        url = if (hostPart.contains("localhost") || hostPart.firstOrNull()?.isDigit() == true ||
            hostPart.contains(':') || !hostPart.contains('.')
        ) {
            "http://$url"
        } else {
            "https://$url"
        }
    }
    url = url.trimEnd('/')
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.host.isNullOrBlank()) return null
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    // drop any path beyond the origin: users paste the origin
    val portPart = if (uri.port > 0) ":${uri.port}" else ""
    return "${uri.scheme.lowercase()}://${uri.host}$portPart"
}

@Composable
fun ServerScreen(
    vm: MainViewModel,
    onServerReady: () -> Unit,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val servers by vm.servers.collectAsState()
    val currentServer by vm.currentServer.collectAsState()
    val certInfos by vm.api.certMonitor.infos.collectAsState()

    var apiUrl by remember { mutableStateOf("") }
    // SSE is always served from the same origin as the API in production
    // deployments (behind NGINX), so there is no separate SSE setting.
    var editingId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var unreachable by remember { mutableStateOf(false) }
    var pendingServer by remember { mutableStateOf<ServerConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerConfig?>(null) }

    fun certProblems(server: ServerConfig) =
        vm.api.certMonitor.problemsForUrl(server.apiUrl) +
            vm.api.certMonitor.problemsForUrl(server.sseUrl)

    fun applyServer(server: ServerConfig) {
        scope.launch {
            vm.upsertServer(server)
            vm.selectServer(server)
            onServerReady()
        }
    }

    fun connect(saveAnyway: Boolean) {
        val normalizedApi = normalizeServerUrl(apiUrl)
        if (normalizedApi == null) {
            errorText = context.getString(R.string.server_invalid_url)
            unreachable = false
            return
        }
        val normalizedSse = normalizedApi
        errorText = null
        unreachable = false
        val server = ServerConfig(
            id = editingId ?: UUID.randomUUID().toString(),
            apiUrl = normalizedApi,
            sseUrl = normalizedSse
        )
        pendingServer = server
        if (saveAnyway) {
            applyServer(server)
            return
        }
        busy = true
        scope.launch {
            val ok = runCatching { vm.probeServer(normalizedApi) }.getOrDefault(false)
            busy = false
            if (ok) {
                applyServer(server)
            } else {
                unreachable = true
                errorText = context.getString(R.string.server_unreachable)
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
            Text(stringResource(R.string.server_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.server_subtitle), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (servers.isNotEmpty()) {
                Text(stringResource(R.string.server_saved), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                for (server in servers) {
                    val isCurrent = currentServer?.id == server.id
                    val problems = certProblems(server)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        vm.selectServer(server)
                                        onServerReady()
                                    }
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(server.hostLabel(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(server.apiUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (isCurrent) {
                                    Text(stringResource(R.string.server_current), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            if (problems.isNotEmpty()) {
                                Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            } else if (certInfos.values.any { it.host.isNotBlank() }) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = {
                                editingId = server.id
                                apiUrl = server.apiUrl
                                errorText = null
                                unreachable = false
                            }) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.server_edit_title)) }
                            IconButton(onClick = { deleteTarget = server }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete))
                            }
                        }
                    }
                }
            }

            Text(
                stringResource(if (editingId != null) R.string.server_edit_title else R.string.server_add_title),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = apiUrl, onValueChange = { apiUrl = it; errorText = null; unreachable = false },
                label = { Text(stringResource(R.string.server_api_url)) },
                placeholder = { Text(stringResource(R.string.server_api_url_hint)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedButton(
                onClick = {
                    apiUrl = "http://10.0.2.2:8080"
                    errorText = null
                    unreachable = false
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.server_emulator_preset)) }

            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            Button(
                onClick = { connect(saveAnyway = false) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.server_connect))
            }
            if (unreachable && pendingServer != null) {
                OutlinedButton(
                    onClick = { connect(saveAnyway = true) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(stringResource(R.string.server_connect)) }
            }
            if (showBack && onBack != null) {
                TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.common_back))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            text = stringResource(R.string.server_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                scope.launch { vm.deleteServer(target) }
                deleteTarget = null
                if (editingId == target.id) {
                    editingId = null
                    apiUrl = ""
                }
            },
            onDismiss = { deleteTarget = null }
        )
    }
}
