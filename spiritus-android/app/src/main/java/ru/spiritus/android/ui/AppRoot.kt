@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.launch
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import ru.spiritus.android.data.CertMonitor
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.rememberLocale
import ru.spiritus.android.ui.theme.SpiritusTheme
import java.util.Locale

sealed interface Dest {
    data object Main : Dest
    data class Chat(val chatId: String, val highlightId: String? = null) : Dest
    data object SharePicker : Dest
    data class ChatInfo(val chatId: String) : Dest
    data class Comments(val chatId: String, val postId: String, val postPreview: String?) : Dest
    data class UserProfile(val userId: String) : Dest
    data object NewChat : Dest
    data object CreateGroup : Dest
    data object CreateChannel : Dest
    data object Folders : Dest
    data object Sessions : Dest
    data object Admin : Dest
    data object ThemePicker : Dest
    data object LanguagePicker : Dest
    data object Permissions : Dest
    data object ServerManage : Dest
    data class SearchInChat(val chatId: String, val query: String = "") : Dest
    data class ForwardPicker(val sourceChatId: String, val sourceMessageIds: List<String>) : Dest
    data object Stickers : Dest
    data object GlobalSearch : Dest
    data object Notifications : Dest
    data object DataStorage : Dest
    /** #24: автозагрузка фото/видео/файлов по Wi-Fi и мобильной сети + лимит размера. */
    data object AutoDownload : Dest
    data object EditProfile : Dest
    data class StickerPack(val packId: String) : Dest
    /** #13: редактор стикера — обрезка, ластик, обводка, подпись, экспорт в 512×512 WebP. */
    data class StickerEditor(val packId: String) : Dest
}

@Composable
fun AppRoot() {
    val vm: MainViewModel = viewModel()
    // Presence (#93): «в сети» только пока экран на переднем плане. Фоновый SSE-демон
    // продолжает слушать сообщения, но больше не держит online.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.onAppForeground()
                Lifecycle.Event.ON_STOP -> vm.onAppBackground()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val themePalette by vm.themePalette.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val nightSchedule by vm.nightSchedule.collectAsState()
    val language by vm.language.collectAsState()

    // Recreate the activity when the language changes so resources reload.
    val activity = LocalContext.current as? MainActivity
    var initialLanguage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(language) {
        val initial = initialLanguage
        if (initial == null) {
            initialLanguage = language
        } else if (initial != language) {
            initialLanguage = language
            activity?.recreate()
        }
    }

    val textScale by vm.textScale.collectAsState()
    // #127: единое состояние диалога обновления — авто-проверка и ручная проверка из настроек.
    val context = LocalContext.current
    val updateState = remember { AppUpdateState(context.applicationContext) }
    SpiritusTheme(themePalette, themeMode, nightSchedule.first, nightSchedule.second, textScale) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AppContent(vm, activity, onCheckUpdates = updateState::requestManualCheck)
            AppUpdateDialog(updateState)
        }
    }
}

