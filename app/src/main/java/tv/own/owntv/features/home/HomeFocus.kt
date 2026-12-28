package tv.own.owntv.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import kotlin.math.roundToInt

/** One section of Home: where its row is scrolled to and how to focus each of its items. */
@Stable
internal class HomeLine {
    val list = LazyListState()
    private val requesters = HashMap<String, FocusRequester>()

    /** The item the D-pad was on last. It is on screen, because the row stays where it was. */
    var last by mutableIntStateOf(0)

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }
}

/**
 * The D-pad focus in the main part of Home. Up and Down are worked out here from the shapes of the sections
 * instead of by a search over the screen: a section that is not drawn yet can then be reached too, and the
 * page always stops at a heading. Left and Right inside a row are left to the row.
 *
 * [spot] is where the focus is or was. It outlives a reload, so the focus is never lost when a row changes.
 * [unit] is one design pixel in screen pixels.
 */
@Stable
internal class HomeFocus(private val scope: CoroutineScope, private val unit: Float, spot: HomeSpot?, private val onSpot: (HomeSpot) -> Unit) {
    val list = LazyListState()
    var inContent by mutableStateOf(false)
    var spot by mutableStateOf(spot)
        private set
    var shapes: List<HomeShape> = emptyList()
        private set

    private val lines = HashMap<String, HomeLine>()
    private val heights = HashMap<String, Int>()
    private var top = 0
    private var moving: Job? = null

    fun line(section: String): HomeLine = lines.getOrPut(section) { HomeLine() }

    /** Takes over the sections as they are now. Called before they are laid out. */
    fun update(new: List<HomeShape>) {
        val old = shapes
        if (new == old) return
        shapes = new
        // A list keeps its scroll on the item it showed first. When something new comes before that item, a
        // row that was at its start would hide it, so it goes back to the start.
        new.forEach { shape ->
            val line = line(shape.id)
            val before = old.firstOrNull { it.id == shape.id } ?: return@forEach
            line.last = line.last.coerceIn(0, shape.keys.lastIndex.coerceAtLeast(0))
            if (before.keys.firstOrNull() != shape.keys.firstOrNull() && line.list.atStart) line.list.requestScrollToItem(0)
        }
        val wasTop = old.getOrNull(top)?.id
        val sameTop = new.indexOfFirst { it.id == wasTop }
        top = when {
            !inContent && list.atStart -> 0
            sameTop >= 0 -> sameTop
            else -> top.coerceIn(0, new.lastIndex.coerceAtLeast(0))
        }
        if (new.firstOrNull()?.id != old.firstOrNull()?.id && top == 0) list.requestScrollToItem(0)
    }

    /** Puts the focus where it was, or on the nearest thing to it. False when there is nothing to focus. */
    fun enter(): Boolean {
        val (section, index) = locate(shapes, spot) ?: return false
        go(section, index)
        return true
    }

