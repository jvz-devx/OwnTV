package tv.own.owntv.player

import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the page over a video that opens goes away. */
class OpeningPageTest {
    private fun signs(vararg signs: PictureSign): Flow<PictureSign> = flow {
        signs.forEach { emit(it) }
        awaitCancellation()
    }

    /** Not null when the page went within [ms]. */
    private fun goes(signs: Flow<PictureSign>, ms: Long, oldMs: Long = 60_000, lateMs: Long = 60_000, failedMs: Long = 60_000) =
        runBlocking { withTimeoutOrNull(ms) { signs.awaitPicture(oldMs, lateMs, failedMs) } }

    @Test
    fun `goes with the first picture`() = assertNotNull(goes(signs(PictureSign.NONE, PictureSign.MAYBE, PictureSign.THERE), 2_000))

    @Test
    fun `the picture of what played before does not count`() = assertNull(goes(MutableStateFlow(PictureSign.THERE), 100))

    @Test
    fun `never stays over a player that keeps playing`() {
        assertNotNull(goes(MutableStateFlow(PictureSign.THERE), 2_000, oldMs = 20))
        assertNotNull(goes(signs(PictureSign.NONE, PictureSign.MAYBE), 2_000, lateMs = 20))
    }

    @Test
    fun `a picture that is seen goes before what the player says`() =
        assertNotNull(runBlocking { withTimeoutOrNull(2_000) { signs(PictureSign.NONE, PictureSign.SOON).awaitPicture(60_000, 60_000, 60_000) { } } })

    @Test
    fun `waits while there is nothing yet, and gives way to an error`() {
        assertNull(goes(MutableStateFlow(PictureSign.NONE), 100, lateMs = 1, failedMs = 1))
        assertNotNull(goes(signs(PictureSign.NONE, PictureSign.FAILED), 2_000, failedMs = 20))
    }

    @Test
    fun `detects lit pixels above the dark threshold`() {
        assertFalse(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF141414.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF150000.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF001500.toInt())))
        assertTrue(hasLitPixel(intArrayOf(0xFF000000.toInt(), 0xFF000015.toInt())))
    }

    @Test
    fun `rejects a lit frame copied from a surface replaced mid-copy`() = runBlocking {
        class FakeSurface(var valid: Boolean = true)

        val slot = SurfaceSlot<FakeSurface>()
        val first = FakeSurface()
        val second = FakeSurface()
        slot.attach(first)

        val firstCopyStarted = CompletableDeferred<Unit>()
        val finishFirstCopy = CompletableDeferred<Unit>()
        val copiedSurfaces = mutableListOf<FakeSurface>()

        val mainDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        val job = launch {
            awaitSurfaceSeen(
                slot = slot,
                isValid = { it.valid },
                copyOnWorker = { surface ->
                    copiedSurfaces.add(surface)
                    if (surface === first) {
                        firstCopyStarted.complete(Unit)
                        finishFirstCopy.await()
                    }
                    true
                },
                hasPicture = { true },
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                pollDelayMs = 1L,
            )
        }

        firstCopyStarted.await()
        // Surface is destroyed while copy is in flight; old lit sample must NOT complete the wait.
        first.valid = false
        slot.detach(first)
        finishFirstCopy.complete(Unit)
        assertNull(withTimeoutOrNull(40L) { job.join() })
        assertTrue(job.isActive)

        // Replacement surface arrives and produces a lit frame -> now accepted.
        slot.attach(second)
        assertNotNull(withTimeoutOrNull(2_000L) { job.join() })
        assertEquals(listOf(first, second), copiedSurfaces)
    }

    @Test
    fun `rejects a lit frame copied from an earlier surface generation even if still valid`() = runBlocking {
        val slot = SurfaceSlot<Any>()
        val first = Any()
        val second = Any()
        slot.attach(first)

        val firstCopyStarted = CompletableDeferred<Unit>()
        val finishFirstCopy = CompletableDeferred<Unit>()
        val mainDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        var acceptedSecond = false

        val job = launch {
            awaitSurfaceSeen(
                slot = slot,
                isValid = { true },
                copyOnWorker = { surface ->
                    if (surface === first) {
                        firstCopyStarted.complete(Unit)
                        finishFirstCopy.await()
                    } else if (surface === second) {
                        acceptedSecond = true
                    }
                    true
                },
                hasPicture = { true },
                mainDispatcher = mainDispatcher,
                workerDispatcher = Dispatchers.Default,
                pollDelayMs = 1L,
            )
        }

        firstCopyStarted.await()
        // Replace with a second valid surface while first copy is in flight.
        slot.attach(second)
        finishFirstCopy.complete(Unit)
        assertNotNull(withTimeoutOrNull(2_000L) { job.join() })
        assertTrue(acceptedSecond)
    }

    @Test
    fun `stale detach of a previous surface does not invalidate the replacement`() {
        val slot = SurfaceSlot<Any>()
        val first = Any()
        val second = Any()
        slot.attach(first)
        val gen1 = slot.snapshot()!!.generation
        slot.attach(second)
        val gen2 = slot.snapshot()!!.generation
        assertFalse(slot.isCurrent(gen1))
        assertTrue(slot.isCurrent(gen2))

        // Delayed surfaceDestroyed callback for first must leave second intact.
        slot.detach(first)
        assertTrue(slot.isCurrent(gen2))
        assertEquals(second, slot.snapshot()?.surface)
    }

    @Test
    fun `opening title wait shrinks with time already spent looking up artwork`() {
        assertEquals(120, openingWaitMs(0L))
        assertEquals(70, openingWaitMs(50L))
        assertEquals(0, openingWaitMs(120L))
        assertEquals(0, openingWaitMs(300L))
    }
}
