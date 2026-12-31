package tv.own.owntv.features.epg

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.live.LiveKey

class GuideLoadingTest {
    private fun channel(id: Long, name: String = "C$id", category: Long = 10) =
        ChannelEntity(id = id, sourceId = 1, categoryId = category, name = name, streamUrl = "http://x/$id.ts", remoteId = "$id")

    private val list = (1L..30L).map(::channel)

    private fun ids(channels: List<ChannelEntity>) = channels.map { it.id }

    @Test
    fun `the rows below are read ahead`() {
        assertEquals((6L..15L).toList(), ids(channelsAfter(list, 5, 4, 10)))
        assertEquals(listOf(29L, 30L), ids(channelsAfter(list, 28, 27, 10)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(list, 30, 29, 10)))
    }

    @Test
    fun `directional prefetch leads with travel direction and keeps a small buffer behind`() {
        // Scrolling down from row 10 (id 11): 5 below (12..16), then 2 above (10, 9).
        assertEquals(listOf(12L, 13L, 14L, 15L, 16L, 10L, 9L), ids(channelsInDirection(list, 11, 10, movingUp = false, ahead = 5, behind = 2)))
        // Scrolling up from row 10 (id 11): 5 above (10..6), then 2 below (12, 13).
        assertEquals(listOf(10L, 9L, 8L, 7L, 6L, 12L, 13L), ids(channelsInDirection(list, 11, 10, movingUp = true, ahead = 5, behind = 2)))
        // Clamped cleanly at the top and bottom edges.
        assertEquals(listOf(1L, 3L, 4L), ids(channelsInDirection(list, 2, 1, movingUp = true, ahead = 5, behind = 2)))
        assertEquals(listOf(30L, 28L, 27L), ids(channelsInDirection(list, 29, 28, movingUp = false, ahead = 5, behind = 2)))
    }

    @Test
    fun `a row of the list before finds its channel in the new one`() {
        assertEquals(listOf(6L, 7L), ids(channelsAfter(list.drop(2), 5, 4, 2)))
        assertEquals(listOf(6L, 7L), ids(channelsAfter(list, 5, 99, 2)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(list.take(3), 5, 4, 2)))
        assertEquals(emptyList<Long>(), ids(channelsAfter(emptyList(), 5, 4, 2)))
    }

    @Test
    fun `A to Z is the order of the names in lower case, equal names as they came`() {
        val names = listOf("beta", "Alpha", "Éclair", "alpha", "ALPHA", "eclair", "İz", "iz", "Zulu", "3sat", "éa", "", "Beta")
        val channels = names.mapIndexed { i, name -> channel(i + 1L, name) }
        val expected = channels.sortedWith(compareBy { it.name.lowercase() })
        assertEquals(ids(expected), ids(channels.sortedWith(byNameIgnoringCase(channels))))
        assertEquals(ids(expected), ids(channels.sortedWith(byNameIgnoringCase(emptyList()))))
    }

    @Test
    fun `a list read ahead serves the guide that opens on it, while it is read and shortly after`() {
        val ahead = GuideReadAhead("", LiveKey.Folder(20))
        assertTrue(ahead.serves(LiveKey.Folder(20), "", now = 1_000))
        assertFalse(ahead.serves(LiveKey.Folder(30), "", now = 1_000))
        assertFalse(ahead.serves(null, "", now = 1_000))
        assertFalse(ahead.serves(LiveKey.Folder(20), "news", now = 1_000))
        ahead.readAt = 2_000
        assertTrue(ahead.serves(LiveKey.Folder(20), "", now = 6_999))
        assertFalse(ahead.serves(LiveKey.Folder(20), "", now = 7_000))
    }

    private fun guideOf(category: LiveKey?, vararg ids: Long) =
        EpgUiState(channels = ids.map { channel(it) }, category = category, loading = false)

    private val groupA = LiveKey.Folder(20)
    private val groupB = LiveKey.Folder(30)

