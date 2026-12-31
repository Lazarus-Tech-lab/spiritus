package ru.spiritus.android.ui

import ru.spiritus.android.data.FeaturesResponse

/** #692: боты включены, только если сервер явно сказал `features.bots = true`. */
fun botsFeatureOn(f: FeaturesResponse?): Boolean = f?.bots == true
