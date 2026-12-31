package tv.own.owntv.features.shell

import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.database.dao.ChannelDao

class AnyCatchupTest {

    private val asked = mutableListOf<String>()

    /** Three channels with an archive, all in folder 10. */
    private val dao = Proxy.newProxyInstance(ChannelDao::class.java.classLoader, arrayOf(ChannelDao::class.java)) { _, method, args ->
        asked += method.name
        when (method.name) {
            "hasCatchup" -> flowOf(true)
            "observeCatchupCountExcluding" -> flowOf(if (10L in (args[1] as List<*>)) 0 else 3)
            else -> error("not expected: ${method.name}")
        }
    } as ChannelDao

    private suspend fun answer(vararg sealed: Long): Boolean = dao.anyCatchup(listOf(1L), flowOf(sealed.toSet())).first()

    @Test
    fun `nothing is counted while every category is open`() = runBlocking {
        assertEquals(true, answer())
        assertEquals(listOf("hasCatchup"), asked)
    }

    @Test
    fun `an archive that is only in a locked category does not count`() = runBlocking {
        assertEquals(false, answer(10L))
        assertEquals(true, answer(20L))
        assertEquals(List(2) { "observeCatchupCountExcluding" }, asked)
    }
}