@Composable
private fun AppContent(vm: MainViewModel, activity: MainActivity?, onCheckUpdates: () -> Unit) {
    val ready by vm.ready.collectAsState()
    val onboardingDone by vm.onboardingDone.collectAsState()
    val currentServer by vm.currentServer.collectAsState()
    val loggedIn by vm.isLoggedIn.collectAsState()
    val scope = rememberCoroutineScope()

    if (!ready) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator()
            Text(stringResource(R.string.common_loading), modifier = Modifier.padding(top = 16.dp))
        }
        return
    }

    // Онбординг с запросом всех разрешений убран (ROADMAP 3.1): разрешения спрашиваются
    // в момент действия, уведомления — после входа. Флаг ставим сразу (от него зависит демон).
    LaunchedEffect(onboardingDone) { if (!onboardingDone) vm.completeOnboarding() }

    var showServerPicker by remember { mutableStateOf(false) }
    var showCertDetails by remember { mutableStateOf(false) }

    if (currentServer == null || showServerPicker) {
        ServerScreen(
            vm = vm,
            onServerReady = { showServerPicker = false },
            showBack = showServerPicker && currentServer != null,
            onBack = { showServerPicker = false }
        )
        return
    }

    var welcomeDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (!loggedIn) {
        if (!welcomeDone) {
            WelcomeScreen(vm = vm, onStart = { welcomeDone = true })
            return
        }
        AuthScreen(
            vm = vm,
            onChangeServer = { showServerPicker = true },
            onCertProblems = { showCertDetails = true }
        )
        if (showCertDetails) {
            CertDetailsDialog(vm, currentServer!!) { showCertDetails = false }
        }
        return
    }

    // #41: rememberSaveable + Saver — стек навигации и вкладка переживают поворот экрана.
    val nav = androidx.compose.runtime.saveable.rememberSaveable(saver = MainNavStateSaver) { MainNavState() }
    val backstack = nav.backstack
    fun push(dest: Dest) { nav.push(dest) }
    fun pop() { nav.pop() }
    fun replaceRoot(dest: Dest) { nav.replaceRoot(dest) }

    // System back unwinds one step at a time (inner handlers for drawer,
    // emoji panel, recording run first, LIFO); only at the clean root
    // (chat list tab) it backgrounds the app instead of finishing it.
    BackHandler(enabled = true) {
        if (nav.handleBack() == BackResult.AT_ROOT) {
            activity?.moveTaskToBack(true) ?: activity?.finish()
        }
    }

    val currentDest = backstack.last()
    LaunchedEffect(currentDest) {
        vm.setOpenChat((currentDest as? Dest.Chat)?.chatId)
    }
    // Тап по уведомлению: подписываемся на ЗНАЧЕНИЕ pendingChatId, чтобы эффект
    // перезапускался и при onNewIntent (приложение уже запущено), а не только
    // при холодном старте.
    val pendingChatId = activity?.pendingChatId?.collectAsState()?.value
    LaunchedEffect(pendingChatId, loggedIn) {
        if (!pendingChatId.isNullOrBlank() && loggedIn) {
            replaceRoot(Dest.Chat(pendingChatId))
            activity?.pendingChatId?.value = null
        }
    }
    // «Поделиться» из другого приложения → выбор чата → чат с превью.
    val pendingShare = activity?.pendingShare?.collectAsState()?.value
    var shareTarget by remember { mutableStateOf<Pair<String, SharePayload>?>(null) }
    LaunchedEffect(pendingShare, loggedIn) {
        if (pendingShare != null && loggedIn && backstack.lastOrNull() != Dest.SharePicker) push(Dest.SharePicker)
    }
    NotificationPermissionPrompt()

    Column(modifier = Modifier.fillMaxSize()) {
        CertWarningBanner(vm)
        CertConfirmDialog(vm)
        Column(modifier = Modifier.weight(1f)) {
            // #213: свайп вправо из чата — назад в ленту; предыдущий экран рисуется под чатом.
            val renderDest: @Composable (Dest) -> Unit = { d ->
            when (val dest = d) {
                is Dest.Main -> MainTabsScreen(
                    vm = vm,
                    tab = nav.tab,
                    onTabChange = { nav.selectTab(it) },
                    onOpenChat = { push(Dest.Chat(it)) },
                    onOpenUser = { push(Dest.UserProfile(it)) },
                    onNewChat = { push(Dest.NewChat) },
                    onCreateGroup = { push(Dest.CreateGroup) },
                    onCreateChannel = { push(Dest.CreateChannel) },
                    onOpenFolders = { push(Dest.Folders) },
                    onOpenSessions = { push(Dest.Sessions) },
                    onOpenAdmin = { push(Dest.Admin) },
                    onOpenTheme = { push(Dest.ThemePicker) },
                    onOpenLanguage = { push(Dest.LanguagePicker) },
                    onOpenPermissions = { push(Dest.Permissions) },
                    onOpenServers = { push(Dest.ServerManage) },
                    onCertDetails = { showCertDetails = true },
                    onOpenStickers = { push(Dest.Stickers) },
                    onGlobalSearch = { push(Dest.GlobalSearch) },
                    onOpenNotifications = { push(Dest.Notifications) },
                    onOpenData = { push(Dest.DataStorage) },
                    onOpenAutoDownload = { push(Dest.AutoDownload) },
                    onOpenEditProfile = { push(Dest.EditProfile) },
                    onCheckUpdates = onCheckUpdates
                )
                is Dest.Chat -> ChatScreen(
                    vm = vm,
                    chatId = dest.chatId,
                    highlightMessageId = dest.highlightId,
                    onBack = { pop() },
                    onOpenInfo = { push(Dest.ChatInfo(dest.chatId)) },
                    onOpenComments = { postId, preview -> push(Dest.Comments(dest.chatId, postId, preview)) },
                    onOpenUser = { push(Dest.UserProfile(it)) },
                    onSearchInChat = { push(Dest.SearchInChat(dest.chatId)) },
                    onSearchQuery = { q -> push(Dest.SearchInChat(dest.chatId, q)) },
                    onForward = { msgIds -> push(Dest.ForwardPicker(dest.chatId, msgIds)) },
                    onOpenStickerPack = { push(Dest.StickerPack(it)) },
                    initialShare = shareTarget?.takeIf { it.first == dest.chatId }?.second,
                    onShareConsumed = { shareTarget = null }
                )
                is Dest.SharePicker -> {
                    val share = pendingShare
                    if (share == null) {
                        LaunchedEffect(Unit) { pop() }
                    } else {
                        SharePickerScreen(
                            vm = vm, share = share,
                            onBack = { activity?.pendingShare?.value = null; pop() },
                            onPick = { chatId ->
                                shareTarget = chatId to share
                                activity?.pendingShare?.value = null
                                replaceRoot(Dest.Chat(chatId))
                            }
                        )
                    }
                }
                is Dest.ChatInfo -> ChatInfoScreen(
                    vm = vm, chatId = dest.chatId, onBack = { pop() },
                    onOpenUser = { push(Dest.UserProfile(it)) },
                    onSearchInChat = { push(Dest.SearchInChat(it)) }
                )
                is Dest.Comments -> CommentsScreen(
                    vm = vm, chatId = dest.chatId, postId = dest.postId, postPreview = dest.postPreview,
                    onBack = { pop() }, onOpenUser = { push(Dest.UserProfile(it)) }
                )
                is Dest.UserProfile -> UserProfileScreen(
                    vm = vm, userId = dest.userId, onBack = { pop() },
                    onOpenChat = { chatId -> replaceRoot(Dest.Chat(chatId)) },
                    onSearchInChat = { chatId -> push(Dest.SearchInChat(chatId)) }
                )
                is Dest.NewChat -> NewChatScreen(
                    vm = vm, onBack = { pop() },
                    onOpenUser = { push(Dest.UserProfile(it)) },
                    onCreateGroup = { push(Dest.CreateGroup) },
                    onCreateChannel = { push(Dest.CreateChannel) }
                )
                is Dest.CreateGroup -> CreateChatScreen(
                    vm = vm, type = "GROUP", onBack = { pop() },
                    onCreated = { chatId -> replaceRoot(Dest.Chat(chatId)) }
                )
                is Dest.CreateChannel -> CreateChatScreen(
                    vm = vm, type = "CHANNEL", onBack = { pop() },
                    onCreated = { chatId -> replaceRoot(Dest.Chat(chatId)) }
                )
                is Dest.Folders -> FoldersScreen(vm = vm, onBack = { pop() })
                is Dest.Sessions -> SessionsScreen(vm = vm, onBack = { pop() }, onLoggedOut = {
                    nav.clearToMain()
                })
                is Dest.Admin -> AdminScreen(vm = vm, onBack = { pop() })
                is Dest.ThemePicker -> ThemePickerScreen(vm = vm, onBack = { pop() })
                is Dest.LanguagePicker -> LanguagePickerScreen(vm = vm, onBack = { pop() })
                is Dest.Permissions -> PermissionsHostScreen(vm = vm, onBack = { pop() })
                is Dest.ServerManage -> ServerManageHostScreen(
                    vm = vm, onBack = { pop() },
                    onCertDetails = { showCertDetails = true },
                    onServerSwitched = {
                        nav.clearToMain()
                    }
                )
                is Dest.SearchInChat -> SearchInChatScreen(
                    vm = vm, chatId = dest.chatId, onBack = { pop() }, initialQuery = dest.query,
                    onJump = { messageId ->
                        pop()
                        val top = backstack.lastOrNull()
                        if (top is Dest.Chat && top.chatId == dest.chatId) {
                            backstack[backstack.lastIndex] = Dest.Chat(dest.chatId, messageId)
                        } else {
                            push(Dest.Chat(dest.chatId, messageId))
                        }
                    }
                )
                is Dest.Stickers -> StickersScreen(
                    vm = vm, onBack = { pop() },
                    onOpenPack = { push(Dest.StickerPack(it)) }
                )
                is Dest.StickerPack -> StickerPackScreen(
                    vm = vm, packId = dest.packId, onBack = { pop() },
                    onOpenEditor = { push(Dest.StickerEditor(dest.packId)) }
                )
                is Dest.StickerEditor -> StickerEditorScreen(
                    vm = vm, packId = dest.packId, onBack = { pop() }
                )
                is Dest.GlobalSearch -> GlobalSearchScreen(
                    vm = vm, onBack = { pop() },
                    onOpenChat = { push(Dest.Chat(it)) },
                    onOpenUser = { push(Dest.UserProfile(it)) }
                )
                is Dest.Notifications -> NotificationSettingsScreen(vm = vm, onBack = { pop() })
                is Dest.DataStorage -> DataStorageScreen(vm = vm, onBack = { pop() })
                is Dest.AutoDownload -> AutoDownloadSettingsScreen(vm = vm, onBack = { pop() })
                is Dest.EditProfile -> EditProfileScreen(vm = vm, onBack = { pop() })
                is Dest.ForwardPicker -> ForwardPickerScreen(
                    vm = vm, sourceMessageIds = dest.sourceMessageIds,
                    onBack = { pop() },
                    onForwarded = { targetChatId ->
                        pop()
                        scope.launch { /* chat screen refreshes via SSE/poll */ }
                        replaceRoot(Dest.Chat(targetChatId))
                    }
                )
            }
            }
            val previousDest = backstack.getOrNull(backstack.lastIndex - 1)
            SwipeBackHost(
                enabled = currentDest is Dest.Chat && previousDest != null,
                current = currentDest,
                previous = previousDest,
                onBack = { pop() },
                content = renderDest
            )
        }
    }

    if (showCertDetails && currentServer != null) {
        CertDetailsDialog(vm, currentServer!!) { showCertDetails = false }
    }
}

