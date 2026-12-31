package tv.own.owntv.features.more

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.own.owntv.core.model.MediaType

/** How long a row that was scrolled to may take to be there, in frames: about half a second. */
private const val REVEAL_FRAMES = 30

/**
 * Where the user was in the Library: the open page, and the place in its two lists. The view model keeps it,
 * because the shell takes the whole screen away while the player is fullscreen.
 */
class LibraryPlace {
    var page by mutableStateOf(LibraryPage.FAVORITES)
    val favorites = ListPlace<Pair<MediaType, Long>>()
    val history = ListPlace<String>()

    /** Marks explicit user navigation so a pending post-player restore does not steal focus later. */
    fun cancelPendingEnter() {
        favorites.cancelPendingEnter()
        history.cancelPendingEnter()
    }
}

/** The open tab of a list (null shows everything), the row that last had the focus, and how far it was scrolled. */
class ListPlace<K> {
    var tab by mutableStateOf<MediaType?>(null)
        private set
    var row: K? = null
    var firstItem = 0
    var firstItemOffset = 0
    internal var navigationEpoch = 0
        private set

    fun cancelPendingEnter() {
        navigationEpoch++
    }

    /** Another tab starts at its top. */
    fun open(tab: MediaType?) {
        this.tab = tab
        row = null
        firstItem = 0
        firstItemOffset = 0
        navigationEpoch++
    }
}

/** The scroll of the open tab, starting where [place] says and written back to it when the page goes. */
@Composable
fun <K> rememberListState(place: ListPlace<K>): LazyListState {
    val state = remember(place, place.tab) { LazyListState(place.firstItem, place.firstItemOffset) }
    val tab = place.tab
    DisposableEffect(state) {
        onDispose {
            // A tab that was closed for another one has no place to keep.
            if (place.tab == tab) {
                place.firstItem = state.firstVisibleItemIndex
                place.firstItemOffset = state.firstVisibleItemScrollOffset
            }
        }
    }
    return state
}

/**
 * The focus of a list's rows by key. Remembers in [place] the row that had it last, so entering the list again
 * lands there. When that row is gone from the list, it lands on the first one that is on screen.
 */
class RowFocus<K>(private val place: ListPlace<K>, private val list: LazyListState?, private val scope: CoroutineScope) {
    private val targets = HashMap<K, FocusRequester>()
    private val cells = HashMap<K, FocusRequester>()
    // Kept per key next to the requesters so visible rows receive the same Modifier and can skip.
    private val rowModifiers = HashMap<K, Modifier>()
    private val cellModifiers = HashMap<K, Modifier>()
    private var itemOf: (K) -> Int = { -1 }

    internal val cachedKeyCount: Int get() = rowModifiers.size

    /** Drops focus requesters and cached modifiers for keys no longer in [activeKeys]. */
    internal fun prune(activeKeys: Set<K>) {
        targets.keys.retainAll(activeKeys)
        cells.keys.retainAll(activeKeys)
        rowModifiers.keys.retainAll(activeKeys)
        cellModifiers.keys.retainAll(activeKeys)
    }

    /** The rows as [Follow] saw them last. */
    private var listed: List<K> = emptyList()

    /** Set when [enter] ran before the current scope's first list arrived, so [Follow] restores the saved row once loaded. */
    private var pendingEnter = false
    private var pendingEnterEpoch = 0
    private var pendingOtherwise: (() -> Boolean)? = null

    internal val hasPendingEnter: Boolean
        get() = pendingEnter && pendingEnterEpoch == place.navigationEpoch

    /** The row the focus is on, or beside which it is on the cell. Null while the focus is somewhere else. */
    var focused by mutableStateOf<K?>(null)
        private set

    /** The focus is on the cell at the end of [focused]. */
    var onCell by mutableStateOf(false)
        private set

    private fun of(key: K): FocusRequester = targets.getOrPut(key) { FocusRequester() }

    private fun cellOf(key: K): FocusRequester = cells.getOrPut(key) { FocusRequester() }

    fun modifier(key: K): Modifier = rowModifiers.getOrPut(key) {
        Modifier.focusRequester(of(key)).onFocusChanged { moved(key, cell = false, here = it.hasFocus) }
    }

    fun cellModifier(key: K): Modifier = cellModifiers.getOrPut(key) {
        Modifier.focusRequester(cellOf(key)).onFocusChanged { moved(key, cell = true, here = it.hasFocus) }
    }

    private fun moved(key: K, cell: Boolean, here: Boolean) {
        if (here) {
            pendingEnter = false
            pendingOtherwise = null
            place.row = key
            focused = key
            onCell = cell
        } else if (focused == key && onCell == cell) focused = null
    }

