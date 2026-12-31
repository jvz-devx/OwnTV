package tv.own.owntv.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import tv.own.owntv.ui.look.NameTint
import tv.own.owntv.ui.look.nameTint
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText
import java.util.Locale
import kotlin.math.min

/**
 * The cover of a film or a show without a poster: its title in large type on two quiet tones of a hue of its own. On a
 * place too small for that, its first letters. Only drawn: TalkBack reads the title under it, and once is enough.
 */
@Composable
internal fun TitleCover(title: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val name = remember(title) { coverTitle(title) }
    val tint = nameTint(name)
    val style = stageText(40, 700)
    val measurer = rememberKeptMeasurer()
    Spacer(modifier.drawWithCache { cover(name, tint, style, measurer) })
}

private fun CacheDrawScope.cover(name: String, tint: NameTint, style: TextStyle, measurer: TextMeasurer): DrawResult {
    val tall = size.height > size.width
    val rtl = layoutDirection == LayoutDirection.Rtl
    // The second tone comes up from the bottom at a slant.
    val low = if (tall) 0.80f else 0.86f
    val high = if (tall) 0.62f else 0.42f
    val slope = Path().apply {
        moveTo(0f, size.height * if (rtl) high else low)
        lineTo(size.width, size.height * if (rtl) low else high)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }
    val letters = min(size.width * 0.17f, size.height * 0.27f)
    if (letters < 23.mpx.toPx()) {
        val text = measurer.measure(initials(name), style.copy(fontSize = min(size.width * 0.42f, size.height * 0.42f).coerceAtLeast(1f).toSp()), maxLines = 1, softWrap = false)
        return onDrawBehind {
            drawRect(tint.fill)
            drawPath(slope, tint.second)
            drawText(text, tint.ink, Offset((size.width - text.size.width) / 2f, (size.height - text.size.height) / 2f))
        }
    }
    val side = min(size.width, size.height) * 0.09f
    val room = (size.width - 2 * side).toInt().coerceAtLeast(1)
    // Smaller until the widest word fits, so no word is broken; a word longer than that is. Not to the pixel: letters
    // do not shrink quite evenly, and then the last one would stand on a line of its own.
    val hasSpace = ' ' in name
    val probe = measurer.measure(
        if (hasSpace) name.replace(' ', '\n') else name,
        style.copy(fontSize = letters.toSp(), lineHeight = (letters * 1.14f).toSp()),
        softWrap = false,
    )
    val widest = probe.size.width
    val type = letters * (room * 0.95f / widest.coerceAtLeast(1)).coerceIn(0.6f, 1f)
    val line = type * 1.14f
    val barHigh = 4.mpx.toPx()
    val barGap = type * 0.5f
    val top = if (tall) size.height * 0.19f else 0f
    val free = size.height * (if (tall) 0.80f else 0.94f) - top - barHigh - barGap
    val text = if (name.isNotEmpty() && !hasSpace && '\n' !in name && type == letters && layoutDirection == LayoutDirection.Ltr && probe.getParagraphDirection(0) == ResolvedTextDirection.Ltr) {
        probe
    } else {
        measurer.measure(
            name, style.copy(fontSize = type.toSp(), lineHeight = line.toSp()), TextOverflow.Ellipsis,
            maxLines = (free / line).toInt().coerceIn(1, 5), constraints = Constraints(minWidth = room, maxWidth = room),
        )
    }
    val block = barHigh + barGap + text.size.height
    val start = if (tall) top else (size.height - block) / 2f
    val barWide = type * 1.1f
    return onDrawBehind {
        drawRect(tint.fill)
        drawPath(slope, tint.second)
        drawRect(tint.accent, Offset(if (rtl) size.width - side - barWide else side, start), Size(barWide, barHigh))
        drawText(text, tint.ink, Offset(side, start + barHigh + barGap))
    }
}

/** The title without the year or the remark behind it: "Heat (1995)" is "Heat". */
internal fun coverTitle(title: String): String = title.replace(remarks, "").trim().ifEmpty { title.trim() }

/** "Blade Runner 2049" is "BR", "The Batman" is "B". */
internal fun initials(title: String): String {
    val words = title.split(' ', '-', ':', '/').filter { it.firstOrNull()?.isLetterOrDigit() == true }
    val telling = if (words.size > 1 && words.first().lowercase(Locale.ROOT) in articles) words.drop(1) else words
    return telling.take(2).filterIndexed { i, word -> i == 0 || word.first().isLetter() }
        .joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)) }.ifEmpty { title.take(1) }.uppercase(Locale.ROOT)
}

private val remarks = Regex("""(?:\s*(?:\([^()]*\)|\[[^\[\]]*]))+\s*$""")
private val articles = setOf("the", "a", "an", "de", "het", "een", "der", "die", "das", "le", "la", "les", "el")
