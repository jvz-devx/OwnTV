package tv.own.owntv.ui.stage

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/*
 * A list row that draws its words itself. Composables for each word cost a row most of its time: they are made, placed
 * and drawn one by one, for every row that scrolls in. The words then stand in the same places as in a Row.
 */

/** [text] on one line, cut with dots where it is wider than [room]. */
internal fun TextMeasurer.line(text: String, style: TextStyle, room: Int): TextLayoutResult =
    measure(text, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room.coerceAtLeast(0)))

/** What TalkBack reads of a row that draws [words]. As one text: of a list of texts it only gets the first. */
internal fun Modifier.spokenAs(words: List<String?>): Modifier =
    semantics { text = AnnotatedString(words.filter { !it.isNullOrEmpty() }.joinToString(", ")) }

/** Where a part begins that stands in the middle of [room]. */
internal fun middle(room: Int, part: Int): Int = ((room - part) / 2f).roundToInt()

/** The top left corner of a part [width] wide that is [start] from the side where reading starts. */
internal fun CacheDrawScope.fromStart(start: Int, top: Int, width: Int) = Offset(
    if (layoutDirection == LayoutDirection.Rtl) size.width - start - width else start.toFloat(), top.toFloat(),
)
