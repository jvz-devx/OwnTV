package tv.own.owntv.ui.stage

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.fastMaxOfOrNull
import kotlinx.coroutines.flow.collectLatest

/** What the rows that come in later may take of a frame, so that a movement on screen goes on smoothly. */
private const val TURN_NANOS = 5_000_000L

/** The same while the page before this one still stands there: measure alone, while compose and draw share the frame. */
private const val UNSEEN_NANOS = 5_000_000L

/** A list is there after so many frames, whatever happens. */
private const val MOST_STEPS = 60

/**
 * A page that opens composes in its first frame only what it needs for the focus and the overall picture. The rest
 * comes in the frames after it, from top to bottom, a few milliseconds at a time ([inTurns], [InTurn]). Its place is
 * kept free, so nothing moves. A key comes after all of it: [finish] composes what is left before the key is handled.
 */
@Stable
class PageTurns internal constructor(internal val owner: Any?) {
    private val parts = mutableStateListOf<TurnPart>()
    private val seen = HashSet<Any>()
    private var frames = 0

    /** True while [finish] runs: what is composed by that has to be complete as well. */
    internal var isFinishing = false
        private set

    private var isUnseen = false

    internal fun hasSeen(page: Any): Boolean = page in seen

    internal fun markSeen(page: Any) { seen += page }

    internal fun add(part: TurnPart) { parts.add(part) }

    internal fun remove(part: TurnPart) { parts.remove(part) }

    private fun next(): TurnPart? = parts.firstOrNull { !it.isDone && it.isReady() }

    /** One frame: one part always gets on, each time another one, and the ones after it when there is time left. */
    internal fun give(nanos: Long = TURN_NANOS) {
        val waiting = parts.filter { !it.isDone && it.isReady() }
        val start = frames++
        var left = nanos
        for (i in waiting.indices) {
            left -= waiting[(start + i) % waiting.size].give(left, isFirst = i == 0)
            if (left <= 0L) break
        }
    }

    internal suspend fun run() = snapshotFlow { next() != null }.collectLatest { isWaiting ->
        if (isWaiting) while (next() != null) withFrameNanos { give(if (isUnseen) UNSEEN_NANOS else TURN_NANOS) }
    }

    /**
     * Until everything on the page is there, also what still reads its rows ([RowsAreComing]), and at most [nanos]. What
     * is ready by then comes in one go, so that nobody sees the rows come one by one.
     */
    internal suspend fun awaitRows(nanos: Long) {
        isUnseen = true
        try {
            var start = 0L
            while (parts.any { !it.isDone }) {
                val now = withFrameNanos { it }
                if (start == 0L) start = now
                if (now - start >= nanos) break
            }
        } finally {
            isUnseen = false
        }
        finish()
    }

    /** Everything there is, now. */
    fun finish() {
        if (isFinishing) return
        isFinishing = true
        try {
            while (true) (next() ?: break).finish()
        } finally {
            isFinishing = false
        }
    }
}

/** Null where nothing waits for its turn: everything is composed at once there. */
val LocalPageTurns = staticCompositionLocalOf<PageTurns?> { null }

@Composable
internal fun rememberPageTurns(): PageTurns {
    val view = LocalView.current
    val turns = remember(view) { PageTurns(view) }
    LaunchedEffect(turns) { turns.run() }
    return turns
}

/** A place with turns of its own, for a page in a popup: its keys do not come by the shell. */
@Composable
fun PageTurnsHost(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val turns = rememberPageTurns()
    Box(modifier.onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) turns.finish(); false }) {
        CompositionLocalProvider(LocalPageTurns provides turns) { content() }
    }
}

/**
 * True on the first visit to [page] in this host, false on later visits when its code and data are already warm.
 * Stays true throughout that first visit, and marks [page] once it leaves.
 */
@Composable
fun rememberIsFirstVisit(page: Any): Boolean {
    val turns = LocalPageTurns.current?.takeIf { it.owner === LocalView.current } ?: return false
    val first = remember(turns, page) { !turns.hasSeen(page) }
    if (first) DisposableEffect(turns, page) {
        onDispose { turns.markSeen(page) }
    }
    return first
}

/** Something that is composed bit by bit. */
@Stable
internal abstract class TurnPart(isDone: Boolean) {
    var isDone by mutableStateOf(isDone)
        protected set
    var remeasurement: Remeasurement? = null

    abstract fun isReady(): Boolean

    /** Goes on with about [nanos] of work, and says how much of it that takes. Only the [isFirst] one must do something. */
    abstract fun give(nanos: Long, isFirst: Boolean): Long

