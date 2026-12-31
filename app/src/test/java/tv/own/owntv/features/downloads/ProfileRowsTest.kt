package tv.own.owntv.features.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.own.owntv.core.categorylock.withoutSealed
import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.database.entity.RecordingEntity

/** What a page of downloads or recordings gets to see when it opens, comes back, or another profile takes over. */
class ProfileRowsTest {

    /** The view model's: it outlives the pages. */
    private val app = CoroutineScope(Dispatchers.Default)

    @After
    fun close() = app.cancel()

    private val profile = MutableStateFlow(1L)
    private val locked = MutableStateFlow(false)

    private fun films(profileId: Long): Flow<List<String>> =
        combine(flowOf(listOf("film", "locked film").map { "$it of $profileId" }), locked) { all, closed ->
            if (closed) all.filterNot { it.startsWith("locked") } else all
        }

    /** A page that is open while [block] runs; [block] gets everything the page was given, in order. */
    private suspend fun <T> StateFlow<T>.page(block: suspend (seen: List<T>) -> Unit) {
        val seen = java.util.concurrent.CopyOnWriteArrayList<T>()
        val page = app.launch { collect { seen += it } }
        withTimeout(5_000) { while (seen.isEmpty()) delay(5) }
        block(seen)
        page.cancel()
        page.join()
    }

    private suspend fun <T> List<T>.waitFor(wanted: T) = withTimeout(5_000) { while (lastOrNull() != wanted) delay(5) }

    @Test
    fun `a page that opens after a lock closed never gets the locked row`() = runBlocking {
        val rows = profile.rowsPerProfile(app, keepMs = 50, load = ::films)
        rows.page { it.waitFor(listOf("film of 1", "locked film of 1")) }
        delay(400)
        locked.value = true

        rows.page { seen ->
            seen.waitFor(listOf("film of 1"))
            assertEquals(emptyList<String>(), seen.flatMap { it.orEmpty() }.filter { it.startsWith("locked") })
        }
    }

    @Test
    fun `a page that opens for another profile never gets the rows of the one before`() = runBlocking {
        val rows = profile.rowsPerProfile(app, keepMs = 50, load = ::films)
        rows.page { it.waitFor(listOf("film of 1", "locked film of 1")) }
        delay(400)
        profile.value = 2L

        rows.page { seen ->
            seen.waitFor(listOf("film of 2", "locked film of 2"))
            assertEquals(emptyList<String>(), seen.flatMap { it.orEmpty() }.filter { it.endsWith("of 1") })
        }
    }

    @Test
    fun `another profile takes the rows away before its own are in`() = runBlocking {
        val rows = profile.rowsPerProfile(app) { id -> if (id == 1L) films(id) else flow { awaitCancellation() } }
        rows.page { seen ->
            seen.waitFor(listOf("film of 1", "locked film of 1"))
            profile.value = 2L
            seen.waitFor(null)
            assertNull(rows.value)
        }
    }

    @Test
    fun `back within a moment the page has its rows at once`() = runBlocking {
        val rows = profile.rowsPerProfile(app, load = ::films)
        rows.page { it.waitFor(listOf("film of 1", "locked film of 1")) }
        assertEquals(listOf("film of 1", "locked film of 1"), rows.first())
        // And a lock that closes in that moment counts.
        locked.value = true
        withTimeout(5_000) { while (rows.value != listOf("film of 1")) delay(5) }
    }

    @Test
    fun `a recording goes with its channel into a locked category while the page is open`() = runBlocking {
        val recording = RecordingEntity(
            id = 7, profileId = 1, sourceId = 1, channelId = 10, channelName = "Channel", streamUrl = "http://example.invalid/1.ts",
            title = "Show", programmeStartMs = 0, programmeStopMs = 1, startMs = 0, stopMs = 1,
        )
        var category = 3L
        val channelsWritten = MutableStateFlow(0)
        // Core remembers the category of a channel for a minute; without the playlist's word for it the row would stay.
        val rows = profile.rowsPerProfile(app) {
            channelsWritten.loadsAgain {
                flowOf(listOf(recording)).withoutSealed(flowOf(setOf(9L)), flowOf(true)) { ItemCategory.Found(category) }
            }
        }
        rows.map { list -> list?.map { it.id } }.let { ids ->
            withTimeout(5_000) { ids.first { it == listOf(7L) } }
            category = 9L
            channelsWritten.value++
            withTimeout(5_000) { ids.first { it == emptyList<Long>() } }
        }
        Unit
    }
}
