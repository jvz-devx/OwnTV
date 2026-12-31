package tv.own.owntv

import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureClientTest {

    private val shared = OkHttpClient.Builder().retryOnConnectionFailure(false).protocols(listOf(Protocol.HTTP_1_1)).build()
    private val pictures = pictureClient(shared)

    @Test
    fun `slow pictures cannot hold back a stream`() {
        assertNotSame(shared.dispatcher, pictures.dispatcher)
    }

    @Test
    fun `a panel sees no more pictures at once than before`() {
        assertEquals(shared.dispatcher.maxRequestsPerHost, pictures.dispatcher.maxRequestsPerHost)
        assertEquals(shared.dispatcher.maxRequests, pictures.dispatcher.maxRequests)
    }

    @Test
    fun `a server that does not answer leaves a thread for the pictures of another`() {
        val threads = pictures.dispatcher.executorService as java.util.concurrent.ThreadPoolExecutor
        assertEquals(Int.MAX_VALUE, threads.maximumPoolSize)
        assertEquals(0, threads.corePoolSize)
    }

    @Test
    fun `the threads are the quiet ones and stop soon after the last picture`() {
        val threads = pictures.dispatcher.executorService as java.util.concurrent.ThreadPoolExecutor
        assertEquals("picture-call", threads.threadFactory.newThread {}.name)
        assertEquals(15L, threads.getKeepAliveTime(java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun `the rest stays shared`() {
        assertSame(shared.connectionPool, pictures.connectionPool)
        assertSame(shared.dns, pictures.dns)
        assertTrue(pictures.retryOnConnectionFailure)
        assertEquals(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1), pictures.protocols)
    }
}
