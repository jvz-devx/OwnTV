package tv.own.owntv.features.files

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.files.AudioDetails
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
    fun `coverPxFor accounts for power-of-two halving at 1x and 2x densities`() {
        fun decodedSize(originalPx: Int, maxPx: Int): Int {
            var sample = 1
            while (originalPx / sample > maxPx) sample *= 2
            return originalPx / sample
        }

        // Row (96 px at 1x, 192 px at 2x) and panel (140 px at 1x, 280 px at 2x) never decode softer than drawnPx.
        val targets = listOf(60, 96, 120, 140, 192, 280)
        val sources = listOf(281, 500, 720, 1000, 1400, 2000)
        for (drawn in targets) {
            val requested = coverPxFor(drawn)
            assertTrue(requested in 1..AudioDetails.COVER_PX)
            for (src in sources) {
                assertTrue(
                    "drawn=$drawn src=$src req=$requested decoded=${decodedSize(src, requested)}",
                    decodedSize(src, requested) >= drawn,
                )
            }
        }
        // Very large targets cap cleanly at the previous full ceiling (AudioDetails.COVER_PX).
        assertEquals(AudioDetails.COVER_PX, coverPxFor(500))
    }

    @Test
    fun `subtitleTitlesIn matches sidecar subtitles case-insensitively in O(1)`() {
        val dir = Files.createTempDirectory("owntv-subs-test").toFile()
        try {
            File(dir, "Movie.One.mkv").writeText("v")
            File(dir, "movie.one.SRT").writeText("s")
            File(dir, ".hidden.srt").writeText("h")
            File(dir, "DirSub.srt").mkdir()
            File(dir, "NoSub.mp4").writeText("v")
            File(dir, "Song.mp3").writeText("a")
            File(dir, "Song.vtt").writeText("s")

            val titles = subtitleTitlesIn(dir)
            assertTrue(hasSubtitleTitle(LocalFile(File(dir, "Movie.One.mkv").path, "Movie.One.mkv", LocalFileKind.VIDEO), titles))
            assertFalse(hasSubtitleTitle(LocalFile(File(dir, "NoSub.mp4").path, "NoSub.mp4", LocalFileKind.VIDEO), titles))
            assertFalse(hasSubtitleTitle(LocalFile(File(dir, "DirSub.mkv").path, "DirSub.mkv", LocalFileKind.VIDEO), titles))
            assertFalse(hasSubtitleTitle(LocalFile(File(dir, ".hidden.mkv").path, ".hidden.mkv", LocalFileKind.VIDEO), titles))
            // Only videos check sidecar subtitles.
            assertFalse(hasSubtitleTitle(LocalFile(File(dir, "Song.mp3").path, "Song.mp3", LocalFileKind.AUDIO), titles))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `remoteEntryIndex only creates up-navigation keys for folders and keeps the first match`() {
        val fileSameName = LocalFile("https://dav.example/Matrix", "Matrix", LocalFileKind.VIDEO)
        val folderFirst = LocalFile("https://dav.example/Matrix/", "Matrix", LocalFileKind.FOLDER)
        val folderDup = LocalFile("https://dav.example/Matrix2/", "Matrix", LocalFileKind.FOLDER)
        val regularFile = LocalFile("https://dav.example/Clip.mkv", "Clip.mkv", LocalFileKind.VIDEO)

        val index = remoteEntryIndex(listOf(fileSameName, folderFirst, folderDup, regularFile))
        assertEquals(0, index[fileSameName.location])
        assertEquals(1, index[folderFirst.location])
        assertEquals(2, index[folderDup.location])
        assertEquals(3, index[regularFile.location])
        // Up-navigation key points to the first folder named Matrix (index 1), never the file (index 0).
        assertEquals(1, index["up:Matrix"])
        // Regular files do not get up-navigation entries.
        assertNull(index["up:Clip.mkv"])
    }
}
