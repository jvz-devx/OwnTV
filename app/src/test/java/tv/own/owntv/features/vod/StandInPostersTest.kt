package tv.own.owntv.features.vod

import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class StandInPostersTest {
    private val found = mutableMapOf<Long, String>()
    private val asked = mutableListOf<Long>()

    private fun run(stored: Map<Long, String> = emptyMap(), steps: suspend (StandInPosters<Long>) -> Unit) = runBlocking {
        coroutineScope {
            val posters = StandInPosters<Long>(
                scope = this,
                id = { it },
                stored = { titles -> stored.filterKeys { it in titles } },
                lookUp = { asked += it; if (it == 9L) null else "found/$it" },
                onFound = { found += it },
            )
            steps(posters)
            coroutineContext.job.cancelChildren()
        }
    }

    @Test
    fun `a known poster is used without asking, the others are asked for, the last one first`() = run(mapOf(1L to "stored/1")) { posters ->
        listOf(1L, 2L, 3L).forEach(posters::failed)
        delay(500)
        assertEquals(mapOf(1L to "stored/1", 2L to "found/2", 3L to "found/3"), found)
        assertEquals(listOf(3L, 2L), asked)
    }

    @Test
    fun `a language in front of a title is left out of the question, a word is not`() {
        assertEquals("THE MOVIE 4K (2001)", lookUpName("NL THE MOVIE 4K (2001)"))
        listOf("DE DIRIGENT (2018)", "IT CHAPTER TWO", "US (2019)", "Nl The Movie", "EN| Heat", "NLX", "PL").forEach { assertEquals(it, lookUpName(it)) }
    }

    @Test
    fun `a title is asked for once, until it is forgotten`() = run { posters ->
        posters.failed(9L)
        delay(400)
        posters.failed(9L)
        delay(400)
        assertEquals(listOf(9L), asked)
        posters.forget(9L)
        posters.failed(9L)
        delay(400)
        assertEquals(listOf(9L, 9L), asked)
    }

    @Test
    fun `of what is on screen the first is asked for first, and what scrolled by never`() = run { posters ->
        posters.visible(listOf(1L, 2L, 3L))
        delay(100)
        posters.visible(listOf(4L, 5L, 6L))
        delay(1_200)
        assertEquals(listOf(4L, 5L, 6L), asked)
    }

    @Test
    fun `after a fast scroll only the last titles are asked for`() = run { posters ->
        (100L..199L).forEach(posters::failed)
        delay(500)
        assertEquals((199L downTo 180L).toList(), asked)
    }
}
