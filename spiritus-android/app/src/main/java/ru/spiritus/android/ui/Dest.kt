package ru.spiritus.android.ui

/**
 * Места назначения навигации. Стек экранов сохраняется между пересозданиями Activity
 * как список строк ([encode] / [destFromKey], #41).
 */
sealed interface Dest {
    data object Main : Dest
    /** #424: [topicId] — лента одной темы форума (null — вся лента / General). */
    data class Chat(val chatId: String, val highlightId: String? = null, val topicId: String? = null, val topicGeneral: Boolean = false) : Dest
    /** #424: список тем форума-группы. */
    data class Topics(val chatId: String) : Dest
    data object SharePicker : Dest
    data class ChatInfo(val chatId: String) : Dest
    data class Comments(val chatId: String, val postId: String, val postPreview: String?) : Dest
    /** #253: «Комментарии канала» — все комментарии канала одной лентой (админам). */
    data class ChannelComments(val chatId: String) : Dest
    data class UserProfile(val userId: String) : Dest
    data object NewChat : Dest
    /** #466: список контактов. */
    data object Contacts : Dest
    data object CreateGroup : Dest
    data object CreateChannel : Dest
    data object Folders : Dest
    data object Sessions : Dest
    /** #704: смена пароля. */
    data object ChangePassword : Dest
    /** #492: шит аккаунтов (мультиаккаунт): активный, «Добавить аккаунт», «Выйти». */
    data object Accounts : Dest
    data object Admin : Dest
    data object ThemePicker : Dest
    data object LanguagePicker : Dest
    data object Permissions : Dest
    data object ServerManage : Dest
    data class SearchInChat(val chatId: String, val query: String = "") : Dest
    /** #586: выбор чата для отправки карточки-контакта (поделиться профилем). */
    data class ContactShare(val userId: String) : Dest
    data class ForwardPicker(val sourceChatId: String, val sourceMessageIds: List<String>) : Dest
    data object Stickers : Dest
    /** #460: раздел «Смайлики» — свои и установленные паки. */
    data object Emojis : Dest
    /** #460: публичные паки смайликов. */
    data object EmojiCatalog : Dest
    data object GlobalSearch : Dest
    data object Notifications : Dest
    data object DataStorage : Dest
    /** #24: автозагрузка фото/видео/файлов по Wi-Fi и мобильной сети + лимит размера. */
    data object AutoDownload : Dest
    data object EditProfile : Dest
    data class StickerPack(val packId: String) : Dest
    /** #13: редактор стикера — обрезка, ластик, обводка, подпись, экспорт в 512×512 WebP. */
    data class StickerEditor(val packId: String, val stickerId: String? = null) : Dest
    /** #261: выбор реакций быстрого ряда. */
    data object ReactionSettings : Dest
    /** #318: фон чата; chatId null — общий фон для всех чатов. */
    /** #318: свой фон (chatId null — общий); #405: [forAll] — фон чата для всех участников (администратор). */
    data class ChatBackground(val chatId: String?, val forAll: Boolean = false) : Dest
    /** #332: кто видит фото профиля. */
    data object AvatarPrivacy : Dest
    /** #471: «Кто может мне звонить». */
    data object CallsPrivacy : Dest
    /** #741: выбор приложений, из которых берётся «Сейчас слушаю». */
    data object NowPlayingApps : Dest
    /** #327: новый опрос или список задач в чате. */
    data class CreatePoll(val chatId: String) : Dest
    /** #29: проверка ключа секретного чата (эмодзи-отпечаток). */
    data class SecretKeyVerify(val chatId: String) : Dest
    /** #709: кнопка switch_inline_query — выбор чата, затем черновик «@bot запрос». */
    data class InlinePicker(val botUsername: String, val query: String) : Dest
    /** #30: ссылки-приглашения группы/канала (владелец). */
    data class InviteLinks(val chatId: String) : Dest
    /** #467: экран текущего голосового звонка (состояние живёт в CallManager, не в Dest). */
    data object Call : Dest
    /** #528: история звонков — раздел профиля. */
    data object Calls : Dest
    /** #468: рингтон и вибрация входящего звонка. */
    data object CallSettings : Dest
    /** #625: вложенный экран секции «Настроек» (Чаты, Приватность, Уведомления, Данные). */
    data class SettingsSection(val kind: SettingsSectionKind) : Dest
}

