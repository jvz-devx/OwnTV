package tv.own.owntv.features.downloads

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.database.entity.DownloadEntity
import tv.own.owntv.core.database.entity.RecordingEntity
import tv.own.owntv.core.model.DownloadStatus
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.model.RecordingStatus
import tv.own.owntv.features.recordings.sameRecordingPageRows

class DownloadsStateTest {

    private fun download(
        id: Long,
        itemId: Long = id * 10,
        mediaType: MediaType = MediaType.MOVIE,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        downloadedBytes: Long = 0L,
        totalBytes: Long = 1_000L,
        filePath: String? = "/tmp/d$id.mp4",
        updatedAt: Long = 0L,
    ) = DownloadEntity(
        id = id,
        profileId = 1L,
        mediaType = mediaType,
        itemId = itemId,
        title = "Title $id",
        streamUrl = "http://example.invalid/$id.mp4",
        filePath = filePath,
        status = status,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        createdAt = id,
        updatedAt = updatedAt,
    )

    private fun recording(
        id: Long,
        status: RecordingStatus = RecordingStatus.RECORDING,
        bytes: Long = 0L,
        updatedAt: Long = 0L,
    ) = RecordingEntity(
        id = id,
        profileId = 1L,
        sourceId = 1L,
        channelId = 10L,
        channelName = "Ch 10",
        streamUrl = "http://example.invalid/r$id.ts",
        title = "Show $id",
        programmeStartMs = 1_000L,
        programmeStopMs = 2_000L,
        startMs = 1_000L,
        stopMs = 2_000L,
        status = status,
        bytes = bytes,
        createdAt = id,
        updatedAt = updatedAt,
    )

    @Test
    fun `visibility cache rechecks after a catalogue sync even when kids and lock settings are unchanged`() = runBlocking {
        val cache = DownloadVisibilityCache()
        var movieRestricted = false
        var checks = 0
        val d1 = download(1, status = DownloadStatus.COMPLETED)
        val d2 = download(2, status = DownloadStatus.RUNNING, downloadedBytes = 100L)

        // Initial check on kids profile: movie 1 is allowed.
        val first = cache.filter(listOf(d1, d2), rulesKey = "kids:rev=1", noRules = false) { d ->
            checks++
            d.id == 1L && movieRestricted
        }
        assertEquals(listOf(1L, 2L), first.map { it.id })
        assertEquals(2, checks)

        // Progress tick on d2 with same catalogue revision: reuses cached visibility answers.
        val tick = cache.filter(listOf(d1, d2.copy(downloadedBytes = 500L)), rulesKey = "kids:rev=1", noRules = false) { d ->
            checks++
            d.id == 1L && movieRestricted
        }
        assertEquals(listOf(1L, 2L), tick.map { it.id })
        assertEquals(2, checks)

        // A playlist sync moves movie 1 into an adult folder (or deletes it): catalogue revision bumps.
        movieRestricted = true
        val afterSync = cache.filter(listOf(d1, d2), rulesKey = "kids:rev=2", noRules = false) { d ->
            checks++
            d.id == 1L && movieRestricted
        }
        assertEquals(listOf(2L), afterSync.map { it.id })
        assertEquals(4, checks)

        // Same download id pointing at a different itemId is never served from the old item's entry,
        // and removed downloads are pruned from the cache.
        val replaced = d2.copy(itemId = 999L)
        val afterReplace = cache.filter(listOf(replaced), rulesKey = "kids:rev=2", noRules = false) { d ->
            checks++
            d.itemId == 999L
        }
        assertTrue(afterReplace.isEmpty())
        assertEquals(5, checks)
        assertEquals(1, cache.cachedSize())
    }