    /** The focus is on something else of the page. A row that was removed does not say itself that it lost it. */
    fun left() {
        focused = null
        pendingEnter = false
        pendingOtherwise = null
    }

    fun request(key: K, cell: Boolean = false): Boolean =
        runCatching { (if (cell) cellOf(key) else of(key)).requestFocus() }.getOrDefault(false)

    /** Focuses the row [key], or the [cell] at its end. A row outside the window of the list is not drawn, so the list scrolls to it first. */
    suspend fun reveal(key: K, cell: Boolean = false): Boolean {
        if (request(key, cell)) return true
        if (list == null) return false
        repeat(REVEAL_FRAMES) {
            // Looked up every time: the list can be read again meanwhile, with the row at another place.
            val item = itemOf(key)
            if (item < 0) return false
            if (list.layoutInfo.visibleItemsInfo.none { it.index == item }) list.scrollToItem(item)
            withFrameNanos { }
            if (request(key, cell)) return true
        }
        return false
    }

    /**
     * Into the list: to the row that had the focus last, else the first one on screen, else [otherwise]. True also
     * when the row still has to be scrolled to, or when [loaded] is false and the request stays pending until the
     * current scope's first list arrives.
     */
    fun enter(keys: List<K>, loaded: Boolean = true, otherwise: () -> Boolean = { false }): Boolean {
        if (!loaded) {
            pendingEnter = true
            pendingEnterEpoch = place.navigationEpoch
            pendingOtherwise = otherwise
            return true
        }
        pendingEnter = false
        pendingOtherwise = null
        val kept = place.row?.takeIf { it in keys }
        if (kept != null) {
            if (request(kept)) return true
            if (list != null) {
                scope.launch { if (!reveal(kept) && !keys.any(::request)) otherwise() }
                return true
            }
        }
        return keys.any(::request) || otherwise()
    }

    /** Resolves a pending [enter] once [loaded] becomes true, unless the viewer already navigated away. */
    internal fun consumePendingEnter(keys: List<K>, loaded: Boolean, fallback: () -> Boolean): Boolean {
        if (!loaded || !pendingEnter) return false
        val valid = pendingEnterEpoch == place.navigationEpoch && focused == null
        val otherwise = pendingOtherwise ?: fallback
        pendingEnter = false
        pendingOtherwise = null
        if (!valid) return false
        enter(keys, loaded = true, otherwise = otherwise)
        return true
    }

    /**
     * What the list shows now: [keys], each in the item that [itemOf] gives. The focus goes along with a row that
     * gets another place, such as a film that was just moved or watched. When the row in focus is gone, the one that
     * came after it gets the focus, and [otherwise] when nothing is left.
     */
    @Composable
    fun Follow(keys: List<K>, loaded: Boolean = true, otherwise: () -> Boolean, itemOf: (K) -> Int) {
        SideEffect { this.itemOf = itemOf }
        // Read while the new list is being drawn. A poster that goes to another line is made again there, and the
        // focus is lost before an effect could still see where it was.
        val held = remember(keys, loaded) { Snapshot.withoutReadObservation { focused?.let { it to onCell } } }
        LaunchedEffect(keys, loaded) {
            if (!loaded) return@LaunchedEffect
            val before = listed
            listed = keys
            val activeKeys = keys.toHashSet()
            if (pendingEnter) {
                withFrameNanos { }
                consumePendingEnter(keys, loaded = true, fallback = otherwise)
                prune(activeKeys)
                return@LaunchedEffect
            }
            val (key, cell) = held ?: run {
                prune(activeKeys)
                return@LaunchedEffect
            }
            withFrameNanos { }
            // The user went on to another row in the meantime.
            if (focused.let { it != null && it != key }) {
                prune(activeKeys)
                return@LaunchedEffect
            }
            val target = if (key in activeKeys) key else heirOf(before, keys, key)
            if (target == null) {
                focused = null
                otherwise()
                prune(activeKeys)
                return@LaunchedEffect
            }
            // A row that is only out of sight still has the focus, so asking for it would not bring it back.
            val item = itemOf(target)
            if (list != null && item >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == item }) list.scrollToItem(item)
            // Only the row itself for sure has the heart that had the focus. Its neighbor can be a poster without one.
            if (!(cell && target == key && reveal(target, cell = true))) {
                if (!reveal(target)) otherwise()
            }
            prune(activeKeys)
        }
    }
}

/** Without a [list] only the rows on screen can be reached. */
@Composable
fun <K> rememberRowFocus(place: ListPlace<K> = remember { ListPlace() }, list: LazyListState? = null): RowFocus<K> {
    val scope = rememberCoroutineScope()
    return remember(place, list) { RowFocus(place, list, scope) }
}