    protected abstract fun showAll()

    fun finish() {
        showAll()
        remeasurement?.forceRemeasure()
        isDone = true
    }
}

/** A lazy list or grid that is low at first and grows to its height, or narrow and grows to its width. */
internal class ListTurnPart(first: Int, private val step: Int, private val orientation: Orientation, isDone: Boolean, private val hasItems: () -> Boolean) : TurnPart(isDone) {
    /** How much of the list there is, in pixels. */
    internal var shown by mutableIntStateOf(if (isDone) Int.MAX_VALUE else first)
        private set
    private var full = Int.MAX_VALUE

    // What a pixel has cost so far.
    private var nanos = 0L
    private var pixels = 0
    private var last = 0
    private var isWhole = isDone
    private var steps = 0

    override fun isReady() = hasItems()

    override fun showAll() { shown = Int.MAX_VALUE }

    override fun give(nanos: Long, isFirst: Boolean): Long {
        // Not on the page any more in a way that it is measured: no reason to go on asking.
        if (++steps > MOST_STEPS) { showAll(); isDone = true; return 0L }
        val each = if (pixels > 0) this.nanos.toDouble() / pixels else 0.0
        // Nothing known yet: one step, and nothing else in this frame.
        val fits = if (each <= 0.0) step else (nanos / each).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (fits < step && !isFirst) return nanos
        val more = fits.coerceIn(step, maxOf(step, full - shown))
        shown += more
        return if (each <= 0.0) nanos else (more * each).toLong()
    }

    /** Takes in that the list was measured at [size] of [full] pixels, in [took]. An empty one waits for its rows. */
    internal fun measured(size: Int, full: Int, took: Long) {
        this.full = full
        if (!Snapshot.withoutReadObservation(hasItems)) return
        nanos += took
        pixels += (size - last).coerceAtLeast(0)
        last = size
        if (size >= full) { isWhole = true; isDone = true }
    }

    fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val vertical = orientation == Orientation.Vertical
        val full = if (vertical) constraints.maxHeight else constraints.maxWidth
        val size = shown.coerceAtMost(full)
        if (isWhole || size == Constraints.Infinity) {
            isWhole = true
            isDone = true
            val all = measurable.measure(constraints)
            return layout(all.width, all.height) { all.placeRelative(0, 0) }
        }
        val start = System.nanoTime()
        val part = measurable.measure(
            if (vertical) constraints.copy(minHeight = constraints.minHeight.coerceAtMost(size), maxHeight = size)
            else constraints.copy(minWidth = constraints.minWidth.coerceAtMost(size), maxWidth = size),
        )
        measured(size, full, System.nanoTime() - start)
        // A list that is cut off keeps the place of all of it.
        val taken = if (vertical) part.height else part.width
        val whole = if (taken >= size) full else maxOf(taken, if (vertical) constraints.minHeight else constraints.minWidth)
        return if (vertical) layout(part.width, whole) { part.placeRelative(0, 0) } else layout(whole, part.height) { part.placeRelative(0, 0) }
    }
}

/** A part of the page that is not there yet, or all of it. */
internal class WholeTurnPart(isDone: Boolean) : TurnPart(isDone) {
    var isShown by mutableStateOf(isDone)
        private set

    override fun isReady() = true

    override fun showAll() { isShown = true }

    // What it costs is not known, so it gets a frame for itself.
    override fun give(nanos: Long, isFirst: Boolean): Long {
        if (isFirst) {
            isShown = true
            isDone = true
        }
        return nanos
    }
}

/** A plain list or column that composes [first] items on its first frame and [step] more in each frame after. */
internal class CountTurnPart(first: Int, private val step: Int, isDone: Boolean) : TurnPart(isDone) {
    internal var shown by mutableIntStateOf(if (isDone) Int.MAX_VALUE else first)
        private set
    private var full = Int.MAX_VALUE
    private var steps = 0

    override fun isReady() = true

    override fun showAll() { shown = Int.MAX_VALUE }

    override fun give(nanos: Long, isFirst: Boolean): Long {
        if (!isFirst) return nanos
        if (++steps > MOST_STEPS || shown >= full) { showAll(); isDone = true; return 0L }
        val next = shown + step
        if (next >= full) {
            showAll()
            isDone = true
        } else {
            shown = next
        }
        return nanos
    }

    internal fun target(total: Int) { full = total }
}

/** Rows that are still being read, and have no list yet. */
private class ComingRows : TurnPart(isDone = false) {
    override fun isReady() = false
    override fun showAll() = Unit
    override fun give(nanos: Long, isFirst: Boolean) = 0L
}

