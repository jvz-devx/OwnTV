package tv.own.owntv.ui.look

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookPreferencesTest {
    private val stored = HashMap<String, Any?>()
    private val glow = LookChoice(LookPattern.GLOW)
    private val silk = LookChoice(LookPattern.SILK)

    /** Reads what is on the disk, as the app does when it starts. */
    private fun open() = LookPreferences(object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = Stored(stored)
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
    }

    private class Stored(private val all: HashMap<String, Any?>) : SharedPreferences, SharedPreferences.Editor {
        override fun getString(key: String, defValue: String?) = all[key] as String? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = all[key] as Boolean? ?: defValue
        override fun getAll() = all
        override fun getInt(key: String, defValue: Int) = all[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = throw UnsupportedOperationException()
        override fun getFloat(key: String, defValue: Float) = throw UnsupportedOperationException()
        override fun getStringSet(key: String, defValues: Set<String>?) = throw UnsupportedOperationException()
        override fun contains(key: String) = key in all
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit() = this
        override fun putString(key: String, value: String?) = apply { all[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { all[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = throw UnsupportedOperationException()
        override fun putInt(key: String, value: Int) = apply { all[key] = value }
        override fun putLong(key: String, value: Long) = throw UnsupportedOperationException()
        override fun putFloat(key: String, value: Float) = throw UnsupportedOperationException()
        override fun remove(key: String) = apply { all.remove(key) }
        override fun clear() = apply { all.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }
}
