package ru.spiritus.android.ui

import ru.spiritus.android.ui.kit.Screen
import ru.spiritus.android.ui.chat.*
import ru.spiritus.android.ui.screens.*
import ru.spiritus.android.ui.kit.ScreenHost

/** Экран приложения: знает своё место назначения (для сохранения стека) и общий [MainViewModel]. */
abstract class AppScreen : Screen() {
    /** Место назначения для восстановления стека; null — экран не восстанавливается. */
    abstract val dest: Dest?

    /** На экране открытый текст секретного чата: скриншоты и превью в «Недавних» запрещены (#69). */
    open val secure: Boolean get() = false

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
    /** Перечитать [AppScreen.secure] видимого экрана (тип чата стал известен позже открытия). */
    fun updateSecure()
    fun showCertDetails()
    fun checkUpdates()
    /** Показать экран в модальном окне (планшет) или обычным экраном (телефон). */
    fun openModal(dest: Dest, from: Screen?)
    /** Правая панель планшета для экрана чата; null — скрыть. На телефоне ничего не делает. */
    fun showSidePanel(content: android.view.View?)
}

/** Экран для места назначения. */
fun screenFor(dest: Dest): AppScreen = when (dest) {
    Dest.Main -> HomeScreen()
    is Dest.ChatInfo -> ChatInfoScreen(dest)
    is Dest.UserProfile -> UserProfileScreen(dest)
    is Dest.Attachments -> AttachmentsScreen(dest)
    Dest.NewChat -> NewChatScreen()
    Dest.CreateGroup -> CreateChatScreen(channel = false)
    Dest.CreateChannel -> CreateChatScreen(channel = true)
    Dest.EditProfile -> EditProfileScreen()
    Dest.Folders -> FoldersScreen()
    Dest.Sessions -> SessionsScreen()
    Dest.Admin -> AdminScreen()
    Dest.ThemePicker -> ThemePickerScreen()
    Dest.LanguagePicker -> LanguagePickerScreen()
    Dest.Permissions -> PermissionsScreen()
    Dest.Notifications -> NotificationsScreen()
    Dest.DataStorage -> DataStorageScreen()
    Dest.AutoDownload -> AutoDownloadScreen()
    Dest.ServerManage -> ServerScreen(dest, { it.close() }) {}
    is Dest.SearchInChat -> SearchInChatScreen(dest)
    is Dest.ForwardPicker -> ForwardPickerScreen(dest)
    Dest.SharePicker -> SharePickerScreen()
    Dest.GlobalSearch -> GlobalSearchScreen()
    is Dest.Chat -> ChatScreen(dest)
    is Dest.Comments -> CommentsScreen(dest)
    is Dest.ChannelComments -> ChannelCommentsScreen(dest)
    Dest.Stickers -> StickersScreen()
    is Dest.StickerPack -> StickerPackScreen(dest)
    is Dest.StickerEditor -> StickerEditorScreen(dest)
}
