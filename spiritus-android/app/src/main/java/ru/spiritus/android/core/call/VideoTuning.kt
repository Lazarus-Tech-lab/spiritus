package ru.spiritus.android.core.call

/** #604: параметры кодирования исходящего видео. Пола битрейта нет — он душил канал и ломал видео собеседника. */
data class VideoEncodingTuning(val maxBitrateBps: Int, val maxFramerate: Int, val minBitrateBps: Int? = null)

const val VIDEO_MAX_BPS = 1_500_000
const val VIDEO_MAX_FPS = 30

fun videoEncodingTuning(): VideoEncodingTuning = VideoEncodingTuning(VIDEO_MAX_BPS, VIDEO_MAX_FPS)