    @Test
    fun `going past the other guide in the menu keeps the list of this one`() {
        val lists = GuideLists()
        lists.put(guideOf(groupB, 3, 4), readFor = null)
        val ahead = GuideReadAhead("", groupA)
        lists.startAhead(ahead)
        lists.put(guideOf(groupA, 1, 2), ahead)
        assertEquals(listOf(3L, 4L), ids(lists.shown.value.channels))
        assertTrue(lists.holds(groupA, "") && lists.holds(groupB, ""))
        lists.open(groupB, "")
        assertEquals(groupB, lists.shown.value.category)
        assertFalse(lists.holds(groupA, ""))
    }

    @Test
    fun `the guide opens on the list read ahead for it, also when it is there later`() {
        for (readFirst in listOf(true, false)) {
            val lists = GuideLists()
            lists.put(guideOf(groupB, 3, 4), readFor = null)
            val ahead = GuideReadAhead("", groupA)
            lists.startAhead(ahead)
            if (readFirst) lists.put(guideOf(groupA, 1, 2), ahead)
            lists.open(groupA, "")
            if (!readFirst) lists.put(guideOf(groupA, 1, 2), ahead)
            assertEquals(listOf(1L, 2L), ids(lists.shown.value.channels))
            assertNull(lists.ahead)
        }
    }

    @Test
    fun `a guide that had no list does not open on the channels of the other`() {
        val lists = GuideLists()
        val ahead = GuideReadAhead("", groupA)
        lists.startAhead(ahead)
        lists.put(guideOf(groupA, 1, 2), ahead)
        assertEquals(listOf(1L, 2L), ids(lists.shown.value.channels)) // there for the first frame
        lists.open(groupB, "")
        assertEquals(EpgUiState(), lists.shown.value)
    }

    // --- How long the list is kept ---

    private fun keeping(test: suspend (GuideListKeeper, letGo: () -> Int) -> Unit) = runBlocking {
        val job = Job()
        var letGo = 0
        try { test(GuideListKeeper(CoroutineScope(Dispatchers.Unconfined + job), afterMs = 30) { letGo++ }) { letGo } } finally { job.cancel() }
    }

    @Test
    fun `the list goes a while after the guide was left, and not when the user is back in time`() = keeping { keeper, letGo ->
        keeper.place(inGuide = false)
        keeper.place(inGuide = true)
        delay(90)
        assertEquals(0, letGo())
        keeper.place(inGuide = false)
        delay(90)
        assertEquals(1, letGo())
    }

    @Test
    fun `a list read as the guide opens does not go while the user is there`() = keeping { keeper, letGo ->
        keeper.place(inGuide = true)
        keeper.startOver()
        delay(90)
        assertEquals(0, letGo())
    }

    @Test
    fun `a list read for a guide that is not opened goes`() = keeping { keeper, letGo ->
        keeper.place(inGuide = false)
        delay(90)
        keeper.startOver()
        delay(90)
        assertEquals(2, letGo())
    }

    // --- What changes under the guide ---

    private val onScreen = MutableStateFlow(true)
    private val feeds = MutableStateFlow(listOf(1L, 2L))
    private val reading = MutableStateFlow(false)
    private val stored = mapOf(1L to MutableStateFlow(100), 2L to MutableStateFlow(50))
    private val changes = mutableListOf<Int>()

    /** How many counts are being kept up to date: each of them is read again after every write. */
    private fun counting() = stored.values.sumOf { it.subscriptionCount.value }

    private fun watching(test: () -> Unit) {
        val job = Job()
        guideDataChanges(onScreen, feeds, reading, { stored.getValue(it) }, startMs = 0, settleMs = 0)
            .onEach { changes += it }
            .launchIn(CoroutineScope(Dispatchers.Unconfined + job))
        try { test() } finally { job.cancel() }
    }

    @Test
    fun `what is there when the guide opens is no change, what comes after it is`() = watching {
        assertEquals(emptyList<Int>(), changes)
        stored.getValue(1).value = 120
        assertEquals(listOf(170), changes)
        feeds.value = listOf(1L)
        assertEquals(listOf(170, 120), changes)
        feeds.value = emptyList()
        assertEquals(listOf(170, 120, 0), changes)
    }

