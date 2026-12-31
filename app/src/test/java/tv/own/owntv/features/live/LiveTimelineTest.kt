package tv.own.owntv.features.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.player.LiveProgramme

/** What the rewind bar shows at every moment of a zap, and after the player was closed for a while. */
class LiveTimelineTest {

    private fun ch(id: Long) = ChannelEntity(id = id, sourceId = 1, name = "Ch $id", streamUrl = "http://example.invalid/$id.ts", catchup = true)
    private val a = ch(1)
    private val b = ch(2)

    private val onScreen = MutableStateFlow<ChannelEntity?>(a)
    private val refresh = MutableStateFlow(0)
    private val slow = HashMap<Long, CompletableDeferred<Unit>>()
    private var title = "Show"

    private fun StateFlow<LiveTimeline?>.bar() = value.marksOf(onScreen.value).map { it.title }

    private fun test(block: suspend CoroutineScope.(StateFlow<LiveTimeline?>) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val timeline = liveTimeline(scope, onScreen, refresh, restMs = 0, keptMs = 40) { c ->
            slow[c.id]?.await()
            listOf(LiveProgramme(0, 1, "$title ${c.id}"))
        }
        try { scope.block(timeline) } finally { scope.cancel() }
    }

    @Test
    fun `after a zap the bar has no marks until those of the new channel are read`() = test { timeline ->
        launch { timeline.collect {} }
        delay(20)
        assertEquals(listOf("Show 1"), timeline.bar())
        slow[2] = CompletableDeferred()
        onScreen.value = b
        assertEquals(emptyList<String>(), timeline.bar())
        delay(20)
        assertEquals(emptyList<String>(), timeline.bar())
        slow.getValue(2).complete(Unit)
        delay(20)
        assertEquals(listOf("Show 2"), timeline.bar())
    }

    @Test
    fun `channels passed with a held key are never read`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val read = mutableListOf<Long>()
        val timeline = liveTimeline(scope, onScreen, refresh, restMs = 200) { c ->
            read += c.id
            emptyList()
        }
        try {
            scope.launch { timeline.collect {} }
            delay(400)
            for (id in 2L..6L) {
                onScreen.value = ch(id)
                delay(10)
            }
            delay(400)
            assertEquals(listOf(1L, 6L), read)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `an answer for the channel before is not shown on the next one`() = test { timeline ->
        slow[1] = CompletableDeferred()
        launch { timeline.collect {} }
        delay(20)
        onScreen.value = b
        slow.getValue(1).complete(Unit)
        delay(20)
        assertEquals(listOf("Show 2"), timeline.bar())
    }

    @Test
    fun `the player opened again on another channel starts without the old marks`() = test { timeline ->
        val player = launch { timeline.collect {} }
        delay(20)
        player.cancel()
        delay(100)
        slow[2] = CompletableDeferred()
        onScreen.value = b
        launch { timeline.collect {} }
        assertEquals(emptyList<String>(), timeline.bar())
        delay(20)
        assertEquals(emptyList<String>(), timeline.bar())
    }

    @Test
    fun `the same channel opened again much later does not show what was read then`() = test { timeline ->
        val player = launch { timeline.collect {} }
        delay(20)
        player.cancel()
        delay(100)
        assertEquals(emptyList<String>(), timeline.bar())
    }

    @Test
    fun `marks stay while the guide of the same channel is read again`() = test { timeline ->
        launch { timeline.collect {} }
        delay(20)
        slow[1] = CompletableDeferred()
        title = "New"
        refresh.value++
        delay(20)
        assertEquals(listOf("Show 1"), timeline.bar())
        slow.getValue(1).complete(Unit)
        delay(20)
        assertEquals(listOf("New 1"), timeline.bar())
    }
}