enum class SettingsSectionKind { CHATS, PRIVACY, NOTIFICATIONS, DATA }

// #41: сериализация Dest в строку для rememberSaveable — «Имя\u001Fполе1\u001Fполе2».
// Поворот экрана пересоздаёт Activity, и без этого стек навигации сбрасывался к [Dest.Main].
private const val FIELD_SEP = "\u001F"

fun Dest.encode(): String = when (this) {
    Dest.Main -> "Main"
    is Dest.Chat -> "Chat$FIELD_SEP$chatId$FIELD_SEP${highlightId.orEmpty()}" + (if (topicId != null) "$FIELD_SEP$topicId" else "") + (if (topicGeneral) "${FIELD_SEP}G" else "")
    is Dest.Topics -> "Topics$FIELD_SEP$chatId"
    Dest.SharePicker -> "SharePicker"
    is Dest.ChatInfo -> "ChatInfo$FIELD_SEP$chatId"
    is Dest.Comments -> "Comments$FIELD_SEP$chatId$FIELD_SEP$postId$FIELD_SEP${postPreview.orEmpty()}"
    is Dest.UserProfile -> "UserProfile$FIELD_SEP$userId"
    Dest.NewChat -> "NewChat"
    Dest.Contacts -> "Contacts"
    Dest.CreateGroup -> "CreateGroup"
    Dest.CreateChannel -> "CreateChannel"
    Dest.Folders -> "Folders"
    Dest.Sessions -> "Sessions"
    Dest.ChangePassword -> "ChangePassword"
    Dest.Accounts -> "Accounts"
    Dest.Admin -> "Admin"
    Dest.ThemePicker -> "ThemePicker"
    Dest.LanguagePicker -> "LanguagePicker"
    Dest.Permissions -> "Permissions"
    Dest.ServerManage -> "ServerManage"
    is Dest.SearchInChat ->
        if (query.isBlank()) "SearchInChat$FIELD_SEP$chatId" else "SearchInChat$FIELD_SEP$chatId$FIELD_SEP$query"
    is Dest.ForwardPicker -> "ForwardPicker$FIELD_SEP$sourceChatId$FIELD_SEP${sourceMessageIds.joinToString(",")}"
    is Dest.ContactShare -> "ContactShare$FIELD_SEP$userId"
    Dest.Stickers -> "Stickers"
    Dest.Emojis -> "Emojis"
    Dest.EmojiCatalog -> "EmojiCatalog"
    Dest.GlobalSearch -> "GlobalSearch"
    Dest.Notifications -> "Notifications"
    Dest.DataStorage -> "DataStorage"
    Dest.AutoDownload -> "AutoDownload"
    Dest.EditProfile -> "EditProfile"
    is Dest.StickerPack -> "StickerPack$FIELD_SEP$packId"
    is Dest.ChannelComments -> "ChannelComments$FIELD_SEP$chatId"
    is Dest.StickerEditor -> "StickerEditor$FIELD_SEP$packId" + (stickerId?.let { FIELD_SEP + it } ?: "")
    Dest.ReactionSettings -> "ReactionSettings"
    is Dest.ChatBackground -> "ChatBackground$FIELD_SEP${chatId ?: "-"}" + if (forAll) "${FIELD_SEP}all" else ""
    Dest.AvatarPrivacy -> "AvatarPrivacy"
    Dest.CallsPrivacy -> "CallsPrivacy"
    Dest.NowPlayingApps -> "NowPlayingApps"
    is Dest.CreatePoll -> "CreatePoll$FIELD_SEP$chatId"
    is Dest.SecretKeyVerify -> "SecretKeyVerify$FIELD_SEP$chatId"
    is Dest.InviteLinks -> "InviteLinks$FIELD_SEP$chatId"
    is Dest.InlinePicker -> "InlinePicker$FIELD_SEP${botUsername.replace(FIELD_SEP, " ")}$FIELD_SEP${query.replace(FIELD_SEP, " ")}"
    Dest.Call -> "Call"
    Dest.Calls -> "Calls"
    Dest.CallSettings -> "CallSettings"
    is Dest.SettingsSection -> "SettingsSection:${kind.name}"
}

