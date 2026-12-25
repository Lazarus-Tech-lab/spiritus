package ru.spiritus.android.core.call

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #469: состояние камеры (своей или собеседника). UNKNOWN — собеседник ещё не сообщил (старый клиент = как OFF). */
enum class PeerCam { UNKNOWN, ON, OFF, PAUSED }

/** Сообщение DataChannel `ctl`: `{"cam":"on|off|paused"}`. */
fun encodeCam(state: PeerCam): String = when (state) {
    PeerCam.ON -> """{"cam":"on"}"""
    PeerCam.PAUSED -> """{"cam":"paused"}"""
    else -> """{"cam":"off"}"""
}

/** Разбор сообщения `ctl`; мусор и неизвестные значения — null, лишние поля игнорируются. */
fun parseCam(text: String): PeerCam? = runCatching {
    when (Json.parseToJsonElement(text).jsonObject["cam"]?.jsonPrimitive?.contentOrNull) {
        "on" -> PeerCam.ON
        "off" -> PeerCam.OFF
        "paused" -> PeerCam.PAUSED
        else -> null
    }
}.getOrNull()
