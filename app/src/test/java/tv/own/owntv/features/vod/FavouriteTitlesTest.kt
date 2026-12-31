package tv.own.owntv.features.vod

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FavouriteTitlesTest {

    private fun keep(shown: List<Long>, fresh: List<Long>, vararg kept: Long) = keepInPlace(shown, fresh, kept.toSet()) { it }

    @Test
    fun `a title that is no favourite any more stays where it was`() {
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(1, 3), 2))
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(2, 3), 1))
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(1, 2), 3))
    }

    @Test
    fun `one that is made a favourite again does not jump to the front`() {
        assertEquals(listOf(1L, 2L, 3L), keep(shown = listOf(1, 2, 3), fresh = listOf(3, 1, 2), 3))
    }

    @Test
    fun `two in a row keep their order`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), keep(shown = listOf(1, 2, 3, 4), fresh = listOf(1, 4), 2, 3))
    }

    @Test
    fun `the last favourite stays as well`() {
        assertEquals(listOf(1L), keep(shown = listOf(1), fresh = emptyList(), 1))
    }

    @Test
    fun `new favourites come in and others go when they were not touched here`() {
        assertEquals(listOf(9L, 1L, 2L), keep(shown = listOf(1, 2, 3), fresh = listOf(9, 1), 2))
    }

    @Test
    fun `one stays behind its neighbour when the others change places`() {
        assertEquals(listOf(4L, 1L, 2L, 3L), keep(shown = listOf(1, 2, 3, 4), fresh = listOf(4, 1, 3), 2))
        assertEquals(listOf(3L, 4L, 1L), keep(shown = listOf(1, 3, 4), fresh = listOf(3, 1), 4))
        assertEquals("the title in front of it is gone too", listOf(1L, 3L, 4L), keep(shown = listOf(1, 2, 3, 4), fresh = listOf(1, 4), 3))
    }

    @Test
    fun `a long list costs a few looks at each title and not one at every other`() {
        val all = (1L..2_000L).toList()
        var looks = 0
        val result = keepInPlace(shown = all, fresh = all - 1_000L, kept = setOf(1_000L)) { looks++; it }
        assertEquals(all, result)
        assertTrue("$looks looks", looks < 10 * all.size)
    }

    @Test
    fun `without a touched title the list is the new one`() {
        assertEquals(listOf(3L, 1L), keep(shown = listOf(1, 2, 3), fresh = listOf(3, 1)))
        assertEquals(listOf(3L, 1L), keep(shown = emptyList(), fresh = listOf(3, 1), 7))
    }

    @Test
    fun `leaving during an in-flight read does not retain the stale favourite list`() = runBlocking {
        val favs = FavouriteTitles<Long>({ it }, { "Title $it" })
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val changes = MutableStateFlow(0)
        var emitted = 0

        val job = launch {
            favs.titles("owner-a", "", changes) {
                reads++
                if (reads == 1) {
                    withContext(NonCancellable) { gate.await() }
                    listOf(1L, 2L)
                } else {
                    listOf(3L)
                }
            }.collect { emitted++ }
        }
        while (reads == 0) kotlinx.coroutines.yield()
        favs.onToggled(1L)
        favs.leave()
        gate.complete(Unit)
        while (emitted == 0) kotlinx.coroutines.yield()
        job.cancel()

        assertEquals(1, emitted)
        // Stale [1L, 2L] was dropped by the generation check and toggled 1L was not carried into [3L].
        assertEquals(listOf(3L), favs.currentShown())
    }
}
