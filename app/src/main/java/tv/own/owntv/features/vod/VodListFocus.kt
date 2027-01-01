package tv.own.owntv.features.vod

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.features.groups.stepRow
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.stage.glideBy
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.theme.mpx

/** How long a move waits for its item to be loaded, in frames: about four seconds. */
private const val WAIT_FRAMES = 240

/** A focus that went this long ago did not go because of the change of the list that comes now. */
private const val LOST_MS = 400L

@OptIn(ExperimentalFoundationApi::class)
private val NoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** The grid in [content] is scrolled by [VodListFocus] and by nothing else. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScrolledByFocus(content: @Composable () -> Unit) = CompositionLocalProvider(LocalBringIntoViewSpec provides NoScroll, content = content)

/**
 * The D-pad in a grid of titles or episodes, by number and not by looking for the nearest item. A key that is held
 * down gets ahead of a paged list, and a search for the next item then finds nothing and stops. Here the target
 * keeps counting, the grid scrolls to it, and the focus follows once the item is there. Until then it stays on the
 * item it was on. A list is a grid of one column.
 */
@Stable
internal class VodListFocus(private val scope: CoroutineScope, private val count: () -> Int, private val loaded: (Int) -> Boolean) {
    private val requesters = HashMap<Int, FocusRequester>()
    private var job: Job? = null

    // Only the blocked card moves. Never change scroll position or move the focus target.
    private var rebound: Job? = null
    private var edgeIndex by mutableStateOf(-1)
    private var edgeX by mutableFloatStateOf(0f)
    private var edgeY by mutableFloatStateOf(0f)

    fun bump(item: Int, move: GridMove, left: Boolean) {
        if (glideMs <= 0 || HeldKeys.isHeld || target != null) return
        rebound?.cancel()
        edgeIndex = item
        val ms = glideMs
        rebound = scope.launch {
            glide(ms, androidx.compose.animation.core.LinearEasing) { t ->
                val travel = kotlin.math.sin(t * kotlin.math.PI).toFloat() * (1f - 0.6f * t)
                edgeX = if (move == GridMove.End) (if (left) -travel else travel) else 0f
                edgeY = if (move == GridMove.Down) travel else 0f
            }
            edgeIndex = -1
        }
    }

    fun edgeMotion(item: Int): Modifier = Modifier.drawWithContent {
        if (edgeIndex != item || index != item) drawContent()
        else {
            val distance = 14.mpx.toPx()
            translate(edgeX * distance, edgeY * distance) { this@drawWithContent.drawContent() }
        }
    }

    /** The glide to the row in focus. It goes on when the focus leaves the grid, or a row would stay cut in half. */
    private var gliding: Job? = null

    /** What the grid looks like now. The screen keeps these up to date. */
    var grid = LazyGridState()
    var columns = 1
    var room = 0

    /** How long the grid takes for one row further. 0: it jumps. */
    var glideMs = 0

    /** Makes a list that still gets its rows whole: only then is it known how far to scroll to one of them. */
    var complete: () -> Unit = {}

    /** Up on the first item goes to the last one, and the other way round: for a short column to choose from. */
    var wraps = false

    /** The D-pad focus is on an item. */
    var hasFocus by mutableStateOf(false)

    /** The item in focus, or the one that had it last. */
    var index = 0

    /** The item a move is on its way to. */
    var target: Int? = null
        private set

    fun requester(i: Int): FocusRequester = requesters.getOrPut(i) { FocusRequester() }

    fun stop() { job?.cancel(); target = null }

    /** Scrolls to item [i] and gives it the focus as soon as it is loaded. */
    fun moveTo(i: Int) {
        val last = count() - 1
        if (last < 0) return
        val wanted = i.coerceIn(0, last)
        job?.cancel()
        gliding?.cancel()
        target = wanted
        job = scope.launch {
            // One row further it glides, and the focus is on the item as soon as that comes in. A next move takes over.
            val way = if (glideMs > 0 && !HeldKeys.isHeld) wayTo(wanted) else null
            val glide = if (way != null && way != 0 && abs(way) <= 2 * pitch()) scope.launch { grid.glideBy(way.toFloat(), glideMs) } else null
            gliding = glide
            if (glide == null) show(wanted)
            for (frame in 0 until WAIT_FRAMES) {
                if (loaded(wanted) && runCatching { requester(wanted).requestFocus() }.getOrDefault(false)) break
                withFrameNanos { }
                if (wanted >= count()) break
                if (glide?.isActive != true && !isShown(wanted)) show(wanted)
            }
            target = null
        }
    }

    private fun isShown(i: Int) = grid.layoutInfo.visibleItemsInfo.any { it.index == i }

    /** From one row to the next. */
    private fun pitch(): Int = grid.layoutInfo.let { info -> (info.visibleItemsInfo.firstOrNull()?.size?.height ?: 0) + info.mainAxisItemSpacing }

