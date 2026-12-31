package tv.own.owntv.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.features.sources.PictureMarks
import tv.own.owntv.features.sources.SameChannel
import tv.own.owntv.ui.look.nameTint
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.theme.stageText
import java.text.BreakIterator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * What stands in the place of a channel's logo when it has none: its name in a few large letters on a quiet color of its
 * own. It fills [modifier], and whoever places it rounds the corners. TalkBack skips it, as it does a logo: the name is
 * always beside it. One canvas, so a row in a long list is no slower with it.
 */
@Composable
internal fun ChannelNamePlate(name: String, modifier: Modifier = Modifier) {
    val short = remember(name) { shortName(name) }
    val tint = nameTint(short.family)
    val style = stageText(40, 700)
    val measurer = rememberKeptMeasurer()
    Spacer(
        modifier.drawWithCache {
            val letters = (size.height * if (short.lines.size > 1) 0.34f else 0.42f).coerceAtLeast(1f)
            val text = measurer.measure(
                short.text,
                style.copy(fontSize = letters.toSp(), lineHeight = (letters * 1.06f).toSp(), textAlign = TextAlign.Center),
                softWrap = false,
            )
            val fit = (size.width * 0.84f / text.size.width.coerceAtLeast(1)).coerceAtMost(1f)
            onDrawBehind {
                drawRect(tint.fill)
                scale(fit) { drawText(text, tint.ink, Offset((size.width - text.size.width) / 2f, (size.height - text.size.height) / 2f)) }
            }
        },
    )
}

/** A channel's name on its plate: one line or two short ones. Channels of one [family] ("npo") have the same color. */
internal class ShortName(val lines: List<String>, val family: String) {
    val text: String = lines.joinToString("\n")
}

// The same few hundred names come by again and again while a list scrolls.
private val kept = ConcurrentHashMap<String, ShortName>()

/** "NL| NPO 1 HD" is "NPO 1", "Eurosport 2" is "EURO 2" and "Ziggo Sport Racing" is "ZIGGO" above "RACING". */
internal fun shortName(name: String): ShortName {
    kept[name]?.let { return it }
    if (kept.size > MOST_KEPT) kept.clear()
    return shorten(name).also { kept[name] = it }
}

/** A word of the name with the number that belongs to it. */
private class Part(val word: String, val number: String? = null)

private fun shorten(raw: String): ShortName {
    val plain = PictureMarks.strip(ProviderTags.withoutCountryPrefix(raw))
    val name = SameChannel.withoutCode(plain).ifBlank { plain }.ifBlank { raw }.replace(natGeo, "Nat Geo")
    val all = name.split(between).filter { word -> word.any { it.isLetterOrDigit() } }.flatMap(::apart).ifEmpty { listOf(raw.trim()) }
    // "Comedy Channel" is known by its first word, but of "TV 2" only a number would be left.
    val words = all.filterNot { it.lowercase(Locale.ROOT) in saysNothing }.takeIf { rest -> rest.firstOrNull()?.any(Char::isLetter) == true } ?: all
    val parts = ArrayList<Part>()
    for (word in words) {
        val before = parts.lastOrNull()
        if (before != null && before.number == null && number.matches(word)) parts[parts.lastIndex] = Part(before.word, word)
        else parts += Part(word)
    }
    val first = parts.first()
    val lines = when {
        parts.size == 1 && first.number != null && first.word.length in 5..LONGEST -> listOf(first.word, first.number)
        parts.size == 1 -> listOf(line(first))
        else -> {
            // Of a longer name the last word tells it from its sisters: "Sky Sports News", "Sky Sports Golf".
            val second = if (parts.size > 2 && first.word.length > 2) parts.last() else parts[1]
            val together = line(first) + " " + line(second)
            if (together.length <= LONGEST) listOf(together) else listOf(line(first), line(second))
        }
    }
    val family = first.word.filter(Char::isLetter).ifEmpty { first.word }.lowercase(Locale.ROOT)
    return ShortName(lines.map { it.uppercase(Locale.ROOT) }, family)
}

private fun line(part: Part): String = part.number?.let { cut(part.word, LONGEST - 1) + " " + it } ?: cut(part.word, LONGEST)

/** "NPO1" is "NPO 1". "F1" and "3sat" are words. */
private fun apart(word: String): List<String> = glued.matchEntire(word)?.let { listOf(it.groupValues[1], it.groupValues[2]) } ?: listOf(word)

/** The first letters of a word that is longer than [most]; never half a letter with its accent. */
private fun cut(word: String, most: Int): String {
    if (word.length <= most) return word
    val letters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(word) }
    repeat(CUT) { if (letters.next() == BreakIterator.DONE) return word }
    return word.substring(0, letters.current())
}

private const val LONGEST = 6
private const val CUT = 4
private const val MOST_KEPT = 2_000
private val between = Regex("""[\s|:;,_/\\()\[\]{}<>•·~–—-]+""")
private val number = Regex("""\d{1,3}|\+\d{1,2}""")
private val glued = Regex("""(\p{L}{2,})(\d{1,3})""")
private val natGeo = Regex("National Geographic", RegexOption.IGNORE_CASE)
private val saysNothing = setOf("tv", "television", "televisie", "channel", "kanaal", "network", "the")
