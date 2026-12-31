package tv.own.owntv.features.files

import android.graphics.Bitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind

class FilesMediaPreviewTest {

    /** Around every wait in here: a test that is stuck fails, it does not hold up the ones after it. */
    @get:Rule
    val limit: Timeout = Timeout.seconds(20)

    private val film = LocalFile(
        "jellyfin://item/42", "Film", LocalFileKind.VIDEO,
        artworkUrl = "http://server.example/Items/42/Images/Primary?tag=1",
    )

    /** A server that can be away: it counts what it is asked, and answers with [picture] when it is there. */
    private class Server(var picture: Bitmap?) {
        var asked = 0
        fun answer(): Bitmap? { asked++; return picture }
    }

    /** What the page does each time a folder is read: a new reader over what the page already kept. */
    private fun folderRead(kept: KeptPreviews, server: Server) = FilesMediaPreview(OkHttpClient(), kept) { server.answer() }

    /** The picture class of the unit tests has no public way to make one. */
    private fun picture(): Bitmap = Bitmap::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()

    @Test
    fun `a picture that failed is asked for once, and again when its folder is opened anew`() = runBlocking {
        val kept = KeptPreviews()
        val server = Server(picture = null)
        val before = folderRead(kept, server)
        assertNull(before.thumbnail(film))
        assertNull("scrolled away and back in the same folder", before.thumbnail(film))
        assertEquals(1, server.asked)

        val back = picture()
        server.picture = back
        assertSame(back, folderRead(kept, server).thumbnail(film))
    }

    @Test
    fun `a picture that was read is still there when its folder is opened anew without the server`() = runBlocking {
        val kept = KeptPreviews()
        val shown = picture()
        val server = Server(shown)
        assertSame(shown, folderRead(kept, server).thumbnail(film))

        server.picture = null
        assertSame(shown, folderRead(kept, server).thumbnail(film))
        assertEquals(1, server.asked)
    }

    @Test
    fun `a request that fails after its folder was opened anew does not count as a failure there`() = runBlocking {
        val kept = KeptPreviews()
        val asked = CompletableDeferred<Unit>()
        val timedOut = CompletableDeferred<Unit>()
        val before = FilesMediaPreview(OkHttpClient(), kept) { asked.complete(Unit); timedOut.await(); null }
        val late = async { before.thumbnail(film) }
        asked.await()

        val shown = picture()
        val after = folderRead(kept, Server(shown))
        timedOut.complete(Unit)
        assertNull(late.await())
        assertSame(shown, after.thumbnail(film))
    }
}
