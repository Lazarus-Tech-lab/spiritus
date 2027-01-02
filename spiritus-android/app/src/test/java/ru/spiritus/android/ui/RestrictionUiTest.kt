package ru.spiritus.android.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.R
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.ParticipantRestrictions

/** #752: ограничения участника (restrictChatMember) — разбор DTO, логика запретов, подписи. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RestrictionUiTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun dtoParsesRestrictionsAndNull() {
        val plain = json.decodeFromString<ParticipantResponse>("""{"userId":"u","username":"n","displayName":"N"}""")
        assertNull(plain.restrictions)
        val p = json.decodeFromString<ParticipantResponse>(
            """{"userId":"u","username":"n","displayName":"N","restrictions":{"canSendMessages":true,"canSendMedia":false,"canSendPolls":true,"canSendOther":true,"untilDate":null}}""")
        assertEquals(false, p.restrictions?.canSendMedia)
        assertNull(p.restrictions?.untilDate)
    }

    @Test fun blocksByKind() {
        val mediaOff = ParticipantRestrictions(canSendMedia = false)
        assertTrue(restrictionBlocks(mediaOff, RestrictionKind.MEDIA))
        assertFalse(restrictionBlocks(mediaOff, RestrictionKind.MESSAGES))
        assertFalse(restrictionBlocks(mediaOff, RestrictionKind.OTHER))
        val mute = ParticipantRestrictions(canSendMessages = false)
        assertTrue(restrictionBlocks(mute, RestrictionKind.OTHER))
        assertTrue(restrictionBlocks(mute, RestrictionKind.MESSAGES))
    }

    @Test fun textsMentionReason() {
        val mute = ParticipantRestrictions(canSendMessages = false, untilDate = "2030-05-01T10:00:00Z")
        assertTrue(restrictionText(ctx, RestrictionKind.MESSAGES, mute).contains("2030"))
        assertTrue(restrictedLabel(ctx, mute).contains("2030"))
        assertEquals(ctx.getString(R.string.restricted_label), restrictedLabel(ctx, ParticipantRestrictions(canSendMedia = false)))
        assertEquals(ctx.getString(R.string.restricted_media),
            restrictionText(ctx, RestrictionKind.MEDIA, ParticipantRestrictions(canSendMedia = false)))
    }
}
