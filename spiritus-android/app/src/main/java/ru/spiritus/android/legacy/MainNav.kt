package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue

enum class BackResult { POPPED, TAB_RESET, AT_ROOT }

class MainNavState {
    val backstack = mutableStateListOf<Dest>(Dest.Main)
    var tab by mutableStateOf(0)

    val current: Dest get() = backstack.last()

    fun push(dest: Dest) { backstack.add(dest) }
    fun pop() { if (backstack.size > 1) backstack.removeAt(backstack.lastIndex) }
    fun replaceRoot(dest: Dest) {
        backstack.clear()
        backstack.add(Dest.Main)
        if (dest != Dest.Main) backstack.add(dest)
    }

    fun selectTab(index: Int) { tab = index }

    fun clearToMain() {
        backstack.clear()
        backstack.add(Dest.Main)
    }

    fun handleBack(): BackResult = when {
        backstack.size > 1 -> { pop(); BackResult.POPPED }
        tab != 0 -> { tab = 0; BackResult.TAB_RESET }
        else -> BackResult.AT_ROOT
    }
}

// #41: сериализация Dest в строку для rememberSaveable — «Имя\u001Fполе1\u001Fполе2».
// Поворот экрана пересоздаёт Activity, и без этого стек навигации сбрасывался к [Dest.Main].
private const val FIELD_SEP = "\u001F"

internal fun Dest.encode(): String = when (this) {
    Dest.Main -> "Main"
    is Dest.Chat -> "Chat$FIELD_SEP$chatId$FIELD_SEP${highlightId.orEmpty()}"
    Dest.SharePicker -> "SharePicker"
    is Dest.ChatInfo -> "ChatInfo$FIELD_SEP$chatId"
    is Dest.Comments -> "Comments$FIELD_SEP$chatId$FIELD_SEP$postId$FIELD_SEP${postPreview.orEmpty()}"
    is Dest.UserProfile -> "UserProfile$FIELD_SEP$userId"
    Dest.NewChat -> "NewChat"
    Dest.CreateGroup -> "CreateGroup"
    Dest.CreateChannel -> "CreateChannel"
    Dest.Folders -> "Folders"
    Dest.Sessions -> "Sessions"
    Dest.Admin -> "Admin"
    Dest.ThemePicker -> "ThemePicker"
    Dest.LanguagePicker -> "LanguagePicker"
    Dest.Permissions -> "Permissions"
    Dest.ServerManage -> "ServerManage"
    is Dest.SearchInChat ->
        if (query.isBlank()) "SearchInChat$FIELD_SEP$chatId" else "SearchInChat$FIELD_SEP$chatId$FIELD_SEP$query"
    is Dest.ForwardPicker -> "ForwardPicker$FIELD_SEP$sourceChatId$FIELD_SEP${sourceMessageIds.joinToString(",")}"
    Dest.Stickers -> "Stickers"
    Dest.GlobalSearch -> "GlobalSearch"
    Dest.Notifications -> "Notifications"
    Dest.DataStorage -> "DataStorage"
    Dest.AutoDownload -> "AutoDownload"
    Dest.EditProfile -> "EditProfile"
    is Dest.StickerPack -> "StickerPack$FIELD_SEP$packId"
    is Dest.StickerEditor -> "StickerEditor$FIELD_SEP$packId"
}

// Обратный encode; при неизвестном имени или неверном количестве полей — null (не бросать).
internal fun destFromKey(s: String): Dest? {
    val parts = s.split(FIELD_SEP)
    return when (parts[0]) {
        "Main" -> Dest.Main
        "Chat" -> if (parts.size == 3) Dest.Chat(parts[1], parts[2].ifEmpty { null }) else null
        "SharePicker" -> Dest.SharePicker
        "ChatInfo" -> if (parts.size == 2) Dest.ChatInfo(parts[1]) else null
        "Comments" -> if (parts.size == 4) Dest.Comments(parts[1], parts[2], parts[3].ifEmpty { null }) else null
        "UserProfile" -> if (parts.size == 2) Dest.UserProfile(parts[1]) else null
        "NewChat" -> Dest.NewChat
        "CreateGroup" -> Dest.CreateGroup
        "CreateChannel" -> Dest.CreateChannel
        "Folders" -> Dest.Folders
        "Sessions" -> Dest.Sessions
        "Admin" -> Dest.Admin
        "ThemePicker" -> Dest.ThemePicker
        "LanguagePicker" -> Dest.LanguagePicker
        "Permissions" -> Dest.Permissions
        "ServerManage" -> Dest.ServerManage
        "SearchInChat" -> when (parts.size) {
            2 -> Dest.SearchInChat(parts[1])
            3 -> Dest.SearchInChat(parts[1], parts[2])
            else -> null
        }
        "ForwardPicker" -> if (parts.size == 3) {
            Dest.ForwardPicker(parts[1], parts[2].split(",").filter { it.isNotEmpty() })
        } else null
        "Stickers" -> Dest.Stickers
        "GlobalSearch" -> Dest.GlobalSearch
        "Notifications" -> Dest.Notifications
        "DataStorage" -> Dest.DataStorage
        "AutoDownload" -> Dest.AutoDownload
        "EditProfile" -> Dest.EditProfile
        "StickerPack" -> if (parts.size == 2) Dest.StickerPack(parts[1]) else null
        "StickerEditor" -> if (parts.size == 2) Dest.StickerEditor(parts[1]) else null
        else -> null
    }
}

// #41: сохранение стека навигации и вкладки между пересозданиями Activity (поворот экрана).
object MainNavStateSaver : Saver<MainNavState, List<String>> {
    override fun SaverScope.save(value: MainNavState): List<String> =
        value.backstack.map { it.encode() } + "TAB:${value.tab}"

    override fun restore(value: List<String>): MainNavState {
        val nav = MainNavState()
        val tabKey = value.lastOrNull { it.startsWith("TAB:") }
        nav.backstack.clear()
        value.filter { it != tabKey }.mapNotNull { destFromKey(it) }.forEach { nav.backstack.add(it) }
        if (nav.backstack.isEmpty()) nav.backstack.add(Dest.Main)
        nav.tab = tabKey?.removePrefix("TAB:")?.toIntOrNull() ?: 0
        return nav
    }
}
