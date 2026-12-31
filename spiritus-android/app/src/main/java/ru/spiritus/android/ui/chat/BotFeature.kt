package ru.spiritus.android.ui

import ru.spiritus.android.data.FeaturesResponse

/** #692: боты включены, только если сервер явно сказал `features.bots = true`. */
fun botsFeatureOn(f: FeaturesResponse?): Boolean = f?.bots == true

enum class BotLinkAction { WAIT, DROP, OPEN }

/** Ссылку на бота нельзя выбрасывать, пока features не пришли: ждём; бросаем только при явном bots=false. */
fun botLinkAction(featuresLoaded: Boolean, botsOn: Boolean): BotLinkAction = when {
    !featuresLoaded -> BotLinkAction.WAIT
    botsOn -> BotLinkAction.OPEN
    else -> BotLinkAction.DROP
}
