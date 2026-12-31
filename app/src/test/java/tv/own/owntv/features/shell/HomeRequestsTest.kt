package tv.own.owntv.features.shell

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRequestsTest {

    private val asked = mutableListOf<Long>()
    private val requests = HomeRequests { asked += it }

    @Test
    fun `a start asks once`() {
        requests.early(profileId = 1, playlistId = 7)
        requests.now(profileId = 1, playlistId = 7)
        assertEquals(listOf(1L), asked)
    }

    @Test
    fun `after that every visit asks`() {
        requests.early(profileId = 1, playlistId = 7)
        requests.now(profileId = 1, playlistId = 7)
        requests.now(profileId = null, playlistId = 7)
        requests.now(profileId = 1, playlistId = 7)
        assertEquals(listOf(1L, 1L), asked)
    }

    @Test
    fun `another profile or playlist by then is asked for`() {
        requests.early(profileId = 1, playlistId = 7)
        requests.now(profileId = 2, playlistId = 7)
        assertEquals(listOf(1L, 2L), asked)
        requests.early(profileId = 2, playlistId = 7)
        requests.now(profileId = 2, playlistId = 8)
        assertEquals(listOf(1L, 2L, 2L, 2L), asked)
    }

    @Test
    fun `a start that goes on to another page asks again when Home opens`() {
        requests.early(profileId = 1, playlistId = 7)
        requests.now(profileId = null, playlistId = 7)
        requests.now(profileId = 1, playlistId = 7)
        assertEquals(listOf(1L, 1L), asked)
    }

    @Test
    fun `without an early request the first visit asks`() {
        requests.now(profileId = 1, playlistId = 7)
        assertEquals(listOf(1L), asked)
    }

    @Test
    fun `an early request that is old asks again when Home opens`() {
        var now = 0L
        val timed = HomeRequests({ asked += it }, clock = { now })
        timed.early(profileId = 1, playlistId = 7)
        now = 5_000_000_000L
        timed.now(profileId = 1, playlistId = 7)
        assertEquals(listOf(1L, 1L), asked)
    }
}
