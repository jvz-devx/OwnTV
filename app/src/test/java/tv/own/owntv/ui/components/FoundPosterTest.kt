package tv.own.owntv.ui.components

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoundPosterTest {

    private val dead = "http://panel.example/poster.jpg"
    private val saved = "https://tmdb.example/saved.jpg"
    private val online = "https://posters.example/poster.jpg"

    /** Every search that was made, in order; an online one with the poster it replaces. */
    private val asked = mutableListOf<String>()

    private fun poster(failedUrl: String? = null) = FoundPoster(failedUrl) { it.startsWith("https://tmdb.example/") }

    private fun FoundPoster.look(first: String?, second: String? = null) = runBlocking {
        look(find = { asked += "find"; first }, findOnline = { asked += "online for $it"; second })
    }

    @Test
    fun `a poster that was found is not looked up again`() {
        val found = poster()
        found.look(online)
        found.look("https://posters.example/second.jpg")
        assertEquals(listOf("find"), asked)
        assertEquals(online, found.picture)
    }

    @Test
    fun `a poster from the service that does not load is the end of it`() {
        val found = poster(dead)
        found.look(online)
        found.onFailed(online)
        found.look(saved, online)
        assertEquals(listOf("find"), asked)
        assertNull(found.picture)
        assertFalse(found.loaded)
    }

    @Test
    fun `a saved poster that does not load gets one search online`() {
        val found = poster(dead)
        found.look(saved)
        found.onFailed(saved)
        assertNull("the placeholder in between", found.picture)
        found.look(saved, online)
        assertEquals(listOf("find", "online for $saved"), asked)
        assertEquals(online, found.picture)
    }

    @Test
    fun `there is no third poster, not even after a saved one`() {
        for (second in listOf(online, "https://tmdb.example/other.jpg")) {
            asked.clear()
            val found = poster()
            found.look(saved)
            found.onFailed(saved)
            found.look(saved, second)
            found.onFailed(second)
            found.look(saved, online)
            assertEquals(listOf("find", "online for $saved"), asked)
            assertNull(found.picture)
        }
    }

    @Test
    fun `a saved poster that loads is never searched for online`() {
        val found = poster()
        found.look(saved)
        found.onLoaded()
        found.look(saved, online)
        assertEquals(listOf("find"), asked)
        assertEquals(saved, found.picture)
    }

    @Test
    fun `an address that failed is never the answer`() {
        val found = poster(dead)
        for (answer in listOf(dead, " ")) {
            found.look(answer)
            assertNull(found.picture)
        }
        found.look(saved)
        found.onFailed(saved)
        for (answer in listOf(dead, saved)) {
            found.look(null, answer)
            assertNull(found.picture)
        }
    }

    @Test
    fun `without an answer it is asked again the next time the title is on screen`() {
        val found = poster()
        found.look(null)
        found.look(saved)
        found.onFailed(saved)
        found.look(null, null)
        found.look(null, online)
        assertEquals(listOf("find", "find", "online for $saved", "online for $saved"), asked)
        assertEquals(online, found.picture)
    }

    @Test
    fun `a late error of a picture that is no longer drawn changes nothing`() {
        val found = poster()
        found.look(saved)
        found.onFailed(saved)
        found.look(null, online)
        found.onLoaded()
        found.onFailed(saved)
        assertEquals(online, found.picture)
        assertTrue(found.loaded)
    }

    /** What happens when a poster scrolls away during its search and its place in the list goes to another title. */
    @Test
    fun `a search that was stopped leaves nothing behind, also not for the next title`() = runBlocking {
        val answer = CompletableDeferred<String>()
        val gone = poster()
        val search = launch(start = CoroutineStart.UNDISPATCHED) { gone.look({ answer.await() }, { null }) }
        search.cancelAndJoin()
        val next = poster()
        answer.complete(online)
        assertNull(gone.picture)
        assertNull(next.picture)
        next.look({ "https://posters.example/next.jpg" }, { null })
        assertEquals("https://posters.example/next.jpg", next.picture)
        // Back on screen, the first one starts over.
        gone.look({ online }, { null })
        assertEquals(online, gone.picture)
    }

    @Test
    fun `the placeholder is drawn until the picture is there, and again when it fails`() {
        val found = poster()
        found.look(saved)
        assertFalse(found.loaded)
        found.onLoaded()
        assertTrue(found.loaded)
        found.onFailed(saved)
        assertFalse(found.loaded)
    }
}
