package tv.own.owntv.features.live

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.model.MediaType

class LiveListRulesTest {

    private fun group(id: Long, name: String = "Group $id") =
        CategoryEntity(id = id, sourceId = 1, mediaType = MediaType.LIVE, name = name, remoteId = "$id")
    private val groups = (1L..3L).map(::group)
    private fun hiding(vararg ids: Long) = SectionCustomizations(hiddenCategories = ids.map { CustomizeKeys.category(group(it)) }.toSet())

    @Test
    fun `the first rules already hide the hidden groups`() = runBlocking {
        val seen = listRules(flowOf(groups), flowOf(hiding(2)), flowOf(false)).toList()
        assertEquals(listOf(null, ListRules(hiding(2), setOf(2L))), seen)
    }

    @Test
    fun `there are no rules before the groups are read`() = runBlocking {
        val read = MutableSharedFlow<List<CategoryEntity>>(replay = 1)
        val rules = MutableStateFlow<ListRules?>(null)
        val job = launch(Dispatchers.Default) { listRules(read, flowOf(hiding(1)), flowOf(false)).collect { rules.value = it } }
        delay(50)
        assertNull(rules.value)
        read.emit(groups)
        assertEquals(setOf(1L), withTimeout(5_000) { rules.filterNotNull().first() }.hiddenCats)
        job.cancel()
    }

    @Test
    fun `new edits never come with the hidden groups of the old ones`() = runBlocking {
        val edits = MutableStateFlow(hiding(1))
        val seen = mutableListOf<ListRules>()
        withTimeout(5_000) {
            listRules(flowOf(groups), edits, flowOf(false)).filterNotNull().first { rules ->
                seen += rules
                if (rules.cust == hiding(1)) edits.value = hiding(1, 3)
                rules.cust == hiding(1, 3)
            }
        }
        assertTrue(seen.all { it.hiddenCats == if (it.cust == hiding(1)) setOf(1L) else setOf(1L, 3L) })
    }

    @Test
    fun `a child's profile hides groups for adults as well`() = runBlocking {
        val withAdult = groups + group(9, "XXX Adults")
        assertEquals(setOf(9L), listRules(flowOf(withAdult), flowOf(SectionCustomizations()), flowOf(true)).toList().last()?.hiddenCats)
        assertEquals(emptySet<Long>(), listRules(flowOf(withAdult), flowOf(SectionCustomizations()), flowOf(false)).toList().last()?.hiddenCats)
    }

    @Test
    fun `focus requester map prunes detached rows while preserving visible window and kept indices`() {
        val map = HashMap<Int, String>()
        for (i in 0..120) map[i] = "f$i"
        pruneIndexMap(map, visibleStart = 50, visibleEnd = 60, keepIndices = intArrayOf(0, 99), limit = 64)
        assertTrue(0 in map)
        assertTrue(99 in map)
        assertTrue(42 in map)
        assertTrue(68 in map)
        assertTrue(10 !in map)
        assertTrue(110 !in map)
    }
}
