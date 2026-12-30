package tv.own.owntv.features.shell.components

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusPillTest {

    @Test
    fun `pill width rounds up to 40 px steps`() {
        assertEquals(0, roundPillWidth(0))
        assertEquals(0, roundPillWidth(-5))
        assertEquals(40, roundPillWidth(1))
        assertEquals(40, roundPillWidth(40))
        assertEquals(80, roundPillWidth(41))
        assertEquals(240, roundPillWidth(212))
    }

    @Test
    fun `pacing keeps first and last values while dropping rapid intermediate ticks`() = runBlocking {
        val emitted = flow {
            emit(1)
            for (i in 2..20) {
                delay(15)
                emit(i)
            }
        }.pacePill(windowMs = 120L).toList()

        assertEquals(1, emitted.first())
        assertEquals(20, emitted.last())
        assertTrue("expected fewer than 8 updates, got ${emitted.size}: $emitted", emitted.size < 8)
    }
}
