package tv.own.owntv.features.sources

import java.text.Normalizer

/**
 * The marks providers put around a name for the picture and the server: "HD", "FHD", "HEVC", "50fps", "ᴿᴬᵂ".
 * They say how a channel looks and not which channel it is, so two names are compared without them.
 */
internal object PictureMarks {

    // Written small and raised, a word is always a mark. In normal letters RAW, VIP and GOLD can be the name itself.
    // "RTL HD+" is RTL in HD and not RTL+; the plus of "HD +1" is an hour later.
    private const val MARKS = """(?:(?:full|ultra)[ -]?|[uf]?)hd(?:\+(?!\s*\d))?|sd|[48]k|hq|lq|hevc|avc|[hx][. ]?26[45]|\d{2,3} ?fps|""" +
        """(?:480|540|576|720|1080|1440|2160|4320)[pi](?:\d{2})?|hdr(?:10\+?)?|sdr|10[ -]?bit|backup|bkp"""
    private const val RAISED_ONLY = "raw|vip|gold|ppv|dolby|vision|uhdr"
    private val marks = Regex("(?<![\\p{L}\\p{N}])(?:$MARKS)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val raised = Regex("(?:$MARKS|$RAISED_ONLY)(?:[ /]+(?:$MARKS|$RAISED_ONLY))*", RegexOption.IGNORE_CASE)
    // After a mark that is certain, the uncertain ones are marks too: "NPO 1 HD RAW".
    private val afterMark = Regex("(?<![\\p{L}\\p{N}])((?:$MARKS)[ /|]+)(?:raw|vip|gold)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    private val spaces = Regex("\\s+")

    /** [name] in plain letters and without its marks. */
    fun strip(name: String): String {
        val plain = StringBuilder()
        var i = 0
        while (i < name.length) {
            var end = i
            while (end < name.length && isRaised(name[end])) end++
            if (end == i) { plain.append(name[i++]); continue }
            // A raised run that is no mark belongs to the name: the "+1" of a channel an hour later.
            val run = Normalizer.normalize(name.substring(i, end), Normalizer.Form.NFKC)
            plain.append(' ')
            if (!raised.matches(run)) plain.append(run)
            plain.append(' ')
            i = end
        }
        val folded = Normalizer.normalize(plain, Normalizer.Form.NFKC)
        return marks.replace(afterMark.replace(folded, "$1"), " ").replace(spaces, " ").trim()
    }

    // Raised letters and digits, and the small capitals used for them. All of them fold to plain ones.
    private fun isRaised(c: Char): Boolean =
        c in '\u1D2C'..'\u1D6A' || c in '\u02B0'..'\u02B8' || c in '\u02E0'..'\u02E4' || c in '\u2070'..'\u209C' ||
            c == '\u00B9' || c == '\u00B2' || c == '\u00B3' || c == '\u1D9C' || c == '\u1DA0' || c == '\u1DBB' ||
            c == '\u2C7D' || c == '\uA7F8' || c == '\uA7F9'
}
