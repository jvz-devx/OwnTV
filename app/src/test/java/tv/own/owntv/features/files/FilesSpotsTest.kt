package tv.own.owntv.features.files

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.files.FilePlaceKind
import tv.own.owntv.core.files.LocalFile
import tv.own.owntv.core.files.LocalFileKind

class FilesSpotsTest {

    private fun root(server: String, vararg path: String) =
        RemoteRoot("Folder", webdav = DownloadServerProfile(server, "Server", "https://example.com", "user"), webdavPath = path.toList())

    @Test
    fun `each profile has its own place`() {
        val one = FilesSpots.of(101L)
        one.tab = FilePlaceKind.WEBDAV
        one.remote(FilePlaceKind.WEBDAV).rootKey = root("a").key

        assertEquals(FilePlaceKind.DEVICE, FilesSpots.of(102L).tab)
        assertNull(FilesSpots.of(102L).remote(FilePlaceKind.WEBDAV).rootKey)
        assertSame(one, FilesSpots.of(101L))
    }

    @Test
    fun `the open folder is found again after the list around it changed`() {
        val spot = RemoteSpot()
        val films = root("a", "films")
        spot.rootKey = films.key

        assertEquals(films, spot.rootIn(listOf(films, root("b"))))
        assertEquals(films, spot.rootIn(listOf(root("a", "music"), root("b"), films)))
        assertNull("another folder now stands in its place", spot.rootIn(listOf(root("a", "music"), root("b"))))
    }

    @Test
    fun `the same search keeps its results`() {
        val library = MusicLibrarySpot()
        val first = library.searchFor("abc")
        assertSame(first, library.searchFor("abc"))
        assertNotSame(first, library.searchFor("abcd"))
        assertNull(library.searchFor(""))
    }

    @Test
    fun `a picked music server starts at the top and closing forgets it`() {
        val music = MusicSpot()
        music.open()
        music.pick(1L)
        val library = music.library(1L)
        assertSame(library, music.library(1L))

        music.toServers()
        assertEquals(1L, music.lastServer)
        music.pick(1L)
        assertNotSame(library, music.library(1L))

        music.close()
        assertNull(music.server)
        assertNull(music.lastServer)
    }

    @Test
    fun `preview store survives screen recreation and clears on trim`() = runBlocking {
        forgetFilesMediaPreviews()
        val http = OkHttpClient()
        val file = LocalFile(
            location = "jellyfin://item/42",
            name = "Clip.mkv",
            kind = LocalFileKind.VIDEO,
            artworkUrl = "http://jf.example/Items/42/Images/Primary?tag=1",
        )
        var calls = 0
        val first = FilesMediaPreview(http) { calls++; null }
        first.thumbnail(file)
        assertEquals(1, calls)

        // New preview instance (as after returning from playback) reuses the shared app store.
        val second = FilesMediaPreview(http) { calls++; null }
        second.thumbnail(file)
        assertEquals(1, calls)

        // Trim clears the store so the next visit reads fresh.
        forgetFilesMediaPreviews()
        second.thumbnail(file)
        assertEquals(2, calls)
    }
}
