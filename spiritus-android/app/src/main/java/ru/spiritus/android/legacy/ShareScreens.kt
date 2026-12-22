package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.spiritus.android.R
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.legacy.components.AvatarCircle
import ru.spiritus.android.legacy.components.EmptyPlaceholder
import ru.spiritus.android.legacy.components.apiErrorText

/** Что прислали через «Поделиться» (ROADMAP 2.3): файлы уже скопированы в кэш приложения. */
data class SharePayload(val uris: List<Uri>, val text: String?)

object ShareIntents {
    fun isShare(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    /** Разбирает ACTION_SEND/SEND_MULTIPLE; вызывать вне главного потока (копирование файлов). */
    fun parse(context: Context, intent: Intent): SharePayload? {
        val streams: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.streamExtra())
            Intent.ACTION_SEND_MULTIPLE -> intent.streamListExtra()
            else -> emptyList()
        }
        val copied = streams.take(10).mapNotNull { MediaCompress.copyToCache(context, it) }
        val text = listOfNotNull(
            intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() && streams.isEmpty() },
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        ).joinToString("\n").ifBlank { null }
        if (copied.isEmpty() && text == null) return null
        return SharePayload(copied, text)
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamExtra(): Uri? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun Intent.streamListExtra(): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
}

/** Выбор чата для «Поделиться»: тап → чат с превью вложений и подписью. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharePickerScreen(
    vm: MainViewModel,
    share: SharePayload,
    onBack: () -> Unit,
    onPick: (chatId: String) -> Unit
) {
    val context = LocalContext.current
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id
    var chats by remember { mutableStateOf<List<ChatResponse>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        try {
            chats = vm.api.chats(null, 100).items.filter { it.canPost }
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.share_title))
                        val subtitle = when {
                            share.uris.isNotEmpty() -> stringResource(R.string.share_files_count, share.uris.size)
                            else -> share.text.orEmpty()
                        }
                        Text(
                            subtitle, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            errorText?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                chats.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chats_empty), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(chats, key = { it.id }) { chat ->
                        val title = if (chat.type == "SELF") stringResource(R.string.chat_saved_messages)
                        else chat.displayTitle(selfId)
                        val other = chat.otherParticipant(selfId)
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(chat.id) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(
                                displayName = title.ifBlank { "?" },
                                avatarUrl = if (chat.type == "DIRECT") other?.avatarUrl?.let { vm.api.absoluteUrl(it) } else null,
                                size = 44.dp,
                                authenticated = false,
                                version = other?.updatedAt
                            )
                            Text(
                                title, modifier = Modifier.padding(start = 14.dp).weight(1f),
                                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Уведомления — единственное разрешение, которое спрашиваем без действия пользователя
 * (ROADMAP 3.1): один раз после входа, с пояснением. Дальше — из настроек.
 */
@Composable
fun NotificationPermissionPrompt() {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE) }
    var show by remember {
        mutableStateOf(
            !AppPermissions.has(context, Manifest.permission.POST_NOTIFICATIONS) &&
                !prefs.getBoolean(KEY_NOTIF_ASKED, false)
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    if (!show) return
    fun done() {
        prefs.edit().putBoolean(KEY_NOTIF_ASKED, true).apply()
        show = false
    }
    AlertDialog(
        onDismissRequest = { done() },
        title = { Text(stringResource(R.string.perm_notifications_title)) },
        text = { Text(stringResource(R.string.perm_notifications_ask)) },
        confirmButton = {
            TextButton(onClick = {
                done()
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text(stringResource(R.string.perm_allow)) }
        },
        dismissButton = { TextButton(onClick = { done() }) { Text(stringResource(R.string.perm_not_now)) } }
    )
}

private const val KEY_NOTIF_ASKED = "notif_perm_asked"
