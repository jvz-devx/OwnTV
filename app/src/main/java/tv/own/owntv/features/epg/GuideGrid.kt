package tv.own.owntv.features.epg

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.drawStageGlyph
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
import tv.own.owntv.ui.theme.stageTone
import kotlin.math.abs
import kotlin.math.roundToInt

/** Sizes of the guide, in design pixels of a 1920 x 1080 screen. */
internal object GuideSize {
    const val ROW = 64f
    const val ROW_GAP = 4f

    /** The channel cell from start to end: room for the dot, the logo, the name, the heart. About 14 letters fit in the name. */
    const val DOT_ROOM = 12f
    const val LOGO = 70f
    const val CELL_GAP = 12f
    const val NAME = 240f
    const val HEART = 24f
    const val CELL_END = 14f
    const val CHANNEL_CELL = DOT_ROOM + LOGO + CELL_GAP + NAME + CELL_GAP + HEART + CELL_END

    /** From the start of the content to the first programme. The channel cell begins [CHANNEL_OUT] before it. */
    const val CHANNEL_OUT = 12f
    const val CHANNEL = CHANNEL_CELL - CHANNEL_OUT + 8f
    const val PX_PER_MIN = 368f / 60f

    /** The time line above the rows. */
    const val TIMES = 41f

    /** The rows run to the edge of the screen. Their text stays this far from it. */
    const val END_ROOM = 64f
}

/** Every part of the channel cell is rounded to whole pixels, so the name can get this much less than [GuideSize.NAME]. */
private const val NAME_ROUNDING = 4f

/** How long a catch-up row stays on screen before its past days are asked for. */
private const val ARCHIVE_ROW_VISIBLE_MS = 600L

/** A title gets at least this much room, about five letters. In a shorter cell there is none, instead of a stump. */
private const val TITLE_ROOM = 78f

/** What the keys and the pointer do in the grid. */
internal class GuideGridActions(
    val onOk: () -> Unit,
    val onMenu: () -> Unit,
    val onDetails: () -> Unit,
    /** The press to the earlier side with nothing earlier to go to. */
    val onGroups: () -> Unit,
    /** Up from the first row. */
    val onTop: () -> Unit,
)

/**
 * The rows of the guide. The grid is one element for the D-pad and draws the focus on a programme itself, from
 * [state]. It is there and takes the focus while the guide loads and when it has nothing to show ([content] is then
 * whatever says so), so the focus always has a place.
 */
