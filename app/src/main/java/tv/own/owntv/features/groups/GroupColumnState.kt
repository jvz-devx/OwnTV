package tv.own.owntv.features.groups

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.ui.components.HeldKeys
import tv.own.owntv.ui.components.chNavPaging
import tv.own.owntv.ui.stage.glideBy

/**
 * What is open and closed in the group column, per kind of list, for as long as the app runs. Live TV, the
 * guide and Home show the same groups, so they share it, and it is still there after the player closes.
 */
private val foldsHeld = mutableStateMapOf<MediaType, GroupFolds>()
private var foldsProfile: Long? = null

/** Says whose groups are on screen. Another profile starts with its own list folded as it comes. */
internal fun keepGroupFoldsFor(profileId: Long) {
    if (foldsProfile != null && foldsProfile != profileId) foldsHeld.clear()
    foldsProfile = profileId
}

/** The state of a [GroupColumn]. [type] says which list it is: LIVE for Live TV, the guide and Home, MOVIE or SERIES. */
@Composable
internal fun rememberGroupColumnState(type: MediaType): GroupColumnState = remember(type) { GroupColumnState(type) }

/**
 * Where a [GroupColumn] is, for the screen around it. The column holds the D-pad focus as one element and
 * draws it on a row itself. So the focus cannot get lost when the list loads, changes or gets shorter.
 */
@Stable
internal class GroupColumnState(val type: MediaType) {
    /** The D-pad focus is in the column. */
    var hasFocus by mutableStateOf(false)
        private set

    internal val listState = LazyListState()
    internal val requester = FocusRequester()
    internal val searchField = FocusRequester()

    /** The row with the focus, or the one that gets it when the user comes back. */
    internal var row by mutableStateOf<GroupColumnRow?>(null)
        private set

    /** A menu or page opened from a row is up: the focus comes back to that row, not to the open one. */
    internal var held by mutableStateOf(false)
        private set
    internal var searching by mutableStateOf(false)
    internal var choosingLanguages by mutableStateOf(false)

    internal var folds: GroupFolds
        get() = foldsHeld[type] ?: GroupFolds()
        set(value) { foldsHeld[type] = value }

    /** The parts that are open only because the open group is in them. */
    private var revealed: Map<GroupSection, Boolean> = emptyMap()

    internal var rows: List<GroupColumnRow> = emptyList()
        private set
    internal var index = 0
        private set
    private var geometry = GroupColumnGeometry(emptyList(), 1, 0)
    private var viewport = 0
    private var openKey: LiveKey? = null
    private var openRow: Int? = null
    private var justOpened: String? = null
    private var pendingScroll: Int? = null

    /** Where and how long the list glides for one row. The column keeps these up to date; without them it jumps. */
    internal var scope: CoroutineScope? = null
    internal var glideMs = 0
    private var gliding: Job? = null

    /** The scroll it is gliding to. The next press goes on from there and not from halfway. */
    private var glidesTo: Int? = null

    /** Moves the focus to the column, on the open row. False when the column is not on screen. */
    fun focus(): Boolean {
        held = false
        return requestFocus()
    }

    /**
     * Call this when the menu, move list or PIN prompt that was opened from a row is gone. The focus is then
     * on that row, or on the one that took its place.
     */
    fun release() {
        requestFocus()
        held = false
    }

    // The search field takes over when the list found nothing. It is asked whatever [searching] says: a search
    // from before the player opened is still in the field, while this state is new.
    private fun requestFocus(): Boolean =
        runCatching { requester.requestFocus() }.getOrDefault(false) || runCatching { searchField.requestFocus() }.getOrDefault(false)

    internal fun hold() { held = true }

    internal fun onFocusChanged(focused: Boolean) {
        if (focused && !hasFocus && !held) moveTo(openRow ?: 0)
        hasFocus = focused
    }

    /**
     * Waits for the list of the group that has the focus: right after a page opened it is not there yet. True when the
     * focus is then still on the same row, false when the user went somewhere else.
     */
    internal suspend fun awaitList(isLoaded: () -> Boolean): Boolean {
        val from = row?.id
        fun isHere() = hasFocus && row?.id == from
        snapshotFlow { isLoaded() || !isHere() }.first { it }
        return isHere()
    }

    /** True when the row changed; false at an end of the list. */
    internal fun step(down: Boolean, held: Boolean): Boolean {
        val next = stepRow(index, rows.size, down, held)
        if (next == index) return false
        moveTo(next)
        return true
    }

