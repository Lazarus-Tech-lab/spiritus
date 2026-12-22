package ru.spiritus.android.legacy

import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.legacy.theme.SpiritusTheme

/**
 * Временный мост (#253): экран, ещё не перенесённый на View, показывается внутри нового
 * навигатора через ComposeView. По мере переноса ветки [legacyScreen] удаляются;
 * когда их не останется — пакет legacy и Compose удаляются целиком.
 */
class LegacyScreen(
    override val dest: Dest?,
    private val content: @Composable (vm: MainViewModel, nav: LegacyNav) -> Unit,
) : AppScreen() {
    override fun build(): View = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
        val nav = object : LegacyNav {
            override fun push(dest: Dest) = open(dest)
            override fun pop() = close()
            override fun replaceRoot(dest: Dest) = app.replaceRoot(dest)
            override fun clearToMain() = app.clearToMain()
            override fun certDetails() = app.showCertDetails()
            override fun checkUpdates() = app.checkUpdates()
            override fun replaceSelf(dest: Dest) = app.replace(this@LegacyScreen, dest)
        }
        setContent { LegacyTheme(vm) { content(vm, nav) } }
    }
}

interface LegacyNav {
    fun push(dest: Dest)
    fun pop()
    fun replaceRoot(dest: Dest)
    fun clearToMain()
    fun certDetails()
    fun checkUpdates()
    /** Заменить текущий экран другим (поиск по чату → чат с подсветкой). */
    fun replaceSelf(dest: Dest)
}

@Composable
fun LegacyTheme(vm: MainViewModel, content: @Composable () -> Unit) {
    val palette by vm.themePalette.collectAsState()
    val mode by vm.themeMode.collectAsState()
    val night by vm.nightSchedule.collectAsState()
    val scale by vm.textScale.collectAsState()
    SpiritusTheme(palette, mode, night.first, night.second, scale) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
    }
}

/** Экран для места назначения, ещё живущий на Compose; null — уже перенесён на View. */
fun legacyScreen(dest: Dest): AppScreen? = when (dest) {
    is Dest.Chat -> LegacyScreen(dest) { vm, nav ->
        ChatScreen(
            vm = vm, chatId = dest.chatId, highlightMessageId = dest.highlightId,
            onBack = nav::pop,
            onOpenInfo = { nav.push(Dest.ChatInfo(dest.chatId)) },
            onOpenComments = { postId, preview -> nav.push(Dest.Comments(dest.chatId, postId, preview)) },
            onOpenUser = { nav.push(Dest.UserProfile(it)) },
            onSearchInChat = { nav.push(Dest.SearchInChat(dest.chatId)) },
            onSearchQuery = { q -> nav.push(Dest.SearchInChat(dest.chatId, q)) },
            onForward = { ids -> nav.push(Dest.ForwardPicker(dest.chatId, ids)) },
            onOpenStickerPack = { nav.push(Dest.StickerPack(it)) },
            initialShare = LegacyShare.takeFor(dest.chatId),
            onShareConsumed = {},
        )
    }
    is Dest.ChatInfo -> LegacyScreen(dest) { vm, nav ->
        ChatInfoScreen(vm, dest.chatId, nav::pop, { nav.push(Dest.UserProfile(it)) }, { nav.push(Dest.SearchInChat(it)) })
    }
    is Dest.Comments -> LegacyScreen(dest) { vm, nav ->
        CommentsScreen(vm, dest.chatId, dest.postId, dest.postPreview, nav::pop) { nav.push(Dest.UserProfile(it)) }
    }
    is Dest.UserProfile -> LegacyScreen(dest) { vm, nav ->
        UserProfileScreen(vm, dest.userId, nav::pop, { nav.replaceRoot(Dest.Chat(it)) }, { nav.push(Dest.SearchInChat(it)) })
    }
    Dest.CreateGroup -> LegacyScreen(dest) { vm, nav ->
        CreateChatScreen(vm, "GROUP", nav::pop) { nav.replaceRoot(Dest.Chat(it)) }
    }
    Dest.CreateChannel -> LegacyScreen(dest) { vm, nav ->
        CreateChatScreen(vm, "CHANNEL", nav::pop) { nav.replaceRoot(Dest.Chat(it)) }
    }
    Dest.Folders -> LegacyScreen(dest) { vm, nav -> FoldersScreen(vm, nav::pop) }
    Dest.Sessions -> LegacyScreen(dest) { vm, nav -> SessionsScreen(vm, nav::pop) { nav.clearToMain() } }
    Dest.Admin -> LegacyScreen(dest) { vm, nav -> AdminScreen(vm, nav::pop) }
    Dest.ThemePicker -> LegacyScreen(dest) { vm, nav -> ThemePickerScreen(vm, nav::pop) }
    Dest.LanguagePicker -> LegacyScreen(dest) { vm, nav -> LanguagePickerScreen(vm, nav::pop) }
    Dest.Permissions -> LegacyScreen(dest) { vm, nav -> PermissionsHostScreen(vm, nav::pop) }
    Dest.ServerManage -> LegacyScreen(dest) { vm, nav ->
        ServerManageHostScreen(vm, nav::pop, nav::certDetails) { nav.clearToMain() }
    }
    is Dest.SearchInChat -> LegacyScreen(dest) { vm, nav ->
        SearchInChatScreen(vm, dest.chatId, nav::pop, { id -> nav.replaceSelf(Dest.Chat(dest.chatId, id)) }, dest.query)
    }
    Dest.Stickers -> LegacyScreen(dest) { vm, nav -> StickersScreen(vm, nav::pop) { nav.push(Dest.StickerPack(it)) } }
    is Dest.StickerPack -> LegacyScreen(dest) { vm, nav ->
        StickerPackScreen(vm, dest.packId, nav::pop) { nav.push(Dest.StickerEditor(dest.packId)) }
    }
    is Dest.StickerEditor -> LegacyScreen(dest) { vm, nav -> StickerEditorScreen(vm, dest.packId, nav::pop) }
    Dest.GlobalSearch -> LegacyScreen(dest) { vm, nav ->
        GlobalSearchScreen(vm, nav::pop, { nav.push(Dest.Chat(it)) }, { nav.push(Dest.UserProfile(it)) })
    }
    Dest.Notifications -> LegacyScreen(dest) { vm, nav -> NotificationSettingsScreen(vm, nav::pop) }
    Dest.DataStorage -> LegacyScreen(dest) { vm, nav -> DataStorageScreen(vm, nav::pop) }
    Dest.AutoDownload -> LegacyScreen(dest) { vm, nav -> AutoDownloadSettingsScreen(vm, nav::pop) }
    Dest.EditProfile -> LegacyScreen(dest) { vm, nav -> EditProfileScreen(vm, nav::pop) }
    is Dest.ForwardPicker -> LegacyScreen(dest) { vm, nav ->
        ForwardPickerScreen(vm, dest.sourceMessageIds, nav::pop) { target -> nav.replaceRoot(Dest.Chat(target)) }
    }
    Dest.SharePicker -> LegacyScreen(dest) { vm, nav ->
        val share = LegacyShare.pending
        if (share != null) SharePickerScreen(vm, share, onBack = { LegacyShare.pending = null; nav.pop() }) { chatId ->
            LegacyShare.target = chatId to share
            LegacyShare.pending = null
            nav.replaceRoot(Dest.Chat(chatId))
        }
    }
    Dest.NewChat -> LegacyScreen(dest) { vm, nav ->
        NewChatScreen(vm, nav::pop, { nav.push(Dest.UserProfile(it)) }, { nav.push(Dest.CreateGroup) }, { nav.push(Dest.CreateChannel) })
    }
    Dest.Main, Dest.ReactionSettings -> null
}

