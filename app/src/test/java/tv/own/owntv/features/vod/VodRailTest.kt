package tv.own.owntv.features.vod

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.features.groups.ArrangedRail
import tv.own.owntv.features.live.ListRules
import tv.own.owntv.features.live.LiveRailItem

/** Profiles 1 and 2 share a playlist; what profile 1 has in All and in its favourites is not for profile 2. */
class VodRailTest {
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val folder = LiveKey.Folder(10)
    private val always = listOf(LiveRailItem(LiveKey.All), LiveRailItem(LiveKey.Favorites))

    private fun railOf(profile: Long, vararg playlists: Long) =
        ArrangedRail(profile, playlists.toList(), emptyList(), always + LiveRailItem(folder, title = "Folder of $profile"))

    private fun rulesOf(profile: Long, vararg playlists: Long, sealed: Set<Long> = emptySet()) =
        RailRules(profile, playlists.toList(), ListRules(SectionCustomizations(sealedCategoryIds = sealed), emptySet()))

    private val rail = MutableStateFlow<ArrangedRail?>(null)
    private val rules = MutableStateFlow<RailRules?>(null)

    /** What is in the groups of each profile. Null: still being counted. */
    private val totals = mapOf(1L to MutableStateFlow<Int?>(500), 2L to MutableStateFlow<Int?>(null))
    private val folderReads = CopyOnWriteArrayList<List<Long>>()

    private fun folders(ids: List<Long>): Flow<Map<LiveKey, Int>> = flow { folderReads += ids; emit(mapOf(folder to ids.sum().toInt())) }

    private val shown = vodRail(scope, rail, always, rules, ::folders) { _, of -> totals.getValue(of.profileId).filterNotNull() }

    private fun counts(others: Int, inFolder: Int) = mapOf(LiveKey.All to others, LiveKey.Favorites to others, folder to inFolder)

    private suspend fun waitFor(what: (VodRail) -> Boolean) = withTimeout(5_000) { shown.first(what) }

    private fun VodRail.isOf(profile: Long) = items.any { it.title == "Folder of $profile" }

    @After fun stop() = scope.cancel()

    @Test
    fun `the groups are there before their numbers`() = runBlocking {
        rail.value = railOf(2, 7)
        rules.value = rulesOf(2, 7)
        assertEquals(emptyMap<LiveKey, Int>(), waitFor { it.isOf(2) }.counts)
        totals.getValue(2).value = 3
        assertEquals(counts(3, inFolder = 7), waitFor { it.counts.isNotEmpty() }.counts)
    }

    @Test
    fun `read ahead the groups are there and nothing is counted until the page opens`() = runBlocking {
        val isOpen = MutableStateFlow(false)
        val ahead = vodRail(scope, rail, always, rules, ::folders, isOpen = isOpen) { _, _ -> flowOf(500) }
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        val menu = scope.launch { ahead.collect { } }
        withTimeout(5_000) { ahead.first { it.isOf(1) } }
        delay(100)
        assertEquals(emptyMap<LiveKey, Int>(), ahead.value.counts)
        assertTrue(folderReads.isEmpty())

        isOpen.value = true
        withTimeout(5_000) { ahead.first { it.counts == counts(500, inFolder = 7) } }
        menu.cancelAndJoin()
    }

    @Test
    fun `nothing is counted any more once the page is closed while the menu still reads ahead`() = runBlocking {
        val isOpen = MutableStateFlow(true)
        val inFolders = MutableStateFlow<Map<LiveKey, Int>>(mapOf(folder to 7))
        val inOthers = MutableStateFlow(500)
        val ahead = vodRail(scope, rail, always, rules, { inFolders }, isOpen = isOpen) { _, _ -> inOthers }
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        val menu = scope.launch { ahead.collect { } }
        withTimeout(5_000) { ahead.first { it.counts == counts(500, inFolder = 7) } }

        isOpen.value = false
        withTimeout(5_000) { listOf(inFolders, inOthers).forEach { read -> read.subscriptionCount.first { it == 0 } } }
        assertEquals("the numbers stay", counts(500, inFolder = 7), ahead.value.counts)

        inFolders.value = mapOf(folder to 8)
        isOpen.value = true
        withTimeout(5_000) { ahead.first { it.counts == counts(500, inFolder = 8) } }
        menu.cancelAndJoin()
    }

    @Test
    fun `the groups of the next profile never show the numbers of the one before`() = runBlocking {
        val seen = CopyOnWriteArrayList<VodRail>()
        val page = scope.launch { shown.collect { seen += it } }
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        waitFor { it.isOf(1) && it.counts == counts(500, inFolder = 7) }

        // The same playlist, so only the owner tells them apart. The groups come first, then the rules, then the numbers.
        rail.value = railOf(2, 7)
        waitFor { it.isOf(2) }
        delay(100)
        rules.value = rulesOf(2, 7)
        delay(100)
        assertEquals(emptyMap<LiveKey, Int>(), shown.value.counts)
        totals.getValue(2).value = 3
        waitFor { it.isOf(2) && it.counts == counts(3, inFolder = 7) }
        page.cancelAndJoin()

        assertTrue(seen.filter { it.isOf(2) }.all { it.counts.isEmpty() || it.counts == counts(3, inFolder = 7) })
        assertEquals("the folders were counted once for both", listOf(listOf(7L)), folderReads)
    }

    @Test
    fun `after a switch while the page was away the old numbers do not come back`() = runBlocking {
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        waitFor { it.counts.isNotEmpty() }
        delay(5_500) // nobody looks any more, so nothing is read and the last value is kept

        rail.value = railOf(2, 8)
        rules.value = rulesOf(2, 8)
        val seen = CopyOnWriteArrayList<VodRail>()
        val page = scope.launch { shown.collect { seen += it } }
        waitFor { it.isOf(2) }
        delay(100)
        page.cancelAndJoin()
        assertTrue(seen.filter { it.isOf(2) }.all { it.counts.isEmpty() })
    }

    @Test
    fun `coming back to the same groups their numbers are there at once`() = runBlocking {
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        waitFor { it.counts.isNotEmpty() }
        delay(5_500)

        totals.getValue(1).value = null
        val seen = CopyOnWriteArrayList<VodRail>()
        val page = scope.launch { shown.collect { seen += it } }
        delay(200)
        page.cancelAndJoin()
        assertTrue(seen.isNotEmpty() && seen.all { it.counts == counts(500, inFolder = 7) })
    }

    @Test
    fun `a lock is counted again without counting the folders again`() = runBlocking {
        val locked = vodRail(scope, rail, always, rules, ::folders) { _, of -> flowOf(if (of.rules.cust.sealedCategoryIds.isEmpty()) 500 else 90) }
        val page = scope.launch { locked.collect { } }
        rail.value = railOf(1, 7)
        rules.value = rulesOf(1, 7)
        withTimeout(5_000) { locked.first { it.counts == counts(500, inFolder = 7) } }
        rules.value = rulesOf(1, 7, sealed = setOf(10))
        withTimeout(5_000) { locked.first { it.counts == counts(90, inFolder = 7) } }
        assertEquals(1, folderReads.size)
        page.cancelAndJoin()
    }
}