@Composable
private fun CertWarningBanner(vm: MainViewModel) {
    val context = LocalContext.current
    val server by vm.currentServer.collectAsState()
    val infos by vm.api.certMonitor.infos.collectAsState()
    val s = server ?: return
    val problems = vm.api.certMonitor.problemsForUrl(s.apiUrl) +
        vm.api.certMonitor.problemsForUrl(s.sseUrl)
    val cleartext = vm.api.certMonitor.isCleartext(s.apiUrl) ||
        vm.api.certMonitor.isCleartext(s.sseUrl)
    if (problems.isEmpty() && !cleartext) return
    // Dismissal is remembered per server + problem signature (fingerprint),
    // so the banner returns only when the certificate actually changes.
    val signature = (problems.sortedBy { it.name }.joinToString(",") +
        "|" + (vm.api.certMonitor.infoForUrl(s.apiUrl)?.fingerprintSha256 ?: "") +
        "|" + (vm.api.certMonitor.infoForUrl(s.sseUrl)?.fingerprintSha256 ?: "") +
        "|" + if (cleartext) "http" else "tls")
    val prefs = remember { context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE) }
    var dismissed by remember(s.id, signature) {
        mutableStateOf(prefs.getString("cert_dismissed_${s.id}", null) == signature)
    }
    if (dismissed) return
    var expanded by remember { mutableStateOf(false) }
    @Suppress("UNUSED_EXPRESSION") infos
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
        Text(
            text = if (cleartext && problems.isEmpty()) stringResource(R.string.cert_http_banner_text)
            else stringResource(R.string.cert_banner_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.cert_details)) }
        IconButton(onClick = {
            prefs.edit().putString("cert_dismissed_${s.id}", signature).apply()
            dismissed = true
        }) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.Close,
                contentDescription = stringResource(R.string.cert_dismiss),
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
    if (expanded) {
        CertDetailsDialog(vm, s) { expanded = false }
    }
}

