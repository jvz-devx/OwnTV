package tv.own.owntv.ui.look

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookPreferencesTest {
    private val stored = HashMap<String, Any?>()
    private val glow = LookChoice(LookPattern.GLOW)
    private val silk = LookChoice(LookPattern.SILK)

    @After
    fun restoreStamp() {
        lookStampProvider = ::lookDeviceStamp
    }

    /** Reads what is on the disk, as the app does when it starts. */
    private fun open(prefs: SharedPreferences = Stored(stored)) = LookPreferences(object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs
    })

    @Test
    fun theChoiceComesBack() {
        open().set(glow.copy(hue = LookHue.GREEN))
        assertEquals(glow.copy(hue = LookHue.GREEN), open().choice.value)
    }

    @Test
    fun lookingAtOtherPatternsDoesNotLoseTheAnswer() {
        val look = open().apply { set(glow) }
        look.answer(LookMovement.MOVING)
        assertTrue(look.isAnswered)
        look.set(LookChoice(LookPattern.RIBBED))
        assertFalse("another pattern was not answered for", look.isAnswered)
        look.set(glow)
        assertTrue(look.isAnswered)
        assertTrue("also after a restart", open().isAnswered)
    }

    @Test
    fun anAnswerForAnotherPatternTakesTheOldOnesPlace() {
        val look = open().apply { set(glow) }
        look.answer(LookMovement.MOVING)
        look.set(silk)
        look.answer(LookMovement.STILL)
        assertEquals(LookMovement.STILL, look.choice.value.movement)
        assertTrue(look.isAnswered)
        look.set(glow)
        assertFalse(look.isAnswered)
    }

    @Test
    fun theIntroductionIsRememberedApartFromTheChoice() {
        assertEquals("never seen", 0, open().introductionSeen)
        open().introductionSeen = 1
        assertEquals(1, open().introductionSeen)
        assertEquals("skipping chooses nothing", LookChoice(), open().choice.value)
        open().set(glow)
        assertEquals(1, open().introductionSeen)
    }

    @Test
    fun aSpeedOnlyCountsForTheDeviceItWasMeasuredOn() {
        assertEquals(0f, open().speedOf("GLOW", "Chip 1 1920x1080"), 0f)
        open().keepSpeed("GLOW", "Chip 1 1920x1080", 4.25f)
        assertEquals(4.25f, open().speedOf("GLOW", "Chip 1 1920x1080"), 0f)
        assertEquals("another pattern", 0f, open().speedOf("SILK", "Chip 1 1920x1080"), 0f)
        assertEquals("another version of the app", 0f, open().speedOf("GLOW", "Chip 2 1920x1080"), 0f)
        open().keepSpeed("GLOW", "Chip 2 1920x1080", 5f)
        assertEquals("only the last one is kept", 0f, open().speedOf("GLOW", "Chip 1 1920x1080"), 0f)
        open().keepSpeed("GLOW", "Chip 2 1920x1080", 0f)
        assertEquals("nothing is known any more", 0f, open().speedOf("GLOW", "Chip 2 1920x1080"), 0f)
    }

    @Test
    fun stillVerdictIsStoredPerPatternAndReadOnceWithoutDiskReadsPerPage() {
        lookStampProvider = { lookDeviceStamp("brand/box:14/build1", versionCode = 42, verdictVersion = 1) }
        val first = open()
        assertFalse(first.isStill(LookPattern.SILK))
        first.keepLevel(LookPattern.SILK, "SILK_LIVE", "Mali-G31 ${lookStampProvider()} 1920x1080", LookLevel.STILL)
        assertTrue(first.isStill(LookPattern.SILK))
        assertFalse(first.isStill(LookPattern.RIBBED))

        var reads = 0
        val base = Stored(stored)
        val counting = object : SharedPreferences by base {
            override fun getString(key: String, defValue: String?): String? {
                reads++
                return base.getString(key, defValue)
            }
        }
        val restarted = open(counting)
        val readsAtStart = reads
        assertTrue(restarted.isStill(LookPattern.SILK))
        assertTrue(LookPattern.SILK in restarted.stillPatterns.value)
        assertFalse(restarted.isStill(LookPattern.RIBBED))
        repeat(50) {
            restarted.isStill(LookPattern.SILK)
            restarted.stillPatterns.value
        }
        assertEquals("no extra SharedPreferences reads after startup", readsAtStart, reads)

        restarted.keepLevel(LookPattern.SILK, "SILK_LIVE", "Mali-G31 ${lookStampProvider()} 1920x1080", LookLevel.LIGHT)
        assertFalse(restarted.isStill(LookPattern.SILK))
        assertFalse("cleared verdict stays cleared after restart", open().isStill(LookPattern.SILK))
    }

    @Test
    fun stillVerdictMeasuresAgainAfterSystemOrAppUpdate() {
        lookStampProvider = { lookDeviceStamp("brand/box:14/build1", versionCode = 42, verdictVersion = 1) }
        open().keepLevel(LookPattern.GLOW, "GLOW", "Mali-G31 ${lookStampProvider()} 1920x1080", LookLevel.STILL)
        assertTrue(open().isStill(LookPattern.GLOW))

        lookStampProvider = { lookDeviceStamp("brand/box:14/build2", versionCode = 42, verdictVersion = 1) }
        assertFalse("new OS fingerprint invalidates verdict", open().isStill(LookPattern.GLOW))

        lookStampProvider = { lookDeviceStamp("brand/box:14/build1", versionCode = 43, verdictVersion = 1) }
        assertFalse("new app version invalidates verdict", open().isStill(LookPattern.GLOW))

        lookStampProvider = { lookDeviceStamp("brand/box:14/build1", versionCode = 42, verdictVersion = 2) }
        assertFalse("new verdict version invalidates verdict", open().isStill(LookPattern.GLOW))
    }

    @Test
    fun stillVerdictIsNeverStoredForNonLiveNonePattern() {
        lookStampProvider = { lookDeviceStamp("brand/box:14/build1", versionCode = 42, verdictVersion = 1) }
        val prefs = open()
        prefs.keepLevel(LookPattern.NONE, "NONE", "Mali-G31 ${lookStampProvider()} 1920x1080", LookLevel.STILL)
        assertFalse(prefs.isStill(LookPattern.NONE))
        assertTrue(prefs.stillPatterns.value.isEmpty())
    }
}
