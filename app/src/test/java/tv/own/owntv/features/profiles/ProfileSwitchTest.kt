package tv.own.owntv.features.profiles

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileSwitchTest {

    @Test
    fun `only another profile makes it forget`() {
        // Unconfined, so each change is seen before the next line.
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val active = MutableStateFlow(-1L)
        var forgotten = 0
        scope.onProfileSwitch(active) { forgotten++ }

        active.value = 1L
        assertEquals("the first profile has nothing to forget", 0, forgotten)
        active.value = -1L
        active.value = 1L
        assertEquals("the same profile again", 0, forgotten)
        active.value = 2L
        assertEquals(1, forgotten)
        active.value = 1L
        assertEquals(2, forgotten)
        scope.cancel()
    }
}