    @Test
    fun `a feed that is being read is counted once, at its end`() = watching {
        assertEquals(2, counting())
        reading.value = true
        assertEquals(0, counting())
        for (batch in 1..5) stored.getValue(1).value = 100 + batch * 10
        assertEquals(emptyList<Int>(), changes)
        reading.value = false
        assertEquals(listOf(200), changes)
    }

    @Test
    fun `a feed that changed nothing reloads nothing`() = watching {
        reading.value = true
        reading.value = false
        assertEquals(emptyList<Int>(), changes)
    }

    @Test
    fun `a feed being read while the guide opens is a change at its end`() {
        reading.value = true
        watching {
            assertEquals(emptyList<Int>(), changes)
            reading.value = false
            assertEquals(listOf(150), changes)
        }
    }

    @Test
    fun `nothing is counted while the guide is not on screen`() {
        onScreen.value = false
        watching {
            assertEquals(0, counting())
            stored.getValue(1).value = 130
            // It read this itself when it opened.
            onScreen.value = true
            assertEquals(2, counting())
            assertEquals(emptyList<Int>(), changes)
            stored.getValue(1).value = 140
            assertEquals(listOf(190), changes)
            onScreen.value = false
            stored.getValue(1).value = 150
            assertEquals(0, counting())
            assertEquals(listOf(190), changes)
        }
    }

    // --- Locks ---

    private fun locks(vararg folders: Long) = SectionCustomizations(sealedCategories = folders.map { "1:$it" }.toSet(), sealedCategoryIds = folders.toSet())

    private val shown = EpgUiState(
        channels = listOf(channel(1, category = 10), channel(2, category = 20), channel(3, category = 10)),
        windowStart = 5, windowEnd = 9, loading = false,
    )

    @Test
    fun `a lock that closes takes its channels out of the list at once`() {
        val left = shown.withoutLocked(locks(20))
        assertEquals(listOf(1L, 3L), ids(left.channels))
        assertFalse(left.loading)
        assertEquals(5L, left.windowStart)
        assertSame(shown, shown.withoutLocked(locks(30)))
        assertSame(shown, shown.withoutLocked(SectionCustomizations()))
    }

    @Test
    fun `the list of a locked group is empty and waits, without a word about the guide`() {
        for (group in listOf(LiveKey.Folder(20), LiveKey.Custom("own"))) {
            val cust = locks(20).let { it.copy(sealedCategories = it.sealedCategories + "own") }
            val left = shown.copy(category = group, message = EpgMessage.EmptyGroup).withoutLocked(cust)
            assertEquals(emptyList<ChannelEntity>(), left.channels)
            assertTrue(left.loading)
            assertNull(left.message)
            assertEquals(group, left.category)
        }
    }

    // --- Row cache memory limits ---

    private fun programmes(count: Int) = (1..count).map {
        tv.own.owntv.core.database.entity.EpgProgrammeEntity(
            id = it.toLong(), sourceId = 1, epgChannelId = "g", startMs = it * 1_000L, stopMs = (it + 1) * 1_000L, title = "P$it",
        )
    }

    @Test
    fun `guide row cache caps total programmes as well as rows and lowers on low memory`() {
        val cache = GuideRowCache(maxRows = 240, maxProgrammes = 25_000)
        for (i in 1..300) {
            cache.put("$i|0|g$i", i.toLong(), programmes(500))
        }
        assertTrue(cache.programmeCount() <= 25_000)
        assertTrue(cache.rowCount() <= 50)
        cache.setMaxProgrammes(12_000)
        assertTrue(cache.programmeCount() <= 12_000)
        assertTrue(cache.rowCount() <= 24)
    }

