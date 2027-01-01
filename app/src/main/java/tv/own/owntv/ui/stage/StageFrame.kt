package tv.own.owntv.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LocalLookOnSurface
import tv.own.owntv.ui.look.LocalLookScreen
import tv.own.owntv.ui.look.LookColumnFill
import tv.own.owntv.ui.look.LookColumnLeaves
import tv.own.owntv.ui.look.LookReportColumn
import tv.own.owntv.ui.look.lookDrawsColumn
import tv.own.owntv.ui.look.lookPanelIsInLight
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.clearOfRibs
import tv.own.owntv.ui.look.coversColumn
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/**
 * The one frame every screen is laid out in, in design pixels of a 1920 × 1080 screen:
 *
 *     | menu 148 | column 448 | 40 | main, up to 64 from the end |
 *
 * The menu is the shell's. A screen gets the rest: its own x = 0 is the start of the column. The column
 * ([StageColumn]) holds what you choose from first: groups, or the pages of Settings. The main part has a
 * header ([StageHeader]) on the line of the clock, the content, and one line of key hints ([StageHintLine]).
 * A screen without a column starts its content at [Start], so the space beside the menu stays the same.
 */
object StageFrame {
    val Nav = 148.mpx
    val Column = 448.mpx

    /** Where the main part starts, seen from the screen beside the menu. */
    val Main = 488.mpx

    /** Where a screen without a column starts. */
    val Start = 40.mpx

    /** Free space at the end of the screen. */
    val End = 64.mpx

    /** The header line, shared with the clock at the top end. */
    val HeadTop = 44.mpx
    val HeadHeight = 60.mpx

    /** What the clock takes of the header line, with a gap. More where the text is large or something plays: [headLineEnd]. */
    val ClockRoom = 210.mpx

    /** Between the clock and what stands before it. */
    val StatusGap = 24.mpx
    val BodyTop = 140.mpx

    /** From the bottom of the screen: the body stops at [BodyBottom], the hints are centred on their line. */
    val BodyBottom = 100.mpx
    val HintBottom = 46.mpx
    val HintHeight = 44.mpx

    /** The room a row's focus fill takes outside the text it lines up with. */
    val RowInset = 12.mpx

    /** The same above and below a grid of pictures, where the one in focus comes forward. */
    val PosterInset = 22.mpx
}

/** Tie the title to the incoming page clock so a late list never leaves its header behind. */
@Composable
private fun Modifier.fromMenu(): Modifier {
    if (LocalPageColumn.current == null) return this
    val page = LocalPageArrival.current ?: return this
    val start = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    return graphicsLayer {
        val remaining = 1f - page.wholeAlpha
        translationX = start * remaining * 26.mpx.toPx()
    }
}

