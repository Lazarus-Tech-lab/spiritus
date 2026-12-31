package ru.spiritus.android.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.FeaturesResponse
import ru.spiritus.android.ui.botsFeatureOn

class BotFeatureGateTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun offByDefault() {
        assertFalse(botsFeatureOn(null))
        assertFalse(botsFeatureOn(FeaturesResponse()))
        assertFalse(botsFeatureOn(json.decodeFromString<FeaturesResponse>("""{"transcription":true}""")))
    }

    @Test fun onWhenServerSaysSo() {
        assertTrue(botsFeatureOn(json.decodeFromString<FeaturesResponse>("""{"bots":true}""")))
        assertFalse(botsFeatureOn(json.decodeFromString<FeaturesResponse>("""{"bots":false}""")))
    }
}