/** Put this where a list will be while its rows are being read: the page before this one waits for them a moment longer. */
@Composable
fun RowsAreComing() {
    val turns = LocalPageTurns.current?.takeIf { it.owner === LocalView.current } ?: return
    DisposableEffect(turns) {
        val rows = ComingRows()
        turns.add(rows)
        onDispose { turns.remove(rows) }
    }
}

private class RemeasurementOf(private val part: TurnPart) : RemeasurementModifier {
    override fun onRemeasurementAvailable(remeasurement: Remeasurement) { part.remeasurement = remeasurement }
    override fun equals(other: Any?) = other is RemeasurementOf && other.part === part
    override fun hashCode() = part.hashCode()
}

@Composable
private fun <T : TurnPart> rememberTurnPart(key: Any?, enabled: Boolean, new: (isDone: Boolean) -> T): T {
    val turns = LocalPageTurns.current?.takeIf { it.owner === LocalView.current }
    val part = remember(turns, key) { new(!enabled || turns == null || turns.isFinishing) }
    if (turns != null) DisposableEffect(turns, part) {
        turns.add(part)
        onDispose { turns.remove(part) }
    }
    return part
}

/**
 * For a lazy list on a page that opens: it starts with [first] of its length and gets the rest in the next frames,
 * [step] or more at a time. Put it last on the modifier, after the size.
 *
 * [first] has to reach to the end of the row that has or gets the focus. Another [key] starts again, as with another
 * list in the same place. Not [enabled] for a list that scrolls to a row or gives it the focus as soon as it is there.
 */
@Composable
fun Modifier.inTurns(
    state: LazyListState,
    first: Dp,
    step: Dp,
    orientation: Orientation = Orientation.Vertical,
    key: Any? = null,
    enabled: Boolean = true,
): Modifier = inTurns(first, step, orientation, listOf(state, key), enabled) { state.layoutInfo.totalItemsCount > 0 }

/** The same for a grid: [step] is the height of a row. */
@Composable
fun Modifier.inTurns(
    state: LazyGridState,
    first: Dp,
    step: Dp,
    orientation: Orientation = Orientation.Vertical,
    key: Any? = null,
    enabled: Boolean = true,
): Modifier = inTurns(first, step, orientation, listOf(state, key), enabled) { state.layoutInfo.totalItemsCount > 0 }

@Composable
private fun Modifier.inTurns(first: Dp, step: Dp, orientation: Orientation, key: Any?, enabled: Boolean, hasItems: () -> Boolean): Modifier {
    val density = LocalDensity.current
    val part = rememberTurnPart(key, enabled) { isDone ->
        with(density) { ListTurnPart(first.roundToPx(), step.roundToPx().coerceAtLeast(1), orientation, isDone, hasItems) }
    }
    return this then remember(part) {
        RemeasurementOf(part) then Modifier.layout { measurable, constraints -> with(part) { measure(measurable, constraints) } }
    }
}

/**
 * [content] a few frames after the page it is on, for a part without the focus that is no list. Give it its size with
 * [modifier]: it takes that from the first frame on.
 */
@Composable
fun InTurn(modifier: Modifier = Modifier, key: Any? = null, enabled: Boolean = true, content: @Composable () -> Unit) {
    val part = rememberTurnPart(key, enabled, ::WholeTurnPart)
    SubcomposeLayout(modifier then remember(part) { RemeasurementOf(part) }) { constraints ->
        val placeables = if (part.isShown) subcompose(Unit, content).fastMap { it.measure(constraints) } else emptyList()
        val width = constraints.constrainWidth(placeables.fastMaxOfOrNull { it.width } ?: 0)
        val height = constraints.constrainHeight(placeables.fastMaxOfOrNull { it.height } ?: 0)
        layout(width, height) { placeables.fastForEach { it.placeRelative(0, 0) } }
    }
}

/**
 * For a plain list or column on a page that opens: returns [first] on the first frame, then grows by [step] per frame
 * until [total]. While [PageTurns] runs, the old page stays on screen so the rows never pop in visibly.
 */
@Composable
fun rememberTurnCount(total: Int, first: Int, step: Int, key: Any? = null, enabled: Boolean = true): Int {
    val safeStep = step.coerceAtLeast(1)
    val part = rememberTurnPart(key, enabled && total > first) { isDone ->
        CountTurnPart(first, safeStep, isDone)
    }
    part.target(total)
    return minOf(part.shown, total)
}
