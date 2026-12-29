package tv.own.owntv.features.episodes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeMarksTest {

    private fun title(name: String) = episodeTitle("The Harbor", name)

    @Test
    fun whatBelongsToTheEpisodeIsLeft() {
        assertEquals("low water", title("The Harbor - S01E02 - Low Water"))
        assertEquals("low water", title("The Harbor (2024) S01 E02 Low Water [1080p]"))
        assertEquals("low water", title("Low Water 4K HEVC"))
        assertEquals("the auction part 2", title("The Auction, part 2"))
        assertEquals("een lange nacht", title("Één lange nacht"))
        assertEquals("back to the harbor", title("Back to the Harbor"))
    }

    @Test
    fun aNumberIsNoTitle() {
        listOf("", "5", "Episode 5", "Aflevering 5", "The Harbor", "The Harbor 5", "NL").forEach { assertNull(it, title(it)) }
    }

    @Test
    fun theNumberInTheNameStandsInForATitle() {
        assertEquals("s1e5", title("The Harbor S01E05"))
        assertEquals("s1e5", title("the harbor s1.e5 FHD"))
        assertEquals("s1e5", title("S01E05 Episode 5"))
    }

    @Test
    fun theShowWrittenInAnotherWayIsNoTitle() {
        assertEquals("s1e5", episodeTitle("The Harbor (2024)", "The Harbor (2024) - S01E05"))
        assertEquals("s1e5", episodeTitle("NL | The Harbor [4K]", "The Harbor S01E05"))
        assertEquals("s1e5", episodeTitle("The Harbor", "NL - The Harbor (2024) - S01E05 - FHD"))
        assertEquals("low water", episodeTitle("The Harbor (2024)", "NL - The Harbor - S01E02 - Low Water"))
        assertNull(episodeTitle("The Harbor (2024)", "The Harbor (2024) - Episode 5"))
    }

    @Test
    fun otherAlphabetsHaveTitlesToo() {
        assertEquals("маяк на скале", title("Маяк на скале"))
        assertEquals("s2e1", title("S02E01"))
    }

    @Test
    fun aMarkHoldsNoTextOfThePlaylist() {
        val mark = episodeMark("The Harbor", 1, 2, "1002", "Low Water")
        assertEquals(mark, episodeMark("The Harbor", 1, 2, "1002", "LOW WATER 4K"))
        assertNotEquals(mark.id, episodeMark("The Harbor", 1, 2, "1003", "Low Water").id)
        assertEquals(EpisodeMark(1, 2), episodeMark("The Harbor", 1, 2, null, "Episode 2"))
        assertEquals(EpisodeMark(0, 0), episodeMark("The Harbor", -1, -1, " ", ""))
        assertTrue((1..5_000).map { shortHash("episode $it") }.all { it in 1..0xFFFFFF })
    }
}