/** «Поделиться» из другого приложения: ждёт выбора чата, потом отдаётся экрану чата. */
object LegacyShare {
    var pending: SharePayload? = null
    var target: Pair<String, SharePayload>? = null
    fun takeFor(chatId: String): SharePayload? = target?.takeIf { it.first == chatId }?.second.also { if (it != null) target = null }
}

/** Диалоги уровня приложения, ещё живущие на Compose: обновление, сертификат, разрешение на уведомления. */
fun legacyOverlay(
    context: android.content.Context,
    vm: MainViewModel,
    updateState: AppUpdateState,
    certDetails: kotlinx.coroutines.flow.MutableStateFlow<Boolean>,
): View = ComposeView(context).apply {
    setContent {
        val palette by vm.themePalette.collectAsState()
        val mode by vm.themeMode.collectAsState()
        val night by vm.nightSchedule.collectAsState()
        val loggedIn by vm.isLoggedIn.collectAsState()
        val server by vm.currentServer.collectAsState()
        val showCert by certDetails.collectAsState()
        // Только окна диалогов — без фона, поэтому оверлей не перекрывает экраны.
        SpiritusTheme(palette, mode, night.first, night.second) {
            AppUpdateDialog(updateState)
            if (loggedIn) NotificationPermissionPrompt()
            val s = server
            if (showCert && s != null) CertDetailsDialog(vm, s) { certDetails.value = false }
        }
    }
}

// ---------- Экраны до входа (временно на Compose) ----------

fun legacyServerScreen(showBack: Boolean, onReady: () -> Unit, onBack: () -> Unit): AppScreen =
    LegacyScreen(null) { vm, _ -> ServerScreen(vm = vm, onServerReady = onReady, showBack = showBack, onBack = onBack) }

fun legacyWelcomeScreen(onStart: () -> Unit): AppScreen =
    LegacyScreen(null) { vm, _ -> WelcomeScreen(vm = vm, onStart = onStart) }

fun legacyAuthScreen(onChangeServer: () -> Unit, onCertProblems: () -> Unit): AppScreen =
    LegacyScreen(null) { vm, _ -> AuthScreen(vm = vm, onChangeServer = onChangeServer, onCertProblems = onCertProblems) }