    /** How far to scroll to have item [i] in sight. Null when nothing is laid out yet. */
    private fun wayTo(i: Int): Int? {
        // Not scrolled, so the first row is in sight, also while the list is still too low for the room around it.
        if (i < columns && grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) return 0
        complete()
        val info = grid.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return null
        val top = info.visibleItemsInfo.firstOrNull { it.index == i }?.offset?.y
            ?: (first.offset.y + (i / columns - first.index / columns) * pitch())
        return scrollToShow(top, first.size.height, room, info.viewportStartOffset, info.viewportEndOffset)
    }

    /** Scrolls just far enough to have item [i] in sight. */
    suspend fun show(i: Int) {
        val distance = wayTo(i) ?: return grid.scrollToItem(i)
        val info = grid.layoutInfo
        // Every row on the way would be composed, which is too much for a jump through the list.
        if (abs(distance) > 2 * (info.viewportEndOffset - info.viewportStartOffset)) grid.scrollToItem(i)
        else if (distance != 0) grid.scrollBy(distance.toFloat())
    }
}

/**
 * An item can leave the list while it has the focus: hidden, taken out of the history, gone from the playlist.
 * [onLost] then gives the focus to the one that took its place. [content] is the list as it is now, [empty] that
 * it has no items. [elsewhere] says that the focus is where it should be: in a window, or in another part of the
 * screen. Nothing is done when the focus left the grid without a change of the list, because then the user, or
 * the app around the screen, moved it.
 */
@Composable
internal fun VodListFocus.KeepInList(content: () -> Any, empty: Boolean, covered: Boolean, elsewhere: () -> Boolean, onLost: () -> Unit) {
    var here by remember { mutableStateOf(false) }
    // An empty list takes the grid away, and the grid cannot say any more that it lost the focus.
    LaunchedEffect(empty) { if (empty) hasFocus = false }
    LaunchedEffect(hasFocus, covered) {
        if (hasFocus) here = true
        else if (!covered) { delay(LOST_MS); here = false }
    }
    val latestContent by rememberUpdatedState(content)
    val latestCovered by rememberUpdatedState(covered)
    val latestElsewhere by rememberUpdatedState(elsewhere)
    val latestOnLost by rememberUpdatedState(onLost)
    LaunchedEffect(this) {
        // By identity: comparing two lists of a whole playlist costs too much.
        snapshotFlow { System.identityHashCode(latestContent()) }.drop(1).collect {
            withFrameNanos { }
            withFrameNanos { }
            if (here && !hasFocus && target == null && !latestCovered && !latestElsewhere()) latestOnLost()
        }
    }
}

/** Puts item [index] of a grid under [focus]: its place, its keys, and [onFocused] when it gets the focus. */
@Composable
internal fun Modifier.gridItem(
    focus: VodListFocus,
    index: Int,
    count: Int,
    onFocused: () -> Unit,
    /**
     * The first row is left upwards, or the first column to the start. False leaves the key to whoever is around
     * the grid, such as the menu. A held key does not leave the grid.
     */
    onLeave: (GridMove) -> Boolean,
    onMenu: () -> Unit = {},
    onInfo: () -> Unit = {},
    /** The arrow to the end on the last item of a row. */
    onEnd: (() -> Unit)? = null,
): Modifier {
    val direction = LocalLayoutDirection.current
    val atEdge = index + focus.columns >= count || index % focus.columns == focus.columns - 1
    return then(if (atEdge) focus.edgeMotion(index) else Modifier)
        .focusRequester(focus.requester(index))
        .onFocusChanged { if (it.isFocused) { focus.index = index; onFocused() } }
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val again = e.nativeKeyEvent.repeatCount > 0
            val move = when (e.key) {
                Key.DirectionUp -> GridMove.Up
                Key.DirectionDown -> GridMove.Down
                Key.Menu -> { if (!again) onMenu(); return@onPreviewKeyEvent true }
                Key.Info -> { if (!again) onInfo(); return@onPreviewKeyEvent true }
                else -> when (e.key.horizontalDirection(direction)) {
                    HorizontalDirection.START -> GridMove.Start
                    HorizontalDirection.END -> GridMove.End
                    null -> return@onPreviewKeyEvent false
                }
            }
            val from = focus.target ?: index
            val vertical = move == GridMove.Up || move == GridMove.Down
            val to = if (focus.wraps && vertical) stepRow(from, count, down = move == GridMove.Down, held = again)
            else gridStep(from, focus.columns, count, move)
            when {
                to == null -> { if (again) return@onPreviewKeyEvent true; focus.stop(); return@onPreviewKeyEvent onLeave(move) }
                to != from -> focus.moveTo(to)
                move == GridMove.End && !again && onEnd != null -> onEnd()
                !again && from == index && (move == GridMove.End || move == GridMove.Down) ->
                    focus.bump(index, move, e.key == Key.DirectionLeft)
            }
            true
        }
}