@Composable
fun CertDetailsDialog(vm: MainViewModel, server: ru.spiritus.android.core.ServerConfig, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var rechecking by remember { mutableStateOf(false) }
    val infos by vm.api.certMonitor.infos.collectAsState()
    val locale = rememberLocale()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cert_details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (url in listOf(server.apiUrl, server.sseUrl).distinct()) {
                    val info = vm.api.certMonitor.infoForUrl(url)
                    Text(
                        "${stringResource(R.string.cert_server)}: $url",
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (vm.api.certMonitor.isCleartext(url)) {
                        Text(
                            stringResource(R.string.cert_http_banner_text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (info == null) {
                        Text(stringResource(R.string.cert_not_checked), style = MaterialTheme.typography.bodyMedium)
                    } else if (info.isValid) {
                        Text(
                            stringResource(if (info.pinned) R.string.cert_pinned_valid else R.string.cert_valid),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (info.pinned) {
                            Text(
                                "${stringResource(R.string.cert_fingerprint)}: ${info.fingerprintSha256}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        for (p in info.problems) {
                            Text(
                                "• " + stringResource(problemLabelRes(p)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text("${stringResource(R.string.cert_subject)}: ${info.subject}", style = MaterialTheme.typography.bodySmall)
                        Text("${stringResource(R.string.cert_issuer)}: ${info.issuer}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${stringResource(R.string.cert_valid_from)}: ${formatFullDateTime(instantOf(info.notBeforeEpochMs), locale)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "${stringResource(R.string.cert_valid_until)}: ${formatFullDateTime(instantOf(info.notAfterEpochMs), locale)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "${stringResource(R.string.cert_fingerprint)}: ${info.fingerprintSha256}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (CertMonitor.Problem.PIN_MISMATCH in info.problems) {
                            Text(
                                stringResource(R.string.cert_pin_mismatch_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = {
                                vm.api.certMonitor.forgetPin(url)
                                rechecking = true
                                scope.launch {
                                    vm.probeServer(url)
                                    rechecking = false
                                }
                            }) { Text(stringResource(R.string.cert_forget_pin)) }
                        }
                    }
                }
                @Suppress("UNUSED_EXPRESSION") infos
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    rechecking = true
                    scope.launch {
                        vm.probeServer(server.apiUrl)
                        if (server.sseUrl != server.apiUrl) vm.probeServer(server.sseUrl)
                        rechecking = false
                    }
                },
                enabled = !rechecking
            ) { Text(stringResource(R.string.cert_recheck)) }
        }
    )
}

private fun problemLabelRes(p: CertMonitor.Problem): Int = when (p) {
    CertMonitor.Problem.SELF_SIGNED -> R.string.cert_problem_self_signed
    CertMonitor.Problem.UNTRUSTED -> R.string.cert_problem_untrusted
    CertMonitor.Problem.EXPIRED -> R.string.cert_problem_expired
    CertMonitor.Problem.NOT_YET_VALID -> R.string.cert_problem_not_yet_valid
    CertMonitor.Problem.HOSTNAME_MISMATCH -> R.string.cert_problem_hostname
    CertMonitor.Problem.PIN_MISMATCH -> R.string.cert_problem_pin_mismatch
    CertMonitor.Problem.OTHER -> R.string.cert_problem_other
}

private fun instantOf(epochMs: Long): String =
    java.time.Instant.ofEpochMilli(epochMs).toString()

fun problemText(locale: Locale, p: CertMonitor.Problem): String = when (p) {
    CertMonitor.Problem.SELF_SIGNED -> if (locale.language == "ru") "Самоподписанный сертификат" else "Self-signed certificate"
    CertMonitor.Problem.UNTRUSTED -> if (locale.language == "ru") "Цепочка не вызывает доверия" else "Untrusted certificate chain"
    CertMonitor.Problem.EXPIRED -> if (locale.language == "ru") "Сертификат истёк" else "Certificate expired"
    CertMonitor.Problem.NOT_YET_VALID -> if (locale.language == "ru") "Сертификат ещё не действует" else "Certificate not yet valid"
    CertMonitor.Problem.HOSTNAME_MISMATCH -> if (locale.language == "ru") "Не совпадает с именем сервера" else "Hostname mismatch"
    CertMonitor.Problem.PIN_MISMATCH -> if (locale.language == "ru") "Сертификат сервера изменился" else "Server certificate has changed"
    CertMonitor.Problem.OTHER -> if (locale.language == "ru") "Ошибка проверки сертификата" else "Certificate verification failed"
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PermissionsHostScreen(vm: MainViewModel, onBack: () -> Unit) {
    androidx.compose.material3.Scaffold(
        topBar = {
            androidx.compose.material3.TopAppBar(
                title = { Text(stringResource(R.string.settings_permissions)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
            PermissionsContent(vm)
        }
    }
}

@Composable
fun ServerManageHostScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onCertDetails: () -> Unit,
    onServerSwitched: () -> Unit
) {
    ServerScreen(
        vm = vm,
        onServerReady = onServerSwitched,
        showBack = true,
        onBack = onBack
    )
}

/**
 * #150: первое подключение к серверу с недоверенным системой сертификатом — пользователь сверяет
 * отпечаток SHA-256 (например, с тем, что владелец сервера прислал отдельно) и решает, доверять ли.
 */
@Composable
private fun CertConfirmDialog(vm: MainViewModel) {
    val pending by vm.api.certMonitor.pendingConfirmation.collectAsState()
    val info = pending ?: return
    val fmt = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
    AlertDialog(
        onDismissRequest = { vm.api.certMonitor.dismissPending() },
        title = { Text(stringResource(R.string.cert_confirm_title)) },
        text = {
            Column {
                Text(stringResource(R.string.cert_confirm_body, "${info.host}:${info.port}"))
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 12.dp))
                Text(stringResource(R.string.cert_confirm_fingerprint), style = MaterialTheme.typography.labelMedium)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        info.fingerprintSha256,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    )
                }
                androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
                Text(
                    stringResource(
                        R.string.cert_confirm_details, info.subject,
                        fmt.format(java.util.Date(info.notBeforeEpochMs)), fmt.format(java.util.Date(info.notAfterEpochMs))
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.api.certMonitor.confirmPending(info) }) {
                Text(stringResource(R.string.cert_confirm_trust))
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.api.certMonitor.dismissPending() }) {
                Text(stringResource(R.string.common_cancel))
            }
        }
    )
}
