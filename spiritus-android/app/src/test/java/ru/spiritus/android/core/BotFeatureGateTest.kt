package ru.spiritus.android.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.FeaturesResponse
import ru.spiritus.android.ui.botsFeatureOn
import ru.spiritus.android.core.composerPanelMode
import ru.spiritus.android.core.ComposerPanelMode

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

    /** #709: без разрешения (bots=false, SECRET, правка, только чтение) inline-панели нет; при открытой панели эмодзи — тоже. */
    @Test fun inlineTriggerIgnoredWhenNotAllowed() {
        assertEquals(ComposerPanelMode.NONE, composerPanelMode("@gif_bot cats", 13, false, false, false, false))
        assertEquals(ComposerPanelMode.INLINE, composerPanelMode("@gif_bot cats", 13, false, true, false, false))
        assertEquals(ComposerPanelMode.NONE, composerPanelMode("@gif_bot cats", 13, true, true, true, true))
    }

    @Test fun linkActionWaitsForFeatures() {
        assertEquals(ru.spiritus.android.ui.BotLinkAction.WAIT, ru.spiritus.android.ui.botLinkAction(false, false))
        assertEquals(ru.spiritus.android.ui.BotLinkAction.DROP, ru.spiritus.android.ui.botLinkAction(true, false))
        assertEquals(ru.spiritus.android.ui.BotLinkAction.OPEN, ru.spiritus.android.ui.botLinkAction(true, true))
    }
}
