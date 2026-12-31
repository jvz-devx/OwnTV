package tv.own.owntv.features.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveTimeshift

/**
 * Slow answers in every order, with core's own rewind: what was asked for last has to be what plays. The jobs here do
 * what those of LiveViewModel do, with a list for the screen.
 */
class LivePicksTest {

    private val channel = ChannelEntity(id = 1, sourceId = 1, name = "One", streamUrl = "http://example.invalid/1.ts", catchup = true, catchupDays = 3)

    private class Television(private val scope: CoroutineScope) {
        val screen = mutableListOf<String>()
        val otherApp = mutableListOf<String>()
        var backToLive = 0
        private var handOver: Job? = null
        private var tune: Job? = null

        /** The provider's answer to the rewind: false when it has no recording. */
        val archive = CompletableDeferred<Boolean>()
        val picks = LivePicks { handOver?.cancel() }
        val timeshift: LiveTimeshift = LiveTimeshift(
            scope = scope,
            playback = object : LiveTimeshift.Playback {
                override val positionMs = 0L
                override val hasError = false
                override val hasActiveStream = true
            },
            loadArchive = { _, startMs, _ -> load(startMs) },
            onLiveEdge = { backToLive++ },
            coalesceMs = 0,
        )

        private suspend fun load(startMs: Long): Long? {
            val found = archive.await()
            picks.awaitOpening()
            if (!found) return null
            screen += "rewind"
            return startMs
        }

        fun rewind(channel: ChannelEntity) {
            picks.next()
            tune?.cancel()
            timeshift.beginAt(channel, 600)
        }

        /** Opens [name] once [link] is there; false is a refusal. */
        fun open(name: String, link: CompletableDeferred<Boolean>) {
            picks.next()
            tune?.cancel()
            val job = scope.launch {
                if (!link.await()) return@launch
                timeshift.clear()
                screen += name
            }
            tune = job
            picks.opens(job)
        }

        /** A channel of which only the number is known, as from Home. */
        fun openById(name: String, row: CompletableDeferred<Unit>) {
            scope.launch { if (picks.lookUp { row.await() } != null) open(name, CompletableDeferred(true)) }
        }

        /** What was on screen stalls, and goes live unless something else is coming. */
        fun stall() { if (!picks.isUnderWay) open("live", CompletableDeferred(true)) }

        fun openInOtherApp(name: String, link: CompletableDeferred<Unit>) {
            picks.next()
            handOver = scope.launch { link.await(); otherApp += name }
        }
    }

    private fun watch(block: suspend Television.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try { Television(scope).block() } finally { scope.cancel() }
    }

    private suspend fun settle() = delay(30)

    @Test
    fun `a rewind that is ready first does not take over the programme picked after it`() = watch {
        val link = CompletableDeferred<Boolean>()
        rewind(channel); settle()
        open("programme", link); settle()
        archive.complete(true); settle()
        assertEquals(emptyList<String>(), screen)
        link.complete(true); settle()
        assertEquals(listOf("programme"), screen)
        assertNull(timeshift.offsetSec.value)
    }

    @Test
    fun `a rewind without a recording does not bring back live over the programme picked after it`() = watch {
        val link = CompletableDeferred<Boolean>()
        rewind(channel); settle()
        open("programme", link); settle()
        archive.complete(false); settle()
        link.complete(true); settle()
        assertEquals(listOf("programme"), screen)
        assertEquals(0, backToLive)
    }

    @Test
    fun `a rewind goes on when what was picked after it may not play`() = watch {
        val link = CompletableDeferred<Boolean>()
        rewind(channel); settle()
        open("programme", link); settle()
        archive.complete(true); settle()
        link.complete(false); settle()
        assertEquals(listOf("rewind"), screen)
    }

    @Test
    fun `a rewind also lets a third pick go first, which took the place of the second`() = watch {
        val link = CompletableDeferred<Boolean>()
        rewind(channel); settle()
        open("second", CompletableDeferred()); settle()
        archive.complete(true); settle()
        open("third", link); settle()
        assertEquals(emptyList<String>(), screen)
        link.complete(true); settle()
        assertEquals(listOf("third"), screen)
        assertNull(timeshift.offsetSec.value)
    }

    @Test
    fun `a pick is on its way until it opened, was refused, or made room for a rewind`() = watch {
        assertFalse(picks.isOpening)
        for (answer in listOf(true, false)) {
            val link = CompletableDeferred<Boolean>()
            open("channel", link); settle()
            assertTrue(picks.isOpening)
            link.complete(answer); settle()
            assertFalse(picks.isOpening)
        }
        open("channel", CompletableDeferred()); settle()
        rewind(channel)
        assertFalse(picks.isOpening)
    }

    @Test
    fun `a rewind is not held up by a channel picked before it`() = watch {
        open("channel", CompletableDeferred()); settle()
        rewind(channel); settle()
        archive.complete(true); settle()
        assertEquals(listOf("rewind"), screen)
    }

    @Test
    fun `a channel looked up slowly does not open over a newer pick`() = watch {
        val slow = CompletableDeferred<Unit>()
        openById("first", slow); settle()
        openById("second", CompletableDeferred(Unit)); settle()
        slow.complete(Unit); settle()
        assertEquals(listOf("second"), screen)
    }

    @Test
    fun `a stall does not take the place of a pick that is still being looked up`() = watch {
        val slow = CompletableDeferred<Unit>()
        openById("programme", slow); settle()
        stall(); settle()
        slow.complete(Unit); settle()
        assertEquals(listOf("programme"), screen)
        stall(); settle()
        assertEquals(listOf("programme", "live"), screen)
    }

    @Test
    fun `a pick that was refused while it was looked up is no longer on its way`() = watch {
        assertNull(picks.lookUp<String> { null })
        stall(); settle()
        assertEquals(listOf("live"), screen)
    }

    @Test
    fun `nothing opens any more once the viewer has left`() = watch {
        val slow = CompletableDeferred<Unit>()
        val link = CompletableDeferred<Unit>()
        openById("channel", slow); settle()
        picks.next()
        slow.complete(Unit); settle()
        openInOtherApp("channel", link); settle()
        picks.next()
        link.complete(Unit); settle()
        assertEquals(emptyList<String>(), screen)
        assertEquals(emptyList<String>(), otherApp)
    }
}
