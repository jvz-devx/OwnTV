package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShownKeyTest {

    private val old = listOf("a")
    private val new = listOf("b")

    @Test
    fun `the old group stays until the new list is in`() {
        val shown = ShownKey("one")
        assertEquals("one", shown.of("one", old, waited = false))
        assertEquals("one", shown.of("two", old, waited = false))
        assertEquals("one", shown.of("two", old, waited = false))
        assertEquals("two", shown.of("two", new, waited = false))
    }

    @Test
    fun `a group without a new list is shown after the wait`() {
        val shown = ShownKey("one")
        shown.of("two", old, waited = false)
        assertEquals("two", shown.of("two", old, waited = true))
    }

    @Test
    fun `a slow list is waited for, however long it takes`() {
        val shown = ShownKey("one")
        shown.of("two", old, waited = false)
        assertEquals("one", shown.of("two", old, waited = true, loading = true))
        assertEquals("two", shown.of("two", new, waited = true, loading = true))
    }

    @Test
    fun `an empty group after an empty one is shown once it is read`() {
        val shown = ShownKey("one")
        shown.of("two", old, waited = true, loading = true)
        assertEquals("two", shown.of("two", old, waited = true, loading = false))
    }

    @Test
    fun `going back before the new list is in changes nothing`() {
        val shown = ShownKey("one")
        shown.of("two", old, waited = false)
        assertEquals("one", shown.of("one", old, waited = false))
        assertEquals("one", shown.of("three", old, waited = false))
        assertEquals("three", shown.of("three", new, waited = false))
    }

    @Test
    fun `a list that reloads within the group is not taken for the next one`() {
        val shown = ShownKey("one")
        assertEquals("one", shown.of("one", new, waited = false))
        assertEquals("one", shown.of("two", new, waited = false))
    }

    @Test
    fun `a group that is already shown does not wait for the timer`() {
        val shown = ShownKey("one")
        assertEquals("one", shown.of("one", old, waited = false))
        assertFalse(shown.isWaiting("one"))
        assertEquals("one", shown.of("two", old, waited = false))
        assertTrue(shown.isWaiting("two"))
        assertEquals("two", shown.of("two", new, waited = false))
        assertFalse(shown.isWaiting("two"))
    }
}