    @Test
    fun `details cache scopes by item identity, retries misses after sync, and prunes deleted rows`() = runBlocking {
        val cache = DownloadDetailsCache()
        var metadataAvailable = false
        var lookups = 0
        val d1 = download(1, itemId = 100L)
        val d2 = download(2, itemId = 200L)

        // Initial miss on d1 is cached within the same catalogue revision.
        val first = cache.resolve(listOf(d1, d2), catalogueRev = 1L) { d ->
            lookups++
            if (d.itemId == 100L && !metadataAvailable) null else DownloadDetails("Meta ${d.itemId}", null)
        }
        assertEquals(setOf(2L), first.keys)
        assertEquals(2, lookups)

        // Same revision + same identities: no extra lookups.
        cache.resolve(listOf(d1, d2), catalogueRev = 1L) { lookups++; null }
        assertEquals(2, lookups)

        // Item identity changes on same download id: re-queried instead of hitting stale id entry.
        val changedItem = d1.copy(itemId = 101L)
        val afterItemChange = cache.resolve(listOf(changedItem), catalogueRev = 1L) { d ->
            lookups++
            DownloadDetails("Meta ${d.itemId}", null)
        }
        assertEquals("Meta 101", afterItemChange[1L]?.title)
        assertEquals(3, lookups)
        assertEquals(1, cache.cachedSize()) // d2 and old d1(100) pruned

        // Catalogue sync arrives: previous miss is retried and succeeds.
        metadataAvailable = true
        val afterSync = cache.resolve(listOf(d1), catalogueRev = 2L) { d ->
            lookups++
            DownloadDetails("Meta ${d.itemId}", null)
        }
        assertEquals("Meta 100", afterSync[1L]?.title)
        assertEquals(4, lookups)
    }

    @Test
    fun `page row equality ignores running byte and timestamp ticks but notices status or size changes`() {
        val r1 = download(1, status = DownloadStatus.RUNNING, downloadedBytes = 100L, totalBytes = 1_000L, updatedAt = 1L)
        val r2 = download(1, status = DownloadStatus.RUNNING, downloadedBytes = 900L, totalBytes = 1_000L, updatedAt = 2L)
        assertTrue(sameDownloadPageRows(listOf(r1), listOf(r2)))
        // Total size arriving or status changing must still emit.
        assertFalse(sameDownloadPageRows(listOf(r1), listOf(r1.copy(totalBytes = 2_000L))))
        assertFalse(sameDownloadPageRows(listOf(r1), listOf(r1.copy(status = DownloadStatus.PAUSED, downloadedBytes = 900L))))
        assertFalse(sameDownloadPageRows(listOf(r1), listOf(r1.copy(status = DownloadStatus.COMPLETED))))

        val rec1 = recording(1, status = RecordingStatus.RECORDING, bytes = 100L, updatedAt = 1L)
        val rec2 = recording(1, status = RecordingStatus.RECORDING, bytes = 500_000L, updatedAt = 2L)
        assertTrue(sameRecordingPageRows(listOf(rec1), listOf(rec2)))
        assertFalse(sameRecordingPageRows(listOf(rec1), listOf(rec1.copy(status = RecordingStatus.COMPLETED, bytes = 500_000L))))
    }

    @Test
    fun `storage refresh fires immediately on deletion or completion and throttles running byte ticks`() = runBlocking {
        val source = MutableStateFlow<List<DownloadEntity>?>(
            listOf(download(1, status = DownloadStatus.RUNNING, downloadedBytes = 100L)),
        )
        var ticks = 0
        val job = launch {
            source.storageRefreshTriggers(throttleMs = 300L).collect { ticks++ }
        }
        delay(40L)
        assertEquals(1, ticks)

        // Rapid byte ticks within the throttle window do not immediately trigger extra storage reads.
        source.value = listOf(download(1, status = DownloadStatus.RUNNING, downloadedBytes = 200L))
        source.value = listOf(download(1, status = DownloadStatus.RUNNING, downloadedBytes = 300L))
        delay(60L)
        assertEquals(1, ticks)

        // Completion or deletion bypasses the throttle window immediately.
        source.value = listOf(download(1, status = DownloadStatus.COMPLETED, downloadedBytes = 1_000L))
        delay(40L)
        assertEquals(2, ticks)

        source.value = emptyList()
        delay(40L)
        assertEquals(3, ticks)

        job.cancel()
    }
}
