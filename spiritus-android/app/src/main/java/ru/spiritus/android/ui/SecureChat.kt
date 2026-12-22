package ru.spiritus.android.ui

/** #69: для SECRET-чата окно помечается FLAG_SECURE (скриншоты, запись и превью в «Недавних» скрыты). */
internal fun requiresSecureFlag(chatType: String?): Boolean = chatType == "SECRET"
