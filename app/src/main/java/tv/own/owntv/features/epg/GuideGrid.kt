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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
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
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import tv.own.owntv.ui.components.OwnScope
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.drawStageGlyph
import tv.own.owntv.ui.format.providerName
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.stage.rememberTurnCount
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StagePalette
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText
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
    val dragRest = remember { FloatArray(2) }
    val latestNow by rememberUpdatedState(now)
    val latest by rememberUpdatedState(actions)
    // The time line runs from left to right in every language, so a drag means the same everywhere.
    val rows = rememberScrollableState { delta ->
        dragRest[0] -= delta
        val by = (dragRest[0] / rowPitch).toInt()
        if (by != 0) { dragRest[0] -= by * rowPitch; state.scrollRows(by) }
        delta
    }
    val times = rememberScrollableState { delta ->
        dragRest[1] -= delta
        val by = (dragRest[1] / halfHour).toInt()
        if (by != 0) { dragRest[1] -= by * halfHour; state.scrollTime(by, latestNow) }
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
    val pressed = remember { booleanArrayOf(false) }
    return onKeyEvent { e ->
        val down = e.type == KeyEventType.KeyDown
        val again = e.nativeKeyEvent.repeatCount > 0
        when (e.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                when {
                    down && !again -> pressed[0] = true
                    down && pressed[0] -> if (state.channels.isNotEmpty()) { pressed[0] = false; actions().onMenu() }
                    !down && pressed[0] -> { pressed[0] = false; actions().onOk() }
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
@Immutable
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
    val smallNameBase = stageText(24, 600)
    val titleBase = stageText(25, 600)
    val palette = LocalStagePalette.current
    val accent = stageAccent.accent
    val nothing = stringResource(R.string.content_epg_no_programme)
    return remember(measurer, name, smallNameBase, titleBase, palette, accent, nothing) {
        val smallName = smallNameBase.copy(lineHeight = 28.mpxSp)
        val title = titleBase.copy(textDirection = TextDirection.Content)
        GuideLook(measurer, name, smallName, palette.text, accent, palette.favorite, title, guideCellColors(palette), nothing)
    }
}

private const val GUIDE_FIRST_ROWS = 3
private const val GUIDE_STEP_ROWS = 4

/** The rows on screen. [row] draws one, in the state the focus is in there. */
@Composable
internal fun GuideRows(
    state: GuideGridState,
    inTurns: Boolean = false,
    row: @Composable (index: Int, channel: ChannelEntity, selected: Boolean, look: GuideLook) -> Unit,
) {
    val look = rememberGuideLook()
    val total = minOf(state.visibleRows, (state.channels.size - state.firstRow).coerceAtLeast(0))
    val onTopRows = Snapshot.withoutReadObservation { state.row - state.firstRow < GUIDE_FIRST_ROWS }
    val shown = rememberTurnCount(total, first = GUIDE_FIRST_ROWS, step = GUIDE_STEP_ROWS, enabled = inTurns && onTopRows)
    Column(verticalArrangement = Arrangement.spacedBy(GuideSize.ROW_GAP.mpx)) {
        for (i in state.firstRow until state.firstRow + shown) {
            val channel = state.channels[i]
            key(channel.id) {
                OwnScope {
                    val selected by remember(state, i) { derivedStateOf { state.row == i } }
                    row(i, channel, selected, look)
                }
            }
        }
    }
}

private val GuideCellsStartPadding = Modifier.padding(start = (GuideSize.CHANNEL + GuideSize.CHANNEL_OUT).mpx)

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
    // The cache first, so a row that comes back is drawn at once. Remembered on the same keys as the
    // producer so vertical focus steps and minute ticks do not recompute the shift and cache key.
    val initialProgrammes = remember(vm, channel.id, channel.epgChannelId, windowStart, cacheRevision) {
        vm.cachedProgrammes(channel)
    }
    // The guide id is a key too: a match that is made or cleared gives the same channel other programmes.
    val programmes by produceState(initialValue = initialProgrammes, channel.id, channel.epgChannelId, windowStart, cacheRevision) {
        value = vm.cachedProgrammes(channel) ?: vm.programmesFor(channel, index)
        // Still empty: ask again a little later, twice, before the row settles on "No program".
        repeat(2) {
            if (value?.isNotEmpty() == true) return@produceState
            delay(3_000)
            value = vm.programmesFor(channel, index)
        }
    }
    SideEffect { state.loaded(channel.id, programmes) }
    // Read selection, focus, favorite, dot and clock in draw so stepping rows or ticking the minute skips
    // recomposing the channel cell (and its text layout cache) and the programme canvas.
    val activeState = rememberUpdatedState(selected && focused)
    val nowState = rememberUpdatedState(now)
    val dotState = rememberUpdatedState(dot ?: Color.Unspecified)
    val favoriteState = rememberUpdatedState(favorite)
    val canReplay = remember(vm, channel, nowState) { { p: EpgProgrammeEntity -> vm.canCatchup(channel, p, nowState.value) } }
    Box(Modifier.fillMaxWidth().height(GuideSize.ROW.mpx)) {
        GuideChannelCell(look, channel, name, dotState, favoriteState, activeState)
        GuideCells(
            look, state, programmes, nowState, activeState, canReplay, recordingStarts, reminderStarts,
            GuideCellsStartPadding,
        )
    }
}

/**
 * The channel: the playlist's dot, the logo, the name and the heart, which is there for a favourite and on the row
 * with the focus. A name that does not fit on one line is set smaller on two. All but the logo is drawn on one
 * canvas, and as a layer of its own: a step through the rows then draws two of them again, not the page.
 */
@Composable
private fun GuideChannelCell(
    look: GuideLook,
    channel: ChannelEntity,
    name: String,
    dot: State<Color>,
    favorite: State<Boolean>,
    active: State<Boolean>,
) {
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
                val dotRadius = dotSize / 2f
                val rtl = layoutDirection == LayoutDirection.Rtl
                /** Something of this size, in the middle of the height and so far from the start. */
                fun at(from: Int, width: Int, height: Int) = Offset(
                    if (rtl) size.width - from - width else from.toFloat(),
                    ((size.height - height) / 2f).roundToInt().toFloat(),
                )
                val dotCenter = at(0, dotSize, dotSize) + Offset(dotRadius, dotRadius)
                val titleAt = at(start, title.size.width, title.size.height)
                val heartAt = at(heartStart, heart, heart)
                val heartSize = heart.toFloat()
                onDrawBehind {
                    val dotColor = dot.value
                    if (dotColor != Color.Unspecified) drawCircle(dotColor, dotRadius, dotCenter)
                    val isActive = active.value
                    drawText(title, if (isActive) look.activeName else look.nameColor, titleAt)
                    val isFavorite = favorite.value
                    if (isFavorite || isActive) {
                        val color = if (isFavorite) look.favorite else look.nameColor
                        drawStageGlyph(OwnTVIcon.FAVORITE, color, heartAt, heartSize, filled = isFavorite)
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

@Immutable
internal class GuideCellColors(
    val idle: Color, val idleText: Color, val past: Color, val pastText: Color, val running: Color, val runningText: Color,
    val elapsed: Color, val focus: Color, val focusText: Color, val focusElapsed: Color, val mark: Color, val focusMark: Color,
    val recording: Color, val focusRecording: Color,
)

private fun guideCellColors(p: StagePalette): GuideCellColors {
    fun tone(dark: Color, light: Color) = if (p.isLight) light else dark
    return GuideCellColors(
        idle = tone(Color(0xFF161C1C), Color(0xFFE4E7DE)), idleText = tone(Color(0xFFC4CAC5), p.body),
        past = tone(Color(0xFF121717), Color(0xFFECEEE7)), pastText = tone(Color(0xFF87918E), p.dim),
        running = tone(Color(0xFF253030), Color(0xFFD2D9CF)), runningText = p.text,
        elapsed = tone(Color(0xFF1A2222), Color(0xFFE0E5DB)),
        focus = p.focusFill, focusText = p.focusInk, focusElapsed = tone(Color(0xFFDFD2B4), Color(0xFF33433D)),
        mark = p.muted, focusMark = p.focusInk2, recording = p.danger, focusRecording = p.onFocus.danger,
    )
}

internal const val GUIDE_MARK_REC = 1
internal const val GUIDE_MARK_REMINDER = 2
internal const val GUIDE_MARK_REPLAY = 4

internal fun guideMarkFlags(recording: Boolean, reminder: Boolean, replay: Boolean): Int {
    var flags = 0
    if (recording) flags = flags or GUIDE_MARK_REC
    if (reminder) flags = flags or GUIDE_MARK_REMINDER
    if (replay) flags = flags or GUIDE_MARK_REPLAY
    return flags
}

internal fun guideMarkCount(flags: Int): Int =
    (flags and 1) + ((flags ushr 1) and 1) + ((flags ushr 2) and 1)

private val EMPTY_LONG_ARRAY = LongArray(0)

private fun Set<Long>.toLongArrayOrEmpty(): LongArray {
    if (isEmpty()) return EMPTY_LONG_ARRAY
    val out = LongArray(size)
    var i = 0
    for (v in this) out[i++] = v
    return out
}

private fun LongArray.containsLong(value: Long): Boolean {
    for (i in indices) {
        if (this[i] == value) return true
    }
    return false
}

/**
 * Prefix maximum of [EpgProgrammeEntity.stopMs] for a row sorted by [EpgProgrammeEntity.startMs].
 * Overlapping feeds can have a long earlier programme that ends past shorter later ones, so `stopMs`
 * itself is not monotonic; the prefix maximum is, so lower-bound binary search finds the exact first
 * programme with `stopMs > t` in O(log n) with zero draw-time allocations.
 */
internal fun programmePrefixMaxStops(programmes: List<EpgProgrammeEntity>): LongArray {
    if (programmes.isEmpty()) return EMPTY_LONG_ARRAY
    val maxStops = LongArray(programmes.size)
    var running = Long.MIN_VALUE
    for (i in programmes.indices) {
        val stop = programmes[i].stopMs
        if (stop > running) running = stop
        maxStops[i] = running
    }
    return maxStops
}

/** Smallest index `i` with `programmes[i].stopMs > time`, or `prefixMaxStops.size` if none. */
internal fun firstProgrammeEndingAfter(prefixMaxStops: LongArray, time: Long): Int {
    var lo = 0
    var hi = prefixMaxStops.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (prefixMaxStops[mid] <= time) lo = mid + 1 else hi = mid
    }
    return lo
}

/** Smallest index `i` with `programmes[i].startMs > time`, or `programmes.size` if none. */
internal fun firstProgrammeStartingAfter(programmes: List<EpgProgrammeEntity>, time: Long): Int {
    var lo = 0
    var hi = programmes.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (programmes[mid].startMs <= time) lo = mid + 1 else hi = mid
    }
    return lo
}

/**
 * First programme in [programmes] (sorted by [EpgProgrammeEntity.startMs]) covering [time],
 * matching [programmeAt] identically across overlaps and gaps in O(log n).
 */
internal fun programmeAtIndexed(
    programmes: List<EpgProgrammeEntity>,
    prefixMaxStops: LongArray,
    time: Long,
): EpgProgrammeEntity? {
    var i = firstProgrammeEndingAfter(prefixMaxStops, time)
    while (i < programmes.size) {
        val p = programmes[i]
        if (p.startMs > time) return null
        if (time < p.stopMs) return p
        i++
    }
    return null
}

/** Start of the empty stretch under [cursor] when no programme covers [cursor]. */
internal fun guideGapStart(
    programmes: List<EpgProgrammeEntity>,
    cursor: Long,
    view: Long,
    nextIdx: Int = firstProgrammeStartingAfter(programmes, cursor),
): Long = if (nextIdx > 0) programmes[nextIdx - 1].stopMs else view

/** End of the empty stretch under [cursor] when no programme covers [cursor]. */
internal fun guideGapEnd(
    programmes: List<EpgProgrammeEntity>,
    viewEnd: Long,
    nextIdx: Int,
): Long = if (nextIdx < programmes.size) programmes[nextIdx].startMs else viewEnd + HALF_HOUR_MS

/** Small flat cache of measured cell titles per row so redraws on cursor moves allocate nothing. */
private class CellTextCache(private val capacity: Int = 20) {
    private val texts = arrayOfNulls<String>(capacity)
    private val rooms = IntArray(capacity)
    private val results = arrayOfNulls<TextLayoutResult>(capacity)
    private var next = 0

    fun getOrMeasure(
        measurer: TextMeasurer,
        style: TextStyle,
        text: String,
        room: Int,
    ): TextLayoutResult {
        for (i in 0 until capacity) {
            if (rooms[i] == room && texts[i] == text) {
                results[i]?.let { return it }
            }
        }
        val measured = measurer.measure(
            text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1,
            constraints = Constraints(maxWidth = room),
        )
        texts[next] = text
        rooms[next] = room
        results[next] = measured
        next = (next + 1) % capacity
        return measured
    }
}

/** Small flat cache of formatted and measured time-line labels keyed by epoch timestamp. */
private class TimeLabelCache(private val capacity: Int = 24) {
    private val times = LongArray(capacity) { Long.MIN_VALUE }
    private val results = arrayOfNulls<TextLayoutResult>(capacity)
    private var next = 0

    fun getOrMeasure(
        measurer: TextMeasurer,
        style: TextStyle,
        formatTime: (Long) -> String,
        time: Long,
    ): TextLayoutResult {
        for (i in 0 until capacity) {
            if (times[i] == time) {
                results[i]?.let { return it }
            }
        }
        val measured = measurer.measure(formatTime(time), style, maxLines = 1, softWrap = false)
        times[next] = time
        results[next] = measured
        next = (next + 1) % capacity
        return measured
    }
}

private fun guideXAt(t: Long, view: Long, ppm: Float): Float = (t - view) / 60_000f * ppm

private fun DrawScope.drawGuideCell(
    look: GuideLook,
    colors: GuideCellColors,
    textCache: CellTextCache,
    px: Float,
    ppm: Float,
    view: Long,
    now: Long,
    textEnd: Float,
    corner: CornerRadius,
    from: Long,
    to: Long,
    fill: Color,
    elapsed: Color,
    text: String,
    textColor: Color,
    markFlags: Int,
    focusedMark: Boolean,
) {
    val x = guideXAt(maxOf(from, view), view, ppm)
    val right = minOf(guideXAt(to, view, ppm) - GuideSize.ROW_GAP * px, size.width + corner.x)
    if (right - x < 2 * px) return
    val box = Size(right - x, size.height)
    drawRoundRect(fill, Offset(x, 0f), box, corner)
    if (elapsed != Color.Unspecified) {
        val gone = guideXAt(now, view, ppm)
        if (gone > x) clipRect(left = x, right = minOf(gone, right)) { drawRoundRect(elapsed, Offset(x, 0f), box, corner) }
    }
    val inner = minOf(right, textEnd) - 11 * px
    var textRight = inner
    if (markFlags != 0) {
        val icon = 24 * px
        val maxMarks = (((inner - x - 11 * px) / (icon + 8 * px)).toInt()).coerceAtLeast(0)
        val shownCount = minOf(guideMarkCount(markFlags), maxMarks)
        if (shownCount > 0) {
            var markX = inner - shownCount * icon - (shownCount - 1) * 8 * px
            textRight = markX - 10 * px
            val iconY = (size.height - icon) / 2f
            val step = icon + 8 * px
            var remaining = shownCount
            if (remaining > 0 && (markFlags and GUIDE_MARK_REC) != 0) {
                drawStageGlyph(OwnTVIcon.REC, if (focusedMark) colors.focusRecording else colors.recording, Offset(markX, iconY), icon, filled = true)
                markX += step
                remaining--
            }
            if (remaining > 0 && (markFlags and GUIDE_MARK_REMINDER) != 0) {
                drawStageGlyph(OwnTVIcon.BELL, if (focusedMark) colors.focusMark else colors.mark, Offset(markX, iconY), icon, filled = false)
                markX += step
                remaining--
            }
            if (remaining > 0 && (markFlags and GUIDE_MARK_REPLAY) != 0) {
                drawStageGlyph(OwnTVIcon.REWIND, if (focusedMark) colors.focusMark else colors.mark, Offset(markX, iconY), icon, filled = false)
            }
        }
    }
    val room = (textRight - x - 11 * px).toInt()
    if (room < TITLE_ROOM * px || text.isEmpty()) return
    val title = textCache.getOrMeasure(look.measurer, look.title, text, room)
    drawText(title, textColor, topLeft = Offset(x + 11 * px, (size.height - title.size.height) / 2f))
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
    nowState: State<Long>,
    focusedState: State<Boolean>,
    /** Asked for the cells that are drawn only: a row holds days of programmes. */
    canReplay: (EpgProgrammeEntity) -> Boolean,
    recordingStarts: Set<Long>,
    reminderStarts: Set<Long>,
    modifier: Modifier,
) {
    val colors = look.cells
    // Mirrored, the cells end at the other edge of the screen, where the first of them would touch it.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val prefixMaxStops = remember(programmes) { programmes?.let(::programmePrefixMaxStops) ?: EMPTY_LONG_ARRAY }
    val recordingArr = remember(recordingStarts) { recordingStarts.toLongArrayOrEmpty() }
    val reminderArr = remember(reminderStarts) { reminderStarts.toLongArrayOrEmpty() }
    val textCache = remember(look.measurer, look.title) { CellTextCache() }
    Canvas(modifier.fillMaxSize().padding(end = if (rtl) GuideSize.END_ROOM.mpx else 0.mpx).clipToBounds()) {
        val px = 1.mpx.toPx()
        val ppm = GuideSize.PX_PER_MIN * px
        val view = state.viewStart
        val viewEnd = view + (size.width / ppm * 60_000f).toLong()
        val textEnd = size.width - if (rtl) 0f else GuideSize.END_ROOM * px
        val corner = CornerRadius(8 * px)
        val now = nowState.value
        val focused = focusedState.value

        if (programmes == null) {
            drawGuideCell(
                look, colors, textCache, px, ppm, view, now, textEnd, corner,
                from = view, to = viewEnd + HALF_HOUR_MS,
                fill = if (focused) colors.focus else colors.past,
                elapsed = Color.Unspecified, text = "", textColor = colors.pastText,
                markFlags = 0, focusedMark = false,
            )
            return@Canvas
        }
        // Only the row with the focus reads the cursor, so a key press redraws that row and not all of them.
        val under = if (focused) programmeAtIndexed(programmes, prefixMaxStops, state.cursor) else null
        // Feeds sometimes have two programmes for the same time. Each is drawn from where the one before it
        // ends, so they never lie on top of each other.
        val firstVisible = firstProgrammeEndingAfter(prefixMaxStops, view)
        var until = view
        var i = firstVisible
        while (i < programmes.size) {
            val p = programmes[i]
            if (p.startMs >= viewEnd) break
            val from = maxOf(p.startMs, until)
            if (p.stopMs > from) {
                until = p.stopMs
                val here = p === under
                val running = now >= p.startMs && now < p.stopMs
                val past = p.stopMs <= now
                val flags = guideMarkFlags(
                    recording = recordingArr.isNotEmpty() && recordingArr.containsLong(p.startMs),
                    reminder = reminderArr.isNotEmpty() && reminderArr.containsLong(p.startMs),
                    replay = canReplay(p),
                )
                drawGuideCell(
                    look, colors, textCache, px, ppm, view, now, textEnd, corner,
                    from = from, to = p.stopMs,
                    fill = if (here) colors.focus else if (running) colors.running else if (past) colors.past else colors.idle,
                    elapsed = if (!running) Color.Unspecified else if (here) colors.focusElapsed else colors.elapsed,
                    text = p.title,
                    textColor = if (here) colors.focusText else if (running) colors.runningText else if (past) colors.pastText else colors.idleText,
                    markFlags = flags, focusedMark = here,
                )
            }
            i++
        }
        val empty = firstVisible >= programmes.size || programmes[firstVisible].startMs >= viewEnd
        if (focused && under == null) {
            val cursor = state.cursor
            // The cursor is on a stretch with nothing on, so that stretch is the cell with the focus.
            val nextIdx = firstProgrammeStartingAfter(programmes, cursor)
            val from = guideGapStart(programmes, cursor, view, nextIdx)
            val to = guideGapEnd(programmes, viewEnd, nextIdx)
            drawGuideCell(
                look, colors, textCache, px, ppm, view, now, textEnd, corner,
                from = from, to = to,
                fill = colors.focus, elapsed = Color.Unspecified,
                text = look.nothing, textColor = colors.focusText,
                markFlags = 0, focusedMark = false,
            )
        } else if (empty) {
            drawGuideCell(
                look, colors, textCache, px, ppm, view, now, textEnd, corner,
                from = view, to = viewEnd + HALF_HOUR_MS,
                fill = colors.past, elapsed = Color.Unspecified,
                text = look.nothing, textColor = colors.pastText,
                markFlags = 0, focusedMark = false,
            )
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
    val timeBase = stageText(24, 500)
    val muted = StageColors.Muted
    val timeStyle = remember(timeBase, muted) { timeBase.copy(color = muted, fontFeatureSettings = "tnum") }
    val accent = stageAccent.accent
    val nowBase = stageText(24, 700)
    val nowStyle = remember(nowBase, accent) { nowBase.copy(color = accent) }
    val nowText = stringResource(R.string.content_epg_now_short)
    val nowLabel = remember(measurer, nowText, nowStyle) { measurer.measure(nowText, nowStyle, maxLines = 1, softWrap = false) }
    val timeLabels = remember(measurer, timeStyle, formatTime) { TimeLabelCache() }
    val nowState = rememberUpdatedState(now)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // A layer, so it is not drawn again for what changes around it.
    Canvas(modifier.graphicsLayer { }.height(GuideSize.TIMES.mpx).padding(end = if (rtl) GuideSize.END_ROOM.mpx else 0.mpx)) {
        val px = 1.mpx.toPx()
        val ppm = GuideSize.PX_PER_MIN * px
        val view = state.viewStart
        if (view == 0L) return@Canvas
        val end = size.width - if (rtl) 0f else GuideSize.END_ROOM * px / 2f
        val currentNow = nowState.value
        val nowX = guideXAt(currentNow, view, ppm)
        val nowShown = currentNow >= view && nowX < end
        var t = view
        while (guideXAt(t, view, ppm) < end) {
            // Eight minutes is half the width of a time.
            if (!nowShown || abs(t + 8 * 60_000L - currentNow) > 18 * 60_000L) {
                val label = timeLabels.getOrMeasure(measurer, timeStyle, formatTime, t)
                val x = guideXAt(t, view, ppm) + 11 * px
                if (x + label.size.width <= end) drawText(label, topLeft = Offset(x, px))
            }
            t += HALF_HOUR_MS
        }
        if (nowShown) {
            drawText(nowLabel, topLeft = Offset((nowX - nowLabel.size.width / 2f).coerceAtLeast(0f), 0f))
            drawRoundRect(accent, Offset(nowX - 2 * px, 29 * px), Size(4 * px, 12 * px), CornerRadius(2 * px))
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
