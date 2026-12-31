package tv.own.owntv.features.profiles

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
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

    @Test
    fun `a value stays without a page, but not for another profile`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val active = MutableStateFlow(1L)
        val names = active.map { "groups of $it" }.stateIn(scope, keptForProfile(active), "none")

        assertEquals("groups of 1", names.first { it != "none" })
        assertEquals("the page is closed, its value stays", "groups of 1", names.value)
        // Within the five seconds and without a page: the one of the profile before must be gone at once.
        active.value = 2L
        assertEquals(true, names.value != "groups of 1")
        assertEquals("groups of 2", names.first { it != "none" })
        scope.cancel()
    }
}