/** The column beside the menu: a [title] on the header line and the list under it. */
@Composable
fun StageColumn(
    title: String,
    modifier: Modifier = Modifier,
    /** Drawn after the title, at the end of its line. */
    action: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    // In some looks the column is part of the picture behind the screen (or drawn on the live Glow surface).
    val pattern = LocalLook.current.pattern
    val screen = LocalLookScreen.current
    val onSurface = lookDrawsColumn()
    val inPicture = screen?.let(pattern::coversColumn) == true || onSurface
    // Beside the menu the panel is there already, and stays when another page with a column comes.
    val panel = LocalPageColumn.current
    if (panel == null) LookReportColumn(true)
    // Elsewhere its fill comes up when the picture under it changes.
    val inLight = lookPanelIsInLight()
    val fills = panel == null && !inPicture && !inLight && screen != null && pattern != LookPattern.NONE && LocalLookOnSurface.current
    Box(
        modifier.width(StageFrame.Column).fillMaxHeight().movesWithPanel(panel, inPicture)
            .then(if (inPicture || inLight || panel != null || fills) Modifier else Modifier.background(StageColors.Panel)),
    ) {
        if (fills) LookColumnFill() else if (panel == null && inPicture && !inLight && LocalLookOnSurface.current) LookColumnLeaves()
        Row(
            Modifier.padding(start = 28.mpx, end = 16.mpx, top = StageFrame.HeadTop).fillMaxWidth().height(StageFrame.HeadHeight).fromMenu(),
            horizontalArrangement = Arrangement.spacedBy(12.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, style = stageText(44, 700, (-0.9).mpxSp), color = StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            action?.invoke(this)
        }
        Box(Modifier.padding(top = StageFrame.BodyTop).fillMaxSize(), content = content)
    }
}

/** What the shell has at the end of the header line, in pixels wide: the time, and the small bar of what plays without a picture. */
@Stable
class HeadLineTaken {
    var time by mutableIntStateOf(0)

    /** 0 while nothing plays, and where the bar has more room than a header can give: see AudioNowPlayingBar. */
    var sound by mutableIntStateOf(0)
}

val LocalHeadLineTaken = staticCompositionLocalOf { HeadLineTaken() }

/** Where a header has to stop, from the end of the screen: before the clock, and before the bar beside that. */
@Composable
fun headLineEnd(): Dp {
    val taken = LocalHeadLineTaken.current
    return with(LocalDensity.current) {
        val clock = maxOf(StageFrame.ClockRoom, StageFrame.End + taken.time.toDp() + 24.mpx)
        if (taken.sound == 0) clock else maxOf(clock, StageFrame.End + (taken.time + taken.sound).toDp() + StageFrame.StatusGap + 28.mpx)
    }
}

/**
 * The header of the main part: what is open, and how much of it there is. [large] for a screen without a
 * column, where this is the only title.
 */
@Composable
fun StageHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: String? = null,
    large: Boolean = false,
    /** Quiet tools after the count ("Sort: A to Z ▾"). */
    tools: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.padding(top = StageFrame.HeadTop, end = headLineEnd()).fillMaxWidth().height(StageFrame.HeadHeight)
            .then(if (large) Modifier.fromMenu() else Modifier),
        horizontalArrangement = Arrangement.spacedBy(20.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = if (large) stageText(44, 700, (-0.9).mpxSp) else stageText(30, 600),
            color = if (large) StageColors.Text else StageColors.Body,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (count != null) Text(count, style = stageText(26, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        tools?.invoke(this)
    }
}

/**
 * What the shell shows at the end of the hint line, in pixels wide: the progress of an import, a download or a
 * recording. The hints stop before it. 0 while nothing runs.
 */
val LocalHintLineTaken = staticCompositionLocalOf { mutableIntStateOf(0) }

/** True while something else stands in the place of the hint line for a moment. */
val LocalHintLineHidden = compositionLocalOf { false }

/** True while the icon of the app is still on its way to its place on the page. */
val LocalBrandHidden = compositionLocalOf { false }

/** The keys of the menu while it has the focus, for the hint line of the page beside it. Null while it does not. */
val LocalMenuHints = compositionLocalOf<State<List<Pair<String, String>>?>?> { null }

/** The one line of key hints at the bottom of the main part. The first hint is the most useful one, the last goes first. */
@Composable
fun BoxScope.StageHintLine(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (LocalHintLineHidden.current) return
    val taken = with(LocalDensity.current) { LocalHintLineTaken.current.intValue.toDp() }
    val shown = LocalMenuHints.current?.value ?: hints
    // Keep the old List instance while the words are equal so StageKeyHints skips under strong skipping.
    val kept = remember(shown) { shown }
    Box(
        modifier
            .align(Alignment.BottomStart)
            .padding(bottom = StageFrame.HintBottom, end = StageFrame.End + if (taken > 0.dp) taken + 34.mpx else 0.dp)
            .height(StageFrame.HintHeight),
        contentAlignment = Alignment.CenterStart,
    ) { StageKeyHints(kept, Modifier.clearOfRibs(), maxLines = 1) }
}

/**
 * The heart beside a row: a stop of its own, one press to the end of the row, OK adds or removes the
 * favourite. It is drawn on the row in focus and on every favourite. [label] is what a screen reader says.
 */
@Composable
fun StageHeartCell(
    favorite: Boolean,
    label: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** Drawn while idle: the row is in focus, or this is a favourite. The cell keeps its place either way. */
    visible: Boolean = true,
) {
    StageSurface(
        onClick = onToggle,
        radius = StageRadii.Row,
        modifier = modifier.width(80.mpx).fillMaxHeight().semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { focused -> if (focused || visible) StageHeart(favorite, 38) }
}

/** The heart itself: red and filled for a favourite, an outline in the text colour otherwise. */
@Composable
fun StageHeart(favorite: Boolean, size: Int, modifier: Modifier = Modifier) {
    // Only under the focus, where OK turned it on or off.
    val pops = Modifier.popsWith(favorite, plays = LocalStagePalette.current.focused)
    OwnTVIcon(OwnTVIcon.FAVORITE, if (favorite) StageColors.Favorite else StageColors.Text, modifier.then(pops).size(size.mpx), filled = favorite)
}
