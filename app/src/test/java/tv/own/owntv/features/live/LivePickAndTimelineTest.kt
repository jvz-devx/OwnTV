package tv.own.owntv.features.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.player.LiveProgramme

class LivePickAndTimelineTest {

    private fun ch(id: Long, catchup: Boolean = true) = ChannelEntity(
        id = id,
        sourceId = 1L,
        name = "Ch $id",
        streamUrl = "http://example.invalid/$id.ts",
        catchup = catchup,
    )

    @Test
    fun `pick gate rejects superseded picks, profile switches, relocks and stopPreview`() {
        val gate = PickGate()
        val pickA = gate.claim()
        val pickB = gate.claim()
        // Pick B superseded Pick A before A finished its IO check.
        assertFalse(gate.isCurrent(pickA))
        assertTrue(gate.isCurrent(pickB))
        assertFalse(gate.stillAllowed(pickA, expectedProfileId = 1L, currentProfileId = 1L))
        assertTrue(gate.stillAllowed(pickB, expectedProfileId = 1L, currentProfileId = 1L))
        // Profile changed or category relocked (returning null) while slow URL resolution ran.
        assertFalse(gate.stillAllowed(pickB, expectedProfileId = 1L, currentProfileId = 2L))
        assertFalse(gate.stillAllowed(pickB, expectedProfileId = 1L, currentProfileId = null))
        // stopPreview or profile switch invalidates even an otherwise-current pick.
        gate.invalidate()
        assertFalse(gate.isCurrent(pickB))
        assertFalse(gate.stillAllowed(pickB, expectedProfileId = 1L, currentProfileId = 1L))
    }

    @Test
    fun `timeline clears immediately on switch, starts isolated reads at once, and cancels old queries`() = runBlocking {
        val chA = ch(1L)
        val chB = ch(2L)
        val req = MutableStateFlow(TimelineRequest(chA, profileId = 1L, tick = 0))
        var clockMs = 1_000L
        val aStarted = CompletableDeferred<Unit>()
        val releaseA = CompletableDeferred<Unit>()
        var aCancelled = false
        val loaded = mutableListOf<Long>()
        val emitted = mutableListOf<List<LiveProgramme>>()

        val job = launch {
            req.timelineProgrammesFlow(
                rapidDelayMs = 250L,
                nowElapsedMs = { clockMs },
                currentIdentity = { req.value.channel?.id to req.value.profileId },
                load = { ch ->
                    loaded += ch.id
                    if (ch.id == 1L) {
                        aStarted.complete(Unit)
                        try {
                            releaseA.await()
                        } finally {
                            if (!releaseA.isCompleted) aCancelled = true
                        }
                    }
                    listOf(LiveProgramme(1_000L, 2_000L, "Show ${ch.id}"))
                },
            ).collect { emitted += it }
        }

        // Initial channel A starts immediately (no 250 ms wait).
        aStarted.await()
        assertEquals(listOf(1L), loaded)

        // Isolated switch to B 5 seconds later cancels A immediately, clears marks, and loads B immediately.
        clockMs += 5_000L
        req.value = TimelineRequest(chB, profileId = 1L, tick = 0)
        delay(50L)
        assertTrue("Expected A query to be cancelled immediately", aCancelled)
        assertEquals(listOf(1L, 2L), loaded)
        // A's programme was never emitted on B; the latest value is B's show.
        assertTrue(emitted.none { list -> list.any { it.title == "Show 1" } })
        assertEquals(listOf("Show 2"), emitted.last().map { it.title })

        job.cancel()
    }

    @Test
    fun `timeline coalesces rapid channel bursts and clears previous marks right away`() = runBlocking {
        val chA = ch(1L)
        val chB = ch(2L)
        val chC = ch(3L)
        val req = MutableStateFlow(TimelineRequest(chA, profileId = 1L, tick = 0))
        var clockMs = 1_000L
        val loaded = mutableListOf<Long>()
        val emitted = mutableListOf<List<LiveProgramme>>()

        val job = launch {
            req.timelineProgrammesFlow(
                rapidDelayMs = 120L,
                nowElapsedMs = { clockMs },
                currentIdentity = { req.value.channel?.id to req.value.profileId },
                load = { ch ->
                    loaded += ch.id
                    listOf(LiveProgramme(1_000L, 2_000L, "Show ${ch.id}"))
                },
            ).collect { emitted += it }
        }

        delay(40L)
        assertEquals(listOf("Show 1"), emitted.last().map { it.title })

        // Rapid burst: A -> B (+30 ms) -> C (+60 ms). B must be skipped and marks cleared immediately.
        clockMs += 30L
        req.value = TimelineRequest(chB, profileId = 1L, tick = 0)
        delay(20L)
        assertEquals("Previous channel marks must clear immediately on switch", emptyList<LiveProgramme>(), emitted.last())
        clockMs += 30L
        req.value = TimelineRequest(chC, profileId = 1L, tick = 0)
        delay(200L)

        assertEquals(listOf(1L, 3L), loaded)
        assertEquals(listOf("Show 3"), emitted.last().map { it.title })

        job.cancel()
    }
}
