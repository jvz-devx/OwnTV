package tv.own.owntv.features.settings

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistGuidesTest {
    private fun run(vararg urls: String, idOf: (String) -> Long): List<String> = runBlocking {
        val steps = mutableListOf<String>()
        addPlaylistGuides(
            urls = urls.toList(),
            register = { steps += "add $it"; idOf(it) },
            awaitChannels = { steps += "channels" },
            download = { steps += "download $it" },
        )
        steps
    }

    @Test
    fun everyFeedIsListedBeforeTheChannelsAreAwaitedAndDownloadedAfter() {
        assertEquals(
            listOf("add nl", "add be", "channels", "download -1", "download -2"),
            run("nl", "be") { if (it == "nl") -1 else -2 },
        )
    }

    @Test
    fun aFeedNamedTwiceIsDownloadedOnce() {
        assertEquals(listOf("add nl", "add nl", "channels", "download -1"), run("nl", "nl") { -1 })
    }

    @Test
    fun aPlaylistWithoutAGuideWaitsForNothing() {
        assertEquals(emptyList<String>(), run { -1 })
    }
}
