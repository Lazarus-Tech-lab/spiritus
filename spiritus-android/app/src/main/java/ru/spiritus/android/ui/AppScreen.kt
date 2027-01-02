package ru.spiritus.android.ui

import ru.spiritus.android.ui.kit.Screen
import ru.spiritus.android.ui.kit.ScreenHost

/** Экран приложения: знает своё место назначения (для сохранения стека) и общий [MainViewModel]. */
abstract class AppScreen : Screen() {
    /** Место назначения для восстановления стека; null — экран не восстанавливается. */
    abstract val dest: Dest?

    val app: AppHost get() = host as AppHost
    val vm: MainViewModel get() = app.vm

    /** Открыть место назначения поверх этого экрана (на планшете — в подходящей колонке). */
    fun open(d: Dest) = app.openDest(d, this)
}

/** Возможности приложения для экранов (реализует [App]). */
interface AppHost : ScreenHost {
    val vm: MainViewModel
    fun openDest(dest: Dest, from: Screen?)
    /** Сбросить навигацию к главному экрану и открыть [dest] поверх. */
    fun replaceRoot(dest: Dest)
    fun clearToMain()
    /** Заменить [screen] экраном [dest] (поиск по чату → чат с подсветкой). */
    fun replace(screen: Screen, dest: Dest)
    fun showCertDetails()
    fun checkUpdates()
    /** Показать экран в модальном окне (планшет) или обычным экраном (телефон). */
    fun openModal(dest: Dest, from: Screen?)
    /** Правая панель планшета (вложения чата); null — закрыть. На телефоне — ничего. */
    fun showSidePanel(content: android.view.View?)

    /** Запустить контракт ActivityResult (выбор медиа, камера, файлы) с разовым колбэком. */
    fun <I, O> launch(contract: androidx.activity.result.contract.ActivityResultContract<I, O>, input: I, onResult: (O) -> Unit)

    /**
     * Запросить разрешения в момент действия (ROADMAP 3.1). Отказ навсегда — диалог
     * «Открыть настройки» с текстом [deniedText]. [onResult] — выданы ли (по [isGranted]).
     */
    fun requestPermissions(permissions: Array<String>, deniedText: Int, isGranted: () -> Boolean, onResult: (Boolean) -> Unit)
}

/** Экран для места назначения. */
fun screenFor(dest: Dest): AppScreen = viewScreen(dest)
        ?: error("Нет экрана для $dest")

/** Экраны, уже перенесённые на View (#253). */
fun viewScreen(dest: Dest): AppScreen = when (dest) {
    Dest.Main -> HomeScreen()
    is Dest.Chat -> ru.spiritus.android.ui.chat.ChatScreen(dest.chatId, dest.highlightId, dest.topicId, dest.topicGeneral)
    is Dest.Topics -> ru.spiritus.android.ui.chat.TopicsScreen(dest.chatId)
    Dest.ReactionSettings -> ru.spiritus.android.ui.settings.ReactionSettingsScreen()
    is Dest.ChatBackground -> ru.spiritus.android.ui.settings.ChatBackgroundScreen(dest.chatId, dest.forAll)
    Dest.AvatarPrivacy -> ru.spiritus.android.ui.settings.AvatarPrivacyScreen()
    Dest.CallsPrivacy -> ru.spiritus.android.ui.settings.CallsPrivacyScreen()
    Dest.NowPlayingApps -> ru.spiritus.android.ui.settings.NowPlayingAppsScreen()
    is Dest.CreatePoll -> ru.spiritus.android.ui.chat.CreatePollScreen(dest.chatId)
    is Dest.SecretKeyVerify -> ru.spiritus.android.ui.chat.SecretKeyVerifyScreen(dest.chatId)
    is Dest.InviteLinks -> ru.spiritus.android.ui.profile.InviteLinksScreen(dest.chatId)
    Dest.ThemePicker -> ru.spiritus.android.ui.settings.ThemePickerScreen()
    Dest.Notifications -> ru.spiritus.android.ui.settings.NotificationSettingsScreen()
    Dest.Folders -> ru.spiritus.android.ui.settings.FoldersScreen()
    Dest.ServerManage -> ru.spiritus.android.ui.auth.ServerScreen(showBack = true, onReady = {}, onBack = {})
    Dest.Permissions -> ru.spiritus.android.ui.settings.PermissionsScreen()
    Dest.EditProfile -> ru.spiritus.android.ui.settings.EditProfileScreen()
    Dest.Sessions -> ru.spiritus.android.ui.settings.SessionsScreen()
    Dest.ChangePassword -> ru.spiritus.android.ui.settings.ChangePasswordScreen()
    Dest.Accounts -> ru.spiritus.android.ui.settings.AccountsScreen()
    Dest.Admin -> ru.spiritus.android.ui.settings.AdminScreen()
    Dest.DataStorage -> ru.spiritus.android.ui.settings.DataStorageScreen()
    Dest.AutoDownload -> ru.spiritus.android.ui.settings.AutoDownloadScreen()
    Dest.LanguagePicker -> ru.spiritus.android.ui.settings.LanguagePickerScreen()
    Dest.NewChat -> ru.spiritus.android.ui.newchat.NewChatScreen()
    Dest.Contacts -> ru.spiritus.android.ui.newchat.ContactsScreen()
    Dest.GlobalSearch -> ru.spiritus.android.ui.search.GlobalSearchScreen()
    is Dest.SearchInChat -> ru.spiritus.android.ui.search.SearchInChatScreen(dest.chatId, dest.query)
    is Dest.UserProfile -> ru.spiritus.android.ui.profile.UserProfileScreen(dest.userId)
    is Dest.ChatInfo -> ru.spiritus.android.ui.profile.ChatInfoScreen(dest.chatId)
    is Dest.InlinePicker -> ru.spiritus.android.ui.search.InlinePickerScreen(dest.botUsername, dest.query)
    is Dest.ForwardPicker -> ru.spiritus.android.ui.search.ForwardPickerScreen(dest.sourceChatId, dest.sourceMessageIds)
    is Dest.ContactShare -> ru.spiritus.android.ui.search.ContactSharePickerScreen(dest.userId)
    Dest.SharePicker -> ru.spiritus.android.ui.search.SharePickerScreen()
    is Dest.Comments -> ru.spiritus.android.ui.chat.CommentsScreen(dest.chatId, dest.postId, dest.postPreview)
    Dest.CreateGroup -> ru.spiritus.android.ui.newchat.CreateChatScreen(channel = false)
    Dest.CreateChannel -> ru.spiritus.android.ui.newchat.CreateChatScreen(channel = true)
    Dest.Stickers -> ru.spiritus.android.ui.stickers.StickersScreen()
    Dest.Emojis -> ru.spiritus.android.ui.stickers.EmojisScreen()
    Dest.EmojiCatalog -> ru.spiritus.android.ui.stickers.EmojiCatalogScreen()
    is Dest.StickerPack -> ru.spiritus.android.ui.stickers.StickerPackScreen(dest.packId)
    is Dest.ChannelComments -> ru.spiritus.android.ui.chat.ChannelCommentsScreen(dest.chatId)
    is Dest.StickerEditor -> ru.spiritus.android.ui.stickers.StickerEditorScreen(dest.packId, dest.stickerId)
    Dest.Call -> ru.spiritus.android.ui.call.CallScreen()
    Dest.Calls -> ru.spiritus.android.ui.home.CallsScreen()
    Dest.CallSettings -> ru.spiritus.android.ui.settings.CallSettingsScreen()
    is Dest.SettingsSection -> ru.spiritus.android.ui.settings.SettingsSectionScreen(dest.kind)
}