    /** The keys of the main part. [onStart] is Left on the first item of a row. */
    fun onKey(event: KeyEvent, direction: LayoutDirection, onStart: () -> Unit): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val (section, index) = locate(shapes, spot) ?: return false
        val shape = shapes[section]
        val again = event.nativeKeyEvent.repeatCount > 0
        return when (event.key) {
            Key.DirectionUp, Key.DirectionDown -> {
                val down = event.key == Key.DirectionDown
                when (val step = homeStep(shapes, section, index, down)) {
                    is HomeStep.Inside -> go(section, step.index)
                    is HomeStep.Section -> {
                        val to = shapes[step.section]
                        go(step.section, landing(to, shape.middle(index, scrollOf(shape)), down, scrollOf(to)))
                    }
                    // From the first row the focus goes on to the pills at the top, but only on a fresh press:
                    // holding Up to get to the top of the page should stop there.
                    HomeStep.Edge -> return down || again
                }
                true
            }
            else -> when (event.key.horizontalDirection(direction)) {
                HorizontalDirection.START -> {
                    val first = if (shape.columns > 0) index % shape.columns == 0 else index == 0
                    if (first && !again) onStart()
                    first
                }
                HorizontalDirection.END -> index == shape.keys.lastIndex || (shape.columns > 0 && index % shape.columns == shape.columns - 1)
                null -> false
            }
        }
    }

    fun onFocused(section: String, key: String) {
        val place = shapes.indexOfFirst { it.id == section }
        val index = shapes.getOrNull(place)?.keys?.indexOf(key) ?: return
        if (index >= 0) keep(place, index)
    }

    private fun keep(place: Int, index: Int) {
        val shape = shapes[place]
        line(shape.id).last = index
        val now = HomeSpot(shape.id, place, shape.keys[index], index)
        spot = now
        onSpot(now)
    }

    private fun go(section: Int, index: Int) {
        val shape = shapes[section]
        // Kept at once, so a held key goes on from here and not from the item that still has the focus.
        keep(section, index)
        val visible = list.layoutInfo.visibleItemsInfo
        visible.forEach { heights[it.key as String] = it.size }
        val room = list.layoutInfo.viewportSize.height + (SLACK * unit).roundToInt()
        val to = snapTop(top, section, room) { i -> shapes[i].let { heights[it.id] ?: (it.height * unit).roundToInt() } }
        top = to
        moving?.cancel()
        moving = scope.launch {
            val drawn = visible.any { it.key == shape.id }
            if (!drawn) list.scrollToItem(to)
            val row = line(shape.id)
            if (shape.columns == 0 && row.list.layoutInfo.visibleItemsInfo.none { it.index == index }) row.list.requestScrollToItem(index)
            val requester = row.requester(shape.keys[index])
            for (attempt in 1..FRAMES_TO_WAIT) {
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) break
                withFrameNanos { }
            }
            if (drawn) list.animateScrollToItem(to)
        }
    }

    /** How far a row is scrolled, in design pixels. */
    private fun scrollOf(shape: HomeShape): Float {
        if (shape.columns > 0) return 0f
        val list = line(shape.id).list
        return list.firstVisibleItemIndex * (shape.width + shape.gap) + list.firstVisibleItemScrollOffset / unit
    }

    private val LazyListState.atStart: Boolean get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

    companion object {
        /** Free space after the last section, in design pixels, so the last headings can go to the top too. */
        const val AFTER_LAST = 640f

        /** A section may run this much under the edge before the page moves on: its own bottom margin. */
        private const val SLACK = 16f

        /** A row that comes on screen has its items a frame or two later. */
        private const val FRAMES_TO_WAIT = 20
    }
}

/** An item of Home: it can be focused from anywhere and says when it is. */
@Composable
internal fun Modifier.homeItem(focus: HomeFocus, section: String, key: String): Modifier =
    focusRequester(focus.line(section).requester(key)).onFocusChanged { if (it.hasFocus) focus.onFocused(section, key) }

/** The page scrolls itself ([HomeFocus]), so the focused item must not scroll it too. */
@OptIn(ExperimentalFoundationApi::class)
internal object StillPage : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Keeps the focused item of a row between [lead] and [trail] from the ends, moving the row as little as it can. */
@OptIn(ExperimentalFoundationApi::class)
internal class RowScroll(private val lead: Float, private val trail: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < lead -> offset - lead
        offset + size > containerSize - trail -> offset + size - (containerSize - trail)
        else -> 0f
    }
}

/** Reports a control to its page when it takes the focus. Only the old Live sports row (LiveSportsRow) uses it. */
@Composable
internal fun Modifier.tracked(requester: FocusRequester? = null, track: (FocusRequester) -> Unit): Modifier {
    val own = remember { FocusRequester() }
    return (if (requester == null) focusRequester(own) else this)
        .onFocusChanged { if (it.hasFocus) track(requester ?: own) }
}
