package tv.own.owntv.features.shell.components

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.download.DownloadActivityTracker
import tv.own.owntv.core.recording.RecordingProgress
import tv.own.owntv.core.sync.EpgActivityTracker
import tv.own.owntv.core.sync.ImportStage
import tv.own.owntv.core.sync.SyncActivityTracker
import tv.own.owntv.core.sync.TrendingActivityTracker

@OptIn(ExperimentalCoroutinesApi::class)
class SyncStatusPillTest {

    @Test
    fun `idle, start, counter ticks, finish, and a short second job inside 250 ms deliver immediately`() = runBlocking {
        val catalog = MutableStateFlow<Map<Long, SyncActivityTracker.ActiveSync>>(emptyMap())
        val epg = MutableStateFlow<Map<Long, EpgActivityTracker.ActiveEpgSync>>(emptyMap())
        val trending = MutableStateFlow<Map<Long, TrendingActivityTracker.ActiveBuild>>(emptyMap())
        val download = MutableStateFlow<DownloadActivityTracker.ActiveDownload?>(null)
        val recordings = MutableStateFlow<Map<Long, RecordingProgress>>(emptyMap())
        val sports = MutableStateFlow(false)

        val observed = mutableListOf<PillRowStructure>()
        val job = launch(Dispatchers.Unconfined) {
            observePillRowStructure(catalog, epg, trending, download, recordings, sports).collect {
                observed.add(it)
            }
        }

        // Starts idle.
        assertEquals(listOf(PillRowStructure()), observed)

        // Start catalog 1.
        catalog.value = mapOf(1L to SyncActivityTracker.ActiveSync(1L, "One"))
        assertEquals(2, observed.size)
        assertEquals(listOf(SyncRowKey.Catalog(1L)), observed.last().rows)
        assertTrue(observed.last().hasCatalog)

        // Counter-only ticks must not emit structural updates.
        catalog.value = mapOf(1L to SyncActivityTracker.ActiveSync(1L, "One", ImportStage(liveProcessed = 10, liveActive = true)))
        catalog.value = mapOf(1L to SyncActivityTracker.ActiveSync(1L, "One", ImportStage(liveProcessed = 50, liveActive = true)))
        assertEquals("counter updates must not rebuild row structure", 2, observed.size)

        // Finish catalog 1 -> immediately returns to idle.
        catalog.value = emptyMap()
        assertEquals(3, observed.size)
        assertFalse(observed.last().anyActive)

        // Second short job starts and ends immediately (well inside 250 ms) -> never dropped.
        catalog.value = mapOf(2L to SyncActivityTracker.ActiveSync(2L, "Quick"))
        assertEquals(4, observed.size)
        assertEquals(listOf(SyncRowKey.Catalog(2L)), observed.last().rows)

        catalog.value = emptyMap()
        assertEquals(5, observed.size)
        assertFalse(observed.last().anyActive)

        job.cancel()
    }

    @Test
    fun `overlapping jobs keep priority order and switch cleanly without lag`() = runBlocking {
        val catalog = MutableStateFlow<Map<Long, SyncActivityTracker.ActiveSync>>(emptyMap())
        val epg = MutableStateFlow<Map<Long, EpgActivityTracker.ActiveEpgSync>>(emptyMap())
        val trending = MutableStateFlow<Map<Long, TrendingActivityTracker.ActiveBuild>>(emptyMap())
        val download = MutableStateFlow<DownloadActivityTracker.ActiveDownload?>(null)
        val recordings = MutableStateFlow<Map<Long, RecordingProgress>>(emptyMap())
        val sports = MutableStateFlow(false)

        val observed = mutableListOf<PillRowStructure>()
        val job = launch(Dispatchers.Unconfined) {
            observePillRowStructure(catalog, epg, trending, download, recordings, sports).collect {
                observed.add(it)
            }
        }

        epg.value = mapOf(5L to EpgActivityTracker.ActiveEpgSync(5L, "Guide"))
        trending.value = mapOf(3L to TrendingActivityTracker.ActiveBuild(3L, "Trend"))
        catalog.value = mapOf(2L to SyncActivityTracker.ActiveSync(2L, "Catalog"))
        download.value = DownloadActivityTracker.ActiveDownload(id = 9L, title = "Film", downloadedBytes = 10L, totalBytes = 100L)
        recordings.value = mapOf(7L to RecordingProgress(id = 7L, title = "Show", channelName = "Ch", bytes = 1_048_576L, stopMs = 60_000L))
        sports.value = true

        assertEquals(
            listOf(
                SyncRowKey.Recording(7L),
                SyncRowKey.Download(9L),
                SyncRowKey.Catalog(2L),
                SyncRowKey.Trending(3L),
                SyncRowKey.TrendingDetail(3L),
                SyncRowKey.Epg(5L),
                SyncRowKey.Sports,
            ),
            observed.last().rows,
        )

        // Recording finishes while other jobs continue: drops immediately from the row list.
        recordings.value = emptyMap()
        assertFalse(SyncRowKey.Recording(7L) in observed.last().rows)
        assertTrue(SyncRowKey.Download(9L) in observed.last().rows)

        // Download switches directly from id 9 to id 10.
        download.value = DownloadActivityTracker.ActiveDownload(id = 10L, title = "Next", downloadedBytes = 0L, totalBytes = 100L)
        assertEquals(SyncRowKey.Download(10L), observed.last().rows.first())

        job.cancel()
    }

    @Test
    fun `task slice flow delivers stage and counter updates immediately and ignores sibling tasks`() = runBlocking {
        val active = MutableStateFlow(
            mapOf(
                1L to TrendingActivityTracker.ActiveBuild(1L, "A", stage = TrendingActivityTracker.Stage.STARTING),
                2L to TrendingActivityTracker.ActiveBuild(2L, "B", stage = TrendingActivityTracker.Stage.STARTING),
            ),
        )
        val seen = mutableListOf<TrendingActivityTracker.Stage?>()
        val job = launch(Dispatchers.Unconfined) {
            observeTaskSlice(active, 1L).collect { seen.add(it?.stage) }
        }

        // Sibling task 2 advances: task 1's slice must not re-emit.
        active.value = active.value + (2L to TrendingActivityTracker.ActiveBuild(2L, "B", stage = TrendingActivityTracker.Stage.PREPARING))
        assertEquals(listOf(TrendingActivityTracker.Stage.STARTING), seen)

        // Task 1 advances through stages and completes immediately.
        active.value = active.value + (1L to TrendingActivityTracker.ActiveBuild(1L, "A", stage = TrendingActivityTracker.Stage.RECEIVED, candidates = 20))
        active.value = active.value + (1L to TrendingActivityTracker.ActiveBuild(1L, "A", stage = TrendingActivityTracker.Stage.PUBLISHING, matched = 8))
        active.value = active.value - 1L

        assertEquals(
            listOf(
                TrendingActivityTracker.Stage.STARTING,
                TrendingActivityTracker.Stage.RECEIVED,
                TrendingActivityTracker.Stage.PUBLISHING,
                null,
            ),
            seen,
        )
        job.cancel()
    }

    @Test
    fun `recording size formatter keeps one decimal place in the active locale`() {
        assertEquals("1.5", recordingSizeFormat(Locale.US).format(1.5))
        assertEquals("1,5", recordingSizeFormat(Locale.GERMANY).format(1.5))
    }
}
