package tv.own.owntv.features.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.parser.XtEpgEntry

/** What the card of a channel change says, and that a walk through a list reads and tells nothing extra. */
class LiveZapGuideTest {

    private fun ch(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Ch $id", streamUrl = "http://example.invalid/$id.ts")
    private fun guide(title: String) = EpgNowNext(XtEpgEntry(title, null, 0, 1), null)

    private val onScreen = MutableStateFlow<ChannelEntity?>(ch(1))
    private val answers = MutableStateFlow<Pair<Long?, EpgNowNext?>>(1L to guide("One"))
    private val slow = HashMap<Long, CompletableDeferred<Unit>>()
    private var zappedTo: Long? = null

    /** The channels whose stored guide was read. */
    private val read = mutableListOf<Long>()

    /** Everything the card was told. */
    private val told = mutableListOf<String?>()

    private fun test(block: suspend () -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        scope.launch {
            zapGuideOf(answers, onScreen, atOnce = { it.id == zappedTo }) { c ->
                read += c.id
                slow[c.id]?.await()
                guide("Stored ${c.id}")
            }.distinctUntilChanged().collect { told += it?.now?.title }
        }
        try {
            delay(30)
            assertEquals("One", told.last())
            told.clear()
            block()
        } finally {
            scope.cancel()
        }
    }

    private suspend fun zap(id: Long) {
        zappedTo = id
        onScreen.value = ch(id)
        delay(30)
    }

    @Test
    fun `a zap has the stored programme before the answer comes, and is told it once`() = test {
        zap(2)
        assertEquals("Stored 2", told.last())
        val before = told.size
        answers.value = 2L to guide("Stored 2")
        delay(30)
        assertEquals(before, told.size)
        assertEquals(listOf(2L), read)
    }

    @Test
    fun `a walk through a list reads nothing and waits for the answer`() = test {
        for (id in 2L..6L) {
            onScreen.value = ch(id)
            delay(10)
        }
        assertEquals(emptyList<Long>(), read)
        assertEquals(listOf<String?>(null), told)
        answers.value = 6L to guide("Six")
        delay(30)
        assertEquals(listOf(null, "Six"), told)
    }

    @Test
    fun `a stored programme that comes late is not shown on the next channel`() = test {
        slow[2] = CompletableDeferred()
        zap(2)
        zappedTo = null
        onScreen.value = ch(3)
        slow.getValue(2).complete(Unit)
        delay(30)
        assertEquals(listOf<String?>(null), told)
    }

    @Test
    fun `only the first step of a held key is a zap of its own`() {
        val presses = List(10) { 100_000L + it * 170 }
        assertTrue(isFirstZap(null, presses.first(), restMs = 250))
        presses.zipWithNext().forEach { (before, now) -> assertFalse(isFirstZap(before, now, restMs = 250)) }
        assertTrue(isFirstZap(presses.last(), presses.last() + 250, restMs = 250))
    }
}