// Обратный encode; при неизвестном имени или неверном количестве полей — null (не бросать).
fun destFromKey(s: String): Dest? {
    if (s.startsWith("SettingsSection:")) {
        val k = runCatching { SettingsSectionKind.valueOf(s.substringAfter(':')) }.getOrNull()
        return k?.let { Dest.SettingsSection(it) }
    }
    val parts = s.split(FIELD_SEP)
    return when (parts[0]) {
        "Main" -> Dest.Main
        "Chat" -> when (parts.size) {
            3 -> Dest.Chat(parts[1], parts[2].ifEmpty { null })
            4 -> Dest.Chat(parts[1], parts[2].ifEmpty { null }, parts[3].ifEmpty { null })
            5 -> Dest.Chat(parts[1], parts[2].ifEmpty { null }, parts[3].ifEmpty { null }, parts[4] == "G")
            else -> null
        }
        "Topics" -> if (parts.size == 2) Dest.Topics(parts[1]) else null
        "SharePicker" -> Dest.SharePicker
        "ChatInfo" -> if (parts.size == 2) Dest.ChatInfo(parts[1]) else null
        "Comments" -> if (parts.size == 4) Dest.Comments(parts[1], parts[2], parts[3].ifEmpty { null }) else null
        "UserProfile" -> if (parts.size == 2) Dest.UserProfile(parts[1]) else null
        "NewChat" -> Dest.NewChat
        "Contacts" -> Dest.Contacts
        "CreateGroup" -> Dest.CreateGroup
        "CreateChannel" -> Dest.CreateChannel
        "Folders" -> Dest.Folders
        "Sessions" -> Dest.Sessions
        "ChangePassword" -> Dest.ChangePassword
        "Accounts" -> Dest.Accounts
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
        "ContactShare" -> if (parts.size == 2) Dest.ContactShare(parts[1]) else null
        "Stickers" -> Dest.Stickers
        "Emojis" -> Dest.Emojis
        "EmojiCatalog" -> Dest.EmojiCatalog
        "GlobalSearch" -> Dest.GlobalSearch
        "Notifications" -> Dest.Notifications
        "DataStorage" -> Dest.DataStorage
        "AutoDownload" -> Dest.AutoDownload
        "EditProfile" -> Dest.EditProfile
        "StickerPack" -> if (parts.size == 2) Dest.StickerPack(parts[1]) else null
        "ChannelComments" -> if (parts.size == 2) Dest.ChannelComments(parts[1]) else null
        "StickerEditor" -> if (parts.size == 2 || parts.size == 3) Dest.StickerEditor(parts[1], parts.getOrNull(2)) else null
        "ReactionSettings" -> Dest.ReactionSettings
        "AvatarPrivacy" -> Dest.AvatarPrivacy
        "CallsPrivacy" -> Dest.CallsPrivacy
        "NowPlayingApps" -> Dest.NowPlayingApps
        "Call" -> Dest.Call
        "Calls" -> Dest.Calls
        "CallSettings" -> Dest.CallSettings
        "CreatePoll" -> if (parts.size == 2) Dest.CreatePoll(parts[1]) else null
        "SecretKeyVerify" -> if (parts.size == 2) Dest.SecretKeyVerify(parts[1]) else null
        "InlinePicker" -> if (parts.size == 3) Dest.InlinePicker(parts[1], parts[2]) else null
        "InviteLinks" -> if (parts.size == 2) Dest.InviteLinks(parts[1]) else null
        "ChatBackground" -> when (parts.size) {
            2 -> Dest.ChatBackground(parts[1].takeIf { it != "-" })
            3 -> Dest.ChatBackground(parts[1].takeIf { it != "-" }, forAll = parts[2] == "all")
            else -> null
        }
        else -> null
    }
}