@Composable
internal fun GuideGrid(
    state: GuideGridState,
    now: Long,
    requester: FocusRequester,
    actions: GuideGridActions,
    /** Read by the semantics only, as it changes with every key press. */
    description: () -> String,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val px = with(density) { 1.mpx.toPx() }
    val rowPitch = (GuideSize.ROW + GuideSize.ROW_GAP) * px
    val halfHour = 30 * GuideSize.PX_PER_MIN * px
    var rowRest by remember { mutableStateOf(0f) }
    var timeRest by remember { mutableStateOf(0f) }
    val latestNow by rememberUpdatedState(now)
    val latest by rememberUpdatedState(actions)
    // The time line runs from left to right in every language, so a drag means the same everywhere.
    val rows = rememberScrollableState { delta ->
        rowRest -= delta
        val by = (rowRest / rowPitch).toInt()
        if (by != 0) { rowRest -= by * rowPitch; state.scrollRows(by) }
        delta
    }
    val times = rememberScrollableState { delta ->
        timeRest -= delta
        val by = (timeRest / halfHour).toInt()
        if (by != 0) { timeRest -= by * halfHour; state.scrollTime(by, latestNow) }
        delta
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    /** Puts the cursor where the pointer is. True when it was there already. */
    fun point(at: Offset, width: Int): Boolean {
        val channelWidth = (GuideSize.CHANNEL + GuideSize.CHANNEL_OUT) * px
        val x = if (rtl) at.x - GuideSize.END_ROOM * px else at.x - channelWidth
        val onChannel = if (rtl) at.x > width - channelWidth else x < 0
        val time = if (onChannel) null else state.viewStart + (x / px / GuideSize.PX_PER_MIN * 60_000f).toLong()
        val index = state.firstRow + (at.y / rowPitch).toInt()
        val there = state.point(index, time, state.programmesOf(index), latestNow)
        runCatching { requester.requestFocus() }
        return there
    }
    Box(
        modifier
            .scrollable(rows, Orientation.Vertical)
            .scrollable(times, Orientation.Horizontal)
            .pointerInput(state, rtl) {
                detectTapGestures(
                    onLongPress = { if (state.channels.isNotEmpty()) { point(it, size.width); latest.onMenu() } },
                    onTap = { if (state.channels.isEmpty() || point(it, size.width)) latest.onOk() },
                )
            }
            .guideGridKeys(state, { latestNow }, { latest })
            // The programmes are no focus stops of their own, so a screen reader hears them from here.
            .semantics { contentDescription = description(); liveRegion = LiveRegionMode.Polite }
            .focusRequester(requester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .focusable(),
    ) { content() }
}

@Composable
private fun Modifier.guideGridKeys(state: GuideGridState, now: () -> Long, actions: () -> GuideGridActions): Modifier {
    // OK went down here and is not used up yet by holding it.
    var pressed by remember { mutableStateOf(false) }
    return onKeyEvent { e ->
        val down = e.type == KeyEventType.KeyDown
        val again = e.nativeKeyEvent.repeatCount > 0
        when (e.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                when {
                    down && !again -> pressed = true
                    down && pressed -> if (state.channels.isNotEmpty()) { pressed = false; actions().onMenu() }
                    !down && pressed -> { pressed = false; actions().onOk() }
                }
                true
            }
            Key.Menu -> { if (down && !again && state.channels.isNotEmpty()) actions().onMenu(); true }
            Key.Info -> { if (down && !again && state.channels.isNotEmpty()) actions().onDetails(); true }
            Key.DirectionUp -> { if (down && !state.step(-1) && !again) actions().onTop(); true }
            Key.DirectionDown -> { if (down) state.step(+1); true }
            // The arrows follow the time line, which runs from left to right in every language. A held key stops
            // at the first programme: only a new press goes on to the groups.
            Key.DirectionLeft -> {
                if (down && (state.channels.isEmpty() || !state.earlier(state.programmesOf(state.row), now())) && !again) actions().onGroups()
                true
            }
            Key.DirectionRight -> { if (down && state.channels.isNotEmpty()) state.later(state.programmesOf(state.row), now()); true }
            else -> false
        }
    }
}

/** What every row is written and drawn with, the same for all of them. */
internal class GuideLook(
    val measurer: TextMeasurer,
    /** The name of a channel, and the smaller one for a name that takes two lines. */
    val name: TextStyle,
    val smallName: TextStyle,
    val nameColor: Color,
    val activeName: Color,
    val favorite: Color,
    val title: TextStyle,
    val cells: GuideCellColors,
    val nothing: String,
)

@Composable
private fun rememberGuideLook(): GuideLook {
    val measurer = rememberKeptMeasurer()
    val name = stageText(30, 600)
    val smallName = stageText(24, 600).copy(lineHeight = 28.mpxSp)
    val title = stageText(25, 600).copy(textDirection = TextDirection.Content)
    val palette = LocalStagePalette.current
    val accent = stageAccent.accent
    val cells = guideCellColors()
    val nothing = stringResource(R.string.content_epg_no_programme)
    return remember(measurer, name, smallName, title, palette, accent, nothing) {
        GuideLook(measurer, name, smallName, palette.text, accent, palette.favorite, title, cells, nothing)
    }
}

/** The rows on screen. [row] draws one, in the state the focus is in there. */
@Composable
internal fun GuideRows(state: GuideGridState, row: @Composable (index: Int, channel: ChannelEntity, selected: Boolean, look: GuideLook) -> Unit) {
    val look = rememberGuideLook()
    Column(verticalArrangement = Arrangement.spacedBy(GuideSize.ROW_GAP.mpx)) {
        for (i in state.firstRow until minOf(state.firstRow + state.visibleRows, state.channels.size)) {
            val channel = state.channels[i]
            key(channel.id) { row(i, channel, i == state.row, look) }
        }
    }
}

/**
 * One row: the channel, and its programmes along the time line. The programmes are read when the row comes on
 * screen. [selected] is the row of the cursor, [focused] says that the grid has the D-pad focus.
 */
@Composable
internal fun GuideRow(
    vm: EpgViewModel,
    state: GuideGridState,
    look: GuideLook,
    index: Int,
    channel: ChannelEntity,
    name: String,
    dot: Color?,
    favorite: Boolean,
    selected: Boolean,
    focused: Boolean,
    windowStart: Long,
    now: Long,
    /** Another number when programmes that were read before may have changed. */
    cacheRevision: Int,
    recordingStarts: Set<Long>,
    reminderStarts: Set<Long>,
) {
    // The cache first, so a row that comes back is drawn at once. A miss reads this one channel.
    // The guide id is a key too: a match that is made or cleared gives the same channel other programmes.
    val programmes by produceState(initialValue = vm.cachedProgrammes(channel), channel.id, channel.epgChannelId, windowStart, cacheRevision) {
        value = vm.cachedProgrammes(channel) ?: vm.programmesFor(channel, index)
        // Still empty: ask again a little later, twice, before the row settles on "No program".
        repeat(2) {
            if (value?.isNotEmpty() == true) return@produceState
            delay(3_000)
            value = vm.programmesFor(channel, index)
        }
    }
    SideEffect { state.loaded(channel.id, programmes) }
    // A catch-up row that stays on screen asks for its past days. A row that only passes by does not.
    if (channel.catchup) LaunchedEffect(channel.id) {
        delay(ARCHIVE_ROW_VISIBLE_MS)
        vm.requestArchiveGuide(channel)
    }
    Box(Modifier.fillMaxWidth().height(GuideSize.ROW.mpx)) {
        GuideChannelCell(look, channel, name, dot, favorite, active = selected && focused)
        GuideCells(
            look, state, programmes, now, focused = selected && focused, { vm.canCatchup(channel, it, now) }, recordingStarts, reminderStarts,
            Modifier.padding(start = (GuideSize.CHANNEL + GuideSize.CHANNEL_OUT).mpx),
        )
    }
}

/**
 * The channel: the playlist's dot, the logo, the name and the heart, which is there for a favourite and on the row
 * with the focus. A name that does not fit on one line is set smaller on two. All but the logo is drawn on one
 * canvas, and as a layer of its own: a step through the rows then draws two of them again, not the page.
 */
@Composable
private fun GuideChannelCell(look: GuideLook, channel: ChannelEntity, name: String, dot: Color?, favorite: Boolean, active: Boolean) {
    Box(
        Modifier.width(GuideSize.CHANNEL_CELL.mpx).fillMaxHeight().graphicsLayer { }
            .semantics { text = AnnotatedString(name) }
            .drawWithCache {
                val start = GuideSize.DOT_ROOM.mpx.roundToPx() + GuideSize.LOGO.mpx.roundToPx() + GuideSize.CELL_GAP.mpx.roundToPx()
                val heart = GuideSize.HEART.mpx.roundToPx()
                val heartStart = size.width.toInt() - GuideSize.CELL_END.mpx.roundToPx() - heart
                val room = Constraints(maxWidth = (heartStart - GuideSize.CELL_GAP.mpx.roundToPx() - start).coerceAtLeast(0), maxHeight = size.height.toInt())
                val title = look.nameLayout(name, room, (GuideSize.NAME - NAME_ROUNDING).mpx.toPx(), layoutDirection)
                val dotSize = 8.mpx.roundToPx()
                /** Something of this size, in the middle of the height and so far from the start. */
                fun at(from: Int, width: Int, height: Int) = Offset(
                    if (layoutDirection == LayoutDirection.Rtl) size.width - from - width else from.toFloat(),
                    ((size.height - height) / 2f).roundToInt().toFloat(),
                )
                onDrawBehind {
                    if (dot != null) drawCircle(dot, dotSize / 2f, at(0, dotSize, dotSize) + Offset(dotSize / 2f, dotSize / 2f))
                    drawText(title, if (active) look.activeName else look.nameColor, at(start, title.size.width, title.size.height))
                    if (favorite || active) {
                        val color = if (favorite) look.favorite else look.nameColor
                        drawStageGlyph(OwnTVIcon.FAVORITE, color, at(heartStart, heart, heart), heart.toFloat(), filled = favorite)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.padding(start = GuideSize.DOT_ROOM.mpx)) { LivePlate(channel.displayLogoUrl, GuideSize.LOGO.mpx, 44.mpx, radius = 7.mpx, name = name) }
    }
}

/** [name] on one line when that is no wider than [oneLine], else smaller on two, in [room]. */
private fun GuideLook.nameLayout(name: String, room: Constraints, oneLine: Float, direction: LayoutDirection): TextLayoutResult {
    val large = measurer.measure(name, this.name, maxLines = 1, softWrap = false)
    val fits = large.size.width <= oneLine
    // As it is, that layout only stands at the start of its room when it is written from left to right.
    val isPlain = direction == LayoutDirection.Ltr && large.getParagraphDirection(0) == ResolvedTextDirection.Ltr && large.size.height <= room.maxHeight
    if (fits && isPlain) return large
    return measurer.measure(
        name, if (fits) this.name else smallName, TextOverflow.Ellipsis, maxLines = if (fits) 1 else 2,
        constraints = room.copy(minWidth = room.maxWidth),
    )
}

internal class GuideCellColors(
    val idle: Color, val idleText: Color, val past: Color, val pastText: Color, val running: Color, val runningText: Color,
    val elapsed: Color, val focus: Color, val focusText: Color, val focusElapsed: Color, val mark: Color, val focusMark: Color,
    val recording: Color, val focusRecording: Color,
)

@Composable
private fun guideCellColors(): GuideCellColors {
    val p = LocalStagePalette.current
    return GuideCellColors(
        idle = stageTone(Color(0xFF161C1C), Color(0xFFE4E7DE)), idleText = stageTone(Color(0xFFC4CAC5), p.body),
        past = stageTone(Color(0xFF121717), Color(0xFFECEEE7)), pastText = stageTone(Color(0xFF87918E), p.dim),
        running = stageTone(Color(0xFF253030), Color(0xFFD2D9CF)), runningText = p.text,
        elapsed = stageTone(Color(0xFF1A2222), Color(0xFFE0E5DB)),
        focus = p.focusFill, focusText = p.focusInk, focusElapsed = stageTone(Color(0xFFDFD2B4), Color(0xFF33433D)),
        mark = p.muted, focusMark = p.focusInk2, recording = p.danger, focusRecording = p.onFocus.danger,
    )
}

/**
 * The programmes of one row, drawn on one canvas, so a week of guide costs no more than what is on screen. The
 * part of the running programme that is over is filled. Marks for a recording, a reminder and catch-up stand at
 * the end of the cell. The times are in the band above the grid.
 */
@Composable
private fun GuideCells(
    look: GuideLook,
    state: GuideGridState,
    programmes: List<EpgProgrammeEntity>?,
    now: Long,
    focused: Boolean,
    /** Asked for the cells that are drawn only: a row holds days of programmes. */
    canReplay: (EpgProgrammeEntity) -> Boolean,
    recordingStarts: Set<Long>,
    reminderStarts: Set<Long>,
    modifier: Modifier,
) {
    val colors = look.cells
    // Mirrored, the cells end at the other edge of the screen, where the first of them would touch it.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.fillMaxSize().padding(end = if (rtl) GuideSize.END_ROOM.mpx else 0.mpx).clipToBounds()) {
        val px = 1.mpx.toPx()
        val ppm = GuideSize.PX_PER_MIN * px
        val view = state.viewStart
        val viewEnd = view + (size.width / ppm * 60_000f).toLong()
        val textEnd = size.width - if (rtl) 0f else GuideSize.END_ROOM * px
        val corner = CornerRadius(8 * px)
        fun xAt(t: Long) = (t - view) / 60_000f * ppm

        fun cell(from: Long, to: Long, fill: Color, elapsed: Color?, text: String, textColor: Color, marks: List<Triple<OwnTVIcon, Color, Boolean>>) {
            val x = xAt(maxOf(from, view))
            val right = minOf(xAt(to) - GuideSize.ROW_GAP * px, size.width + corner.x)
            if (right - x < 2 * px) return
            val box = Size(right - x, size.height)
            drawRoundRect(fill, Offset(x, 0f), box, corner)
            if (elapsed != null) {
                val gone = xAt(now)
                if (gone > x) clipRect(left = x, right = minOf(gone, right)) { drawRoundRect(elapsed, Offset(x, 0f), box, corner) }
            }
            val inner = minOf(right, textEnd) - 11 * px
            var textRight = inner
            val icon = 24 * px
            val shown = marks.take((((inner - x - 11 * px) / (icon + 8 * px)).toInt()).coerceAtLeast(0))
            var markX = inner - shown.size * icon - (shown.size - 1).coerceAtLeast(0) * 8 * px
            if (shown.isNotEmpty()) textRight = markX - 10 * px
            for ((glyph, tint, filled) in shown) {
                drawStageGlyph(glyph, tint, Offset(markX, (size.height - icon) / 2f), icon, filled)
                markX += icon + 8 * px
            }
            val room = (textRight - x - 11 * px).toInt()
            if (room < TITLE_ROOM * px || text.isEmpty()) return
            val title = look.measurer.measure(text, look.title, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = room))
            drawText(title, textColor, topLeft = Offset(x + 11 * px, (size.height - title.size.height) / 2f))
        }

        if (programmes == null) return@Canvas cell(view, viewEnd + HALF_HOUR_MS, if (focused) colors.focus else colors.past, null, "", colors.pastText, emptyList())
        // Only the row with the focus reads the cursor, so a key press redraws that row and not all of them.
        val under = if (focused) programmeAt(programmes, state.cursor) else null
        // Feeds sometimes have two programmes for the same time. Each is drawn from where the one before it
        // ends, so they never lie on top of each other.
        var until = view
        for (p in programmes) {
            if (p.startMs >= viewEnd) break
            val from = maxOf(p.startMs, until)
            if (p.stopMs <= from) continue
            until = p.stopMs
            val here = p === under
            val running = now in p.startMs until p.stopMs
            val past = p.stopMs <= now
            cell(
                from, p.stopMs,
                fill = if (here) colors.focus else if (running) colors.running else if (past) colors.past else colors.idle,
                elapsed = if (!running) null else if (here) colors.focusElapsed else colors.elapsed,
                text = p.title,
                textColor = if (here) colors.focusText else if (running) colors.runningText else if (past) colors.pastText else colors.idleText,
                marks = listOfNotNull(
                    Triple(OwnTVIcon.REC, if (here) colors.focusRecording else colors.recording, true).takeIf { p.startMs in recordingStarts },
                    Triple(OwnTVIcon.BELL, if (here) colors.focusMark else colors.mark, false).takeIf { p.startMs in reminderStarts },
                    Triple(OwnTVIcon.REWIND, if (here) colors.focusMark else colors.mark, false).takeIf { canReplay(p) },
                ),
            )
        }
        val empty = programmes.none { it.stopMs > view && it.startMs < viewEnd }
        if (focused && under == null) {
            val cursor = state.cursor
            // The cursor is on a stretch with nothing on, so that stretch is the cell with the focus.
            val from = programmes.lastOrNull { it.stopMs <= cursor }?.stopMs ?: view
            val to = programmes.firstOrNull { it.startMs > cursor }?.startMs ?: (viewEnd + HALF_HOUR_MS)
            cell(from, to, colors.focus, null, look.nothing, colors.focusText, emptyList())
        } else if (empty) {
            cell(view, viewEnd + HALF_HOUR_MS, colors.past, null, look.nothing, colors.pastText, emptyList())
        }
    }
}

/**
 * The time line: a time every half hour, and a tick with "Now" at this moment. Times that would run into that
 * word are left out.
 */
@Composable
internal fun GuideTimeLine(state: GuideGridState, now: Long, modifier: Modifier = Modifier) {
    val formatTime = rememberSystemTimeFormatter()
    val measurer = rememberKeptMeasurer()
    val timeStyle = stageText(24, 500).copy(color = StageColors.Muted, fontFeatureSettings = "tnum")
    val accent = stageAccent.accent
    val nowStyle = stageText(24, 700).copy(color = accent)
    val nowText = stringResource(R.string.content_epg_now_short)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // A layer, so it is not drawn again for what changes around it.
    Canvas(modifier.graphicsLayer { }.height(GuideSize.TIMES.mpx).padding(end = if (rtl) GuideSize.END_ROOM.mpx else 0.mpx)) {
        val px = 1.mpx.toPx()
        val ppm = GuideSize.PX_PER_MIN * px
        val view = state.viewStart
        if (view == 0L) return@Canvas
        val end = size.width - if (rtl) 0f else GuideSize.END_ROOM * px / 2f
        fun xAt(t: Long) = (t - view) / 60_000f * ppm
        val nowShown = now >= view && xAt(now) < end
        var t = view
        while (xAt(t) < end) {
            // Eight minutes is half the width of a time.
            if (!nowShown || abs(t + 8 * 60_000L - now) > 18 * 60_000L) {
                val label = measurer.measure(formatTime(t), timeStyle, maxLines = 1, softWrap = false)
                val x = xAt(t) + 11 * px
                if (x + label.size.width <= end) drawText(label, topLeft = Offset(x, px))
            }
            t += HALF_HOUR_MS
        }
        if (nowShown) {
            val x = xAt(now)
            val label = measurer.measure(nowText, nowStyle, maxLines = 1, softWrap = false)
            drawText(label, topLeft = Offset((x - label.size.width / 2f).coerceAtLeast(0f), 0f))
            drawRoundRect(accent, Offset(x - 2 * px, 29 * px), Size(4 * px, 12 * px), CornerRadius(2 * px))
        }
    }
}

/**
 * The channel's name in the grid: without the provider's tags, and without the name of the group when it starts
 * with it ("Cinema Highlights" is "Highlights" in the group Cinema).
 */
internal fun guideChannelName(name: String, group: String?): String {
    val plain = providerName(name).name
    val rest = group?.let { g -> plain.takeIf { it.startsWith("$g ", ignoreCase = true) }?.substring(g.length)?.trim() }
    return rest?.takeIf { it.isNotEmpty() } ?: plain
}
