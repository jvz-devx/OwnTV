package tv.own.owntv.ui.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which still pictures are kept. The number of a picture is also its size. */
class LookShelfTest {
    private fun shelf(most: Int) = LookShelf<String, Int>(most) { it }

    private fun LookShelf<String, Int>.visit(name: String, size: Int) {
        take(name, null)
        this[name] = size
        leave(name)
    }

    @Test
    fun `the one that was left last always stays`() {
        val shelf = shelf(0)
        shelf.visit("home", 8)
        assertEquals(8, shelf["home"])
        shelf.visit("lists", 8)
        assertNull(shelf["home"])
        assertEquals(8, shelf["lists"])
    }

    @Test
    fun `others stay while there is room, the last ones first`() {
        val shelf = shelf(12)
        shelf.visit("home", 5)
        shelf.visit("lists", 4)
        shelf.visit("film", 3)
        assertEquals(listOf(5, 4, 3), listOf("home", "lists", "film").map { shelf[it] })
        // Back on it counts as the last one.
        shelf.visit("home", 5)
        shelf.visit("profiles", 4)
        assertEquals(listOf(5, null, 3, 4), listOf("home", "lists", "film", "profiles").map { shelf[it] })
    }

    @Test
    fun `what is used stays and takes no room from the others`() {
        val shelf = shelf(6)
        shelf.take("home", 8)
        shelf.take("home", null)
        shelf.visit("lists", 4)
        assertEquals(8, shelf["home"])
        assertEquals(4, shelf["lists"])
        shelf.leave("home")
        shelf.clear()
        assertEquals(8, shelf["home"])
        assertNull(shelf["lists"])
        shelf.leave("home")
        assertEquals(8, shelf["home"])
        shelf.clear()
        assertNull(shelf["home"])
    }
}
