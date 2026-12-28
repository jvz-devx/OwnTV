package tv.own.owntv.features.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfilePictureTest {
    @Test
    fun `the letter is the first whole character of the name`() {
        assertEquals("S", profileInitial("  sam"))
        assertEquals("\uD83D\uDE00", profileInitial("\uD83D\uDE00 kids"))
        assertNull(profileInitial("   "))
    }
}
