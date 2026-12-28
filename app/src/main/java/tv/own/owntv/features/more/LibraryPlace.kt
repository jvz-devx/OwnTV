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
}

/** The open tab of a list (null shows everything), the row that last had the focus, and how far it was scrolled. */
class ListPlace<K> {
    var tab by mutableStateOf<MediaType?>(null)
        private set
    var row: K? = null
    var firstItem = 0
    var firstItemOffset = 0

    /** Another tab starts at its top. */
    fun open(tab: MediaType?) {
        this.tab = tab
        row = null
        firstItem = 0
        firstItemOffset = 0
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
    private var itemOf: (K) -> Int = { -1 }

    /** The row the focus is on, or beside which it is on the cell. Null while the focus is somewhere else. */
    var focused by mutableStateOf<K?>(null)
        private set

    /** The focus is on the cell at the end of [focused]. */
    var onCell by mutableStateOf(false)
        private set

    private fun of(key: K): FocusRequester = targets.getOrPut(key) { FocusRequester() }

    fun modifier(key: K): Modifier = Modifier.focusRequester(of(key)).onFocusChanged { moved(key, cell = false, here = it.hasFocus) }

    fun cellModifier(key: K): Modifier = Modifier.onFocusChanged { moved(key, cell = true, here = it.hasFocus) }

    private fun moved(key: K, cell: Boolean, here: Boolean) {
        if (here) {
            place.row = key
            focused = key
            onCell = cell
        } else if (focused == key && onCell == cell) focused = null
    }

    /** The focus is on something else of the page. A row that was removed does not say itself that it lost it. */
    fun left() { focused = null }

    fun request(key: K): Boolean = runCatching { of(key).requestFocus() }.getOrDefault(false)

    /** Focuses the row [key]. A row outside the window of the list is not drawn, so the list scrolls to it first. */
    suspend fun reveal(key: K): Boolean {
        if (request(key)) return true
        if (list == null) return false
        repeat(REVEAL_FRAMES) {
            // Looked up every time: the list can be read again meanwhile, with the row at another place.
            val item = itemOf(key)
            if (item < 0) return false
            if (list.layoutInfo.visibleItemsInfo.none { it.index == item }) list.scrollToItem(item)
            withFrameNanos { }
            if (request(key)) return true
        }
        return false
    }

    /**
     * Into the list: to the row that had the focus last, else the first one on screen, else [otherwise]. True also
     * when the row still has to be scrolled to. The focus stays where it is until that is done.
     */
    fun enter(keys: List<K>, otherwise: () -> Boolean = { false }): Boolean {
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

    /**
     * What the list shows now: [keys], each in the item that [itemOf] gives. A row in focus that gets another
     * place, such as a film that was just watched, stays in sight.
     */
    @Composable
    fun Follow(keys: List<K>, itemOf: (K) -> Int) {
        SideEffect { this.itemOf = itemOf }
        LaunchedEffect(keys) {
            val key = focused ?: return@LaunchedEffect
            withFrameNanos { }
            val item = itemOf(key)
            if (list != null && item >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == item }) list.scrollToItem(item)
        }
    }
}

/** Without a [list] only the rows on screen can be reached. */
@Composable
fun <K> rememberRowFocus(place: ListPlace<K> = remember { ListPlace() }, list: LazyListState? = null): RowFocus<K> {
    val scope = rememberCoroutineScope()
    return remember(place, list) { RowFocus(place, list, scope) }
}