    internal fun moveTo(i: Int) {
        index = i.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        row = rows.getOrNull(index)
        val now = glidesTo ?: scroll()
        val to = geometry.scrollFor(index, now, viewport)
        if (to != now) glideOrJumpTo(to)
    }

    private fun glideOrJumpTo(y: Int) {
        val distance = y - scroll()
        val scope = scope
        if (scope == null || glideMs == 0 || HeldKeys.isHeld || abs(distance) > 2 * geometry.row) return scrollTo(y)
        gliding?.cancel()
        glidesTo = y
        gliding = scope.launch {
            // The row that gets the focus says where it was before the list moves.
            try {
                withFrameNanos { }
                listState.glideBy(distance.toFloat(), glideMs)
            } finally {
                if (glidesTo == y) glidesTo = null
            }
        }
    }

    /**
     * The folds to draw: those of the user, and open what hides the open group. A language the viewer does not watch
     * that opened for that closes again by itself, once another group is open and on the next screen.
     */
    internal fun foldsShowing(openKey: LiveKey?, groups: ColumnGroups): GroupFolds {
        if (openKey?.let(groups::partOf)?.section !is GroupSection.OtherLanguage) revealed = emptyMap()
        val shown = folds.copy(open = revealed + folds.open).showing(openKey, groups)
        revealed = shown.open - folds.open.keys
        return shown
    }

    internal fun toggle(heading: GroupColumnRow.Heading) {
        folds = folds.with(heading.section, open = !heading.open)
        if (!heading.open) justOpened = heading.id
    }

    /** Takes over a new list or a new open row, and works out where the focus and the scroll then are. */
    internal fun update(rows: List<GroupColumnRow>, geometry: GroupColumnGeometry, viewport: Int, openKey: LiveKey?, openRow: Int?) =
        // Called while composing: reading the scroll here must not draw the column again at every step.
        Snapshot.withoutReadObservation { takeOver(rows, geometry, viewport, openKey, openRow) }

    private fun takeOver(rows: List<GroupColumnRow>, geometry: GroupColumnGeometry, viewport: Int, openKey: LiveKey?, openRow: Int?) {
        if (rows === this.rows && geometry === this.geometry && viewport == this.viewport && openKey == this.openKey && openRow == this.openRow) return
        val before = this.rows
        val scroll = scroll()
        val onScreen = this.geometry.top(index) - scroll
        val keyBefore = this.openKey
        this.rows = rows
        this.geometry = geometry
        this.viewport = viewport
        this.openKey = openKey
        this.openRow = openRow
        index = if (before.isEmpty() || !(hasFocus || held)) openRow ?: 0 else if (rows === before) index else rowAfterChange(before, index, rows)
        // The app opened another list (a remembered one, once it is loaded): the focus goes along when it was on
        // the open row. It does not when the user is somewhere else.
        val onOpenRow = (rows.getOrNull(index) as? GroupColumnRow.Group)?.group?.item?.key == keyBefore
        if (openKey != keyBefore && onOpenRow && openRow != null) index = openRow
        row = rows.getOrNull(index)
        val kept = if (before.isEmpty()) 0 else geometry.top(index) - onScreen
        val to = if (row != null && row?.id == justOpened) geometry.scrollToShowPart(index, kept, viewport) else geometry.scrollFor(index, kept, viewport)
        justOpened = null
        pendingScroll = to
    }

    /** Applied after the new rows are in the list, before they are laid out. */
    internal fun applyScroll() {
        pendingScroll?.let(::scrollTo)
        pendingScroll = null
    }

    internal fun scroll(): Int = geometry.scrollOf(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)

    private fun scrollTo(y: Int) {
        gliding?.cancel()
        glidesTo = null
        val (item, offset) = geometry.itemAt(y)
        listState.requestScrollToItem(item, offset)
    }
}

/**
 * Pages through the column with CH+ and CH−, as the settings say. Put it on the column's modifier. It is the same
 * modifier until a setting changes: with another one each time, the column was drawn again whenever its screen was.
 */
@Composable
internal fun Modifier.groupColumnPaging(state: GroupColumnState, enabled: Boolean, upSkip: Int, downSkip: Int): Modifier = then(
    remember(state, enabled, upSkip, downSkip) {
        Modifier.chNavPaging(
            enabled = enabled,
            upSkip = upSkip,
            downSkip = downSkip,
            isFocused = { state.hasFocus },
            lastIndex = { state.rows.lastIndex },
            currentTargetIndex = { state.index },
            onJumpToIndex = state::moveTo,
        )
    },
)