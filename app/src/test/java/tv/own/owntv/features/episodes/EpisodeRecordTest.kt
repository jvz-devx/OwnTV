package tv.own.owntv.features.episodes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeRecordTest {

    private fun record(present: List<EpisodeMark>, gone: List<EpisodeMark> = emptyList(), providerAt: Long? = 1_700_000_000_000) =
        EpisodeRecord(KnownEpisodes(present, gone), EpisodeCheck(1_750_000_000_000, providerAt), -123_456)

    private fun check(record: EpisodeRecord) = assertEquals(record, decodeRecord(record.encode()))

    @Test
    fun itComesBackAsItWas() {
        check(record(emptyList()))
        check(record((1..12).map { EpisodeMark(1, it) }, providerAt = null))
        check(record((1..3).map { EpisodeMark(1, it) } + EpisodeMark(1, 7) + (9..10).map { EpisodeMark(3, it) } + EpisodeMark(0, 1)))
        check(record((1..9).map { EpisodeMark(2, it, id = it * 100_003, title = if (it % 2 == 0) 0 else 0xFFFFFF - it) }, gone = listOf(EpisodeMark(2, 12, 5, 6), EpisodeMark(1, 4))))
    }

    @Test
    fun aLongShowStaysSmall() {
        val marks = (1..5_000).map { EpisodeMark(1, it, id = it, title = it) }
        val text = record(marks).encode()
        assertTrue("${text.length}", text.length < 4_000)
        val known = decodeRecord(text)!!.known.present
        assertEquals(marks.map { it.place }, known.map { it.place })
        assertEquals(marks.takeLast(400), known.takeLast(400))
        assertEquals(EpisodeMark(1, 1), known.first())
    }

    @Test
    fun aDamagedTextStartsAgain() {
        listOf("", "1", "2|a|b|c||||", "1|a||b|1:x||||", "1|a||b|1:5-1|||", "1|a||b|1:1-2000000000|||", "1|a||b|1:1|ABC||", "1|a||b|1:1|AAAAAAAAAAAAAAAA||", "1|a||b|1:1|????????||")
            .forEach { assertNull(it, decodeRecord(it)) }
    }

    @Test
    fun theNewsComesBackAsItWas() {
        val news = listOf(StoredNews("7:1234", EpisodeNews(1, 2, 3), 99), StoredNews("8:The Harbor | part: two", EpisodeNews(12, 1, 1), 5))
        assertEquals(news, decodeNews(encodeNews(news)))
        assertEquals(emptyList<StoredNews>(), decodeNews(""))
        assertEquals(news.take(1), decodeNews(encodeNews(news.take(1)) + "\nbroken\n1|2|x|4|k"))
        assertEquals(emptyList<StoredNews>(), decodeNews(encodeNews(listOf(news[0].copy(key = "7:a\nb")))))
    }
}