    @Test
    fun `guide row cache never evicts rows currently on screen`() {
        val cache = GuideRowCache(maxRows = 10, maxProgrammes = 500)
        cache.setVisibleChannels(longArrayOf(1L, 2L))
        // Two visible rows alone exceed the 500-programme cap; neither may be evicted while on screen.
        cache.put("1|0|g1", 1L, programmes(300))
        cache.put("2|0|g2", 2L, programmes(300))
        // Add off-screen rows that push further past the limit; off-screen rows are evicted first.
        cache.put("3|0|g3", 3L, programmes(200))
        cache.put("4|0|g4", 4L, programmes(200))
        assertEquals(300, cache.get("1|0|g1")?.size)
        assertEquals(300, cache.get("2|0|g2")?.size)
        assertNull(cache.get("3|0|g3"))
        assertNull(cache.get("4|0|g4"))
        // Once row 1 scrolls off screen, trimming evicts it to return under the limit.
        cache.setVisibleChannels(longArrayOf(2L))
        assertNull(cache.get("1|0|g1"))
        assertEquals(300, cache.get("2|0|g2")?.size)
        assertTrue(cache.programmeCount() <= 500)
    }

    @Test
    fun `write tracker forces cache clear on equal-count sync and catches delayed prunes after busy loads`() = runBlocking {
        val tracker = GuideWriteTracker()
        var storedCount = 1_000
        var newestId: Long? = 5_000L
        var lastStored = -1
        var lastNewest: Long? = null
        var lastHas = false
        var fullCountQueries = 0

        suspend fun simulateLoad(forceFull: Boolean = false, reset: Boolean = false): Pair<Boolean, Boolean> {
            val token = tracker.beginLoad(forceFullCount = forceFull, windowOrSourceReset = reset)
            val stamp = checkGuideDataStamp(
                needFullCount = token.needFullCount,
                lastStored = lastStored,
                lastNewestId = lastNewest,
                lastHasProgrammes = lastHas,
                countForSources = { fullCountQueries++; storedCount },
                newestProgrammeId = { newestId },
                hasProgrammes = { storedCount > 0 },
            )
            val writeChanged = tracker.finishLoad(token, fullCountChecked = stamp.fullCount != null)
            val invalidated = stamp.changed || writeChanged
            lastNewest = stamp.newestId
            lastHas = stamp.hasProgrammes
            if (stamp.fullCount != null) lastStored = stamp.fullCount
            return token.needFullCount to invalidated
        }

        // 1. Initial load runs full count and acknowledges gen 0.
        val (firstFull, firstInvalidated) = simulateLoad(reset = true)
        assertTrue(firstFull)
        assertTrue(firstInvalidated)
        assertEquals(1, fullCountQueries)

        // 2. Idle filter load skips full count and reuses cache.
        val (idleFull, idleInvalidated) = simulateLoad()
        assertFalse(idleFull)
        assertFalse(idleInvalidated)
        assertEquals(1, fullCountQueries)

        // 3. In-place sync updates descriptions reusing IDs: count AND MAX(id) stay equal.
        assertFalse(tracker.onSyncActive(true))
        assertTrue(tracker.onSyncActive(false))
        val (afterEqualSyncFull, afterEqualSyncInvalidated) = simulateLoad()
        assertTrue(afterEqualSyncFull)
        assertTrue(afterEqualSyncInvalidated)
        assertEquals(2, fullCountQueries)

        // 4. Busy sync + overlapping filter load before final prune (count drops, MAX(id) unchanged).
        assertFalse(tracker.onSyncActive(true))
        // Filter load runs while sync is still active (before final prune): must NOT acknowledge sync completion.
        val (duringBusyFull, duringBusyInvalidated) = simulateLoad()
        assertTrue(duringBusyFull)
        assertTrue(duringBusyInvalidated)
        assertEquals(3, fullCountQueries)
        // Final prune deletes older rows without moving MAX(id), then sync finishes.
        storedCount = 800
        assertTrue(tracker.onSyncActive(false))
        // Subsequent filter load still runs full count, detects the prune and invalidates rows.
        val (afterPruneFull, afterPruneInvalidated) = simulateLoad()
        assertTrue(afterPruneFull)
        assertTrue(afterPruneInvalidated)
        assertEquals(4, fullCountQueries)
        assertEquals(800, lastStored)

        // 5. Once idle and acknowledged, filter loads skip full count again.
        val (settledFull, settledInvalidated) = simulateLoad()
        assertFalse(settledFull)
        assertFalse(settledInvalidated)
        assertEquals(4, fullCountQueries)
    }
}
