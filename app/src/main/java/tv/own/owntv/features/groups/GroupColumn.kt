package tv.own.owntv.features.groups

import android.content.res.Resources
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import tv.own.owntv.features.live.FavoriteFlight
import tv.own.owntv.features.live.HeartAnchor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.drawStageGlyph
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.stage.LocalFocusTrail
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.ROW_GLIDE_MS
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.focusTrail
import tv.own.owntv.ui.stage.fromStart
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.stage.line
import tv.own.owntv.ui.stage.middle
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.rememberFocusTrail
import tv.own.owntv.ui.stage.rememberKeptMeasurer
import tv.own.owntv.ui.stage.shownColor
import tv.own.owntv.ui.stage.spokenAs
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** How long the focus rests on a group before it opens, so walking past a group does not load it. */
private const val REST_MS = 250L

/** The rows are this high, and this far apart from top to top. A main heading has the gap above it. */
private val RowHeight = 52.mpx
private val RowPitch = 54.mpx
private val HeadingGap = 12.mpx

/**
 * What the name and the count of a heading have together: the column without the margins of the row and its
 * content, the chevron and the space around the count, and a little to spare for rounding.
 */
private val HeadingRoom = StageFrame.Column - (12 * 2 + 14 + 16 + 28 + 12 + 10 + 4).mpx

/** The room at the bottom of the screen, below the list. */
private val ListBottom = 40.mpx

/** The column does all scrolling itself ([GroupColumnGeometry]). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val NoScroll = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * The group column beside the menu, the same in Live TV, the guide, Movies, Series and Home.
 *
 * From top to bottom: Favorites, the favourite groups, the app's other lists, a heading for each language the
 * user watches with its first groups and "Show 5 more", their own categories, the groups that name no
 * language, and one heading for all other languages that is always in sight at the bottom.
 *
 * What the keys do:
 * - Up and Down move over the rows and go round at both ends. Resting on a group opens it ([onOpen]).
 * - OK on a group opens it at once and goes to its content ([onEnter]). Right does the same, and on a row that
 *   is no group it goes to the content of the group that is open.
 * - Hold OK or Menu on a group asks for its menu ([onMenu]). On a language it opens the question which languages
 *   come first.
 * - Left is not handled here, so the shell takes the focus to the menu.
 *
 * What the screen does:
 * - Keep a [state] with [rememberGroupColumnState] and place the column at the start of the screen.
 * - [onOpen]: show that group. Keep the old content until the new one is there. The focus stays in the column.
 * - [onEnter]: show that group if it is not open yet, and move the focus into its content once that is there.
 *   A sealed group ([LiveRailItem.sealed]) asks for the PIN first.
 * - [GroupColumnState.focus] on Back and Left from the content.
 * - [GroupColumnState.release] once the group's menu, its move list or a PIN prompt is closed.
 *
 * [groups] is the list as the view models build it. Pass the same instance as long as nothing changed: the
 * parts and names are worked out once per instance. [openKey] is the list whose content is on screen, null
 * where the column opens none (Home).
 */
@Composable
internal fun GroupColumn(
    title: String,
    groups: List<LiveRailItem>,
    openKey: LiveKey?,
    counts: Map<LiveKey, Int>,
    state: GroupColumnState,
    onEnter: (LiveRailItem) -> Unit,
    modifier: Modifier = Modifier,
    /** Null where resting on a group opens nothing (Home). */
    onOpen: ((LiveRailItem) -> Unit)? = null,
    /** Called for the playlist's groups and the user's own categories only. */
    onMenu: ((LiveRailItem) -> Unit)? = null,
    /** What Right does instead of [onEnter] where the content does not belong to a group (Home). */
    onRight: (() -> Unit)? = null,
    /** With more than one playlist: the mark of each, for a dot in its colour behind the count. */
    marks: Map<Long, PlaylistMark> = emptyMap(),
    /** The search for a group, kept by the screen's view model. Without [onQueryChange] there is no search row. */
    query: String = "",
    onQueryChange: ((String) -> Unit)? = null,
    favoriteFlight: FavoriteFlight? = null,
) {
    val parts = remember(groups) { ColumnGroups(groups) }
    val resources = LocalResources.current
    val locale = Locale.current.platformLocale
    val text = remember(resources, locale, parts, state.type) { GroupColumnText(resources, locale, state.type, parts) }
    val folds = state.folds.let { held -> remember(state, held, parts, openKey) { state.foldsShowing(openKey, parts) } }
    SideEffect { if (state.folds.all != folds.all) state.folds = state.folds.copy(all = folds.all) }
    val searching = onQueryChange != null && (state.searching || query.isNotEmpty())
    val search = if (searching) query.trim() else ""
    val rows = remember(parts, folds, search, onQueryChange != null) {
        if (search.isEmpty()) groupColumnRows(parts, folds, offerSearch = onQueryChange != null)
        else groupSearchRows(parts, search, text::listName)
    }
    val openRow = remember(rows, openKey) { openRowOf(rows, openKey, parts) }
    val scope = rememberCoroutineScope()

    val latestOpen by rememberUpdatedState(openKey)
    val latestOnOpen by rememberUpdatedState(onOpen)
    LaunchedEffect(state) {
        snapshotFlow { state.row.takeIf { state.hasFocus && !state.held } }.collectLatest { row ->
            val item = (row as? GroupColumnRow.Group)?.group?.item ?: return@collectLatest
            delay(REST_MS)
            if (item.key != latestOpen) latestOnOpen?.invoke(item)
        }
    }

    val openItem = { groups.firstOrNull { it.key == openKey } }
    val right: (GroupColumnRow?) -> Unit = { row ->
        if (onRight != null) onRight()
        else ((row as? GroupColumnRow.Group)?.group?.item ?: openItem())?.let { item ->
            if (item.sealed) state.hold()
            onEnter(item)
        }
    }
    val press: (GroupColumnRow) -> Unit = { row ->
        when (row) {
            is GroupColumnRow.Group -> {
                // A PIN prompt may come first. The focus then returns to this row.
                if (row.group.item.sealed) state.hold()
                onEnter(row.group.item)
            }
            is GroupColumnRow.Heading -> state.toggle(row)
            is GroupColumnRow.More -> state.folds = state.folds.withAll(row.section)
            GroupColumnRow.Search -> state.searching = true
            GroupColumnRow.Languages -> { state.hold(); state.choosingLanguages = true }
        }
    }
    /** What holding OK does on [row], or null when it is as good as a press. */
    fun holdOn(row: GroupColumnRow): (() -> Unit)? = when {
        row is GroupColumnRow.Group && row.group.isGroup && onMenu != null -> { { state.hold(); onMenu(row.group.item) } }
        row is GroupColumnRow.Heading && row.section.isLanguage -> { { state.hold(); state.choosingLanguages = true } }
        else -> null
    }

    StageColumn(title, modifier) {
        Column(Modifier.fillMaxSize().padding(bottom = ListBottom)) {
            if (searching) GroupSearchField(state, query, onQueryChange, rows.isEmpty(), onEnd = { right(null) })
            val trail = rememberFocusTrail { state.listState.isScrollInProgress }
            state.scope = scope
            state.glideMs = pageMotionMs(ROW_GLIDE_MS)
            CompositionLocalProvider(LocalFocusTrail provides trail) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).focusTrail(trail)) {
                val density = LocalDensity.current
                val geometry = remember(rows, density) {
                    with(density) { GroupColumnGeometry(rows, RowPitch.roundToPx(), HeadingGap.roundToPx()) }
                }
                val viewport = constraints.maxHeight
                // Here and not in an effect: the rows below must be drawn with the focus already in its new place.
                state.update(rows, geometry, viewport, openKey, openRow)
                SideEffect { state.applyScroll() }
                val line: @Composable (Int, Boolean) -> Unit = { i, gap ->
                    val row = rows[i]
                    // Asked again at the press: what [holdOn] gives is new each time, and handed to the row it would
                    // draw every row again when another group opens or one of them is counted.
                    val canHold = holdOn(row) != null
                    GroupColumnLine(
                        row = row,
                        flight = favoriteFlight?.takeIf { (row as? GroupColumnRow.Group)?.group?.item?.key == LiveKey.Favorites },
                        text = text,
                        state = state,
                        open = i == openRow,
                        gap = gap,
                        count = (row as? GroupColumnRow.Group)?.group?.item?.takeUnless { it.sealed }?.let { counts[it.key] },
                        mark = (row as? GroupColumnRow.Group)?.group?.item?.sourceId?.let(marks::get),
                        onClick = { state.hold(); state.moveTo(i); state.release(); press(row) },
                        onLongClick = if (canHold) { { state.moveTo(i); holdOn(row)?.invoke() } } else null,
                    )
                }
                @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                CompositionLocalProvider(LocalBringIntoViewSpec provides NoScroll) {
                    LazyColumn(
                        state = state.listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                // The rows are no focus stops of their own, so a screen reader hears them from here.
                                contentDescription = state.row?.let(text::title).orEmpty()
                                liveRegion = LiveRegionMode.Polite
                            }
                            .groupColumnKeys(
                                state = state,
                                press = press,
                                holdOn = ::holdOn,
                                onRight = { right(state.row) },
                                // The first result goes up to the field, and a search has no other end to go round to.
                                onTop = if (searching) { { runCatching { state.searchField.requestFocus() } } } else null,
                            )
                            .focusRequester(state.requester)
                            .onFocusChanged { state.onFocusChanged(it.isFocused) }
                            .focusProperties { canFocus = rows.isNotEmpty() || !searching }
                            .focusable()
                            // The column has the focus as one element, so no row of it has to wait for another.
                            .inTurns(state.listState, first = RowPitch * 4, step = RowPitch),
                    ) {
                        itemsIndexed(rows, key = { _, row -> row.id }, contentType = { _, row -> row is GroupColumnRow.Heading }) { i, _ -> line(i, geometry.gapAbove(i) > 0) }
                    }
                }
                val pinned by remember(geometry, viewport) { derivedStateOf { geometry.pinned(state.scroll(), viewport) } }
                if (pinned.isNotEmpty()) {
                    val edge = StageColors.Line
                    Column(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().background(StageColors.Panel)
                            .drawBehind { drawRect(edge, size = Size(size.width, 2.mpx.toPx())) },
                    ) {
                        pinned.forEachIndexed { place, i -> key(rows[i].id) { line(i, place == 0) } }
                    }
                }
                if (rows.isEmpty() && searching) {
                    Text(
                        stringResource(R.string.groups_search_none), style = stageText(26, 500), color = StageColors.Muted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 28.mpx, vertical = 12.mpx),
                    )
                }
            }
            }
        }
    }
    if (state.choosingLanguages) {
        GroupLanguagesPage(onDismiss = {
            state.choosingLanguages = false
            scope.launch { withFrameNanos { }; state.release() }
        })
    }
}

private val GroupSection.isLanguage: Boolean
    get() = this is GroupSection.Language || this is GroupSection.OtherLanguage || this == GroupSection.Others

/** The keys of the column, on the one element that has the focus. */
@Composable
private fun Modifier.groupColumnKeys(
    state: GroupColumnState,
    press: (GroupColumnRow) -> Unit,
    holdOn: (GroupColumnRow) -> (() -> Unit)?,
    onRight: () -> Unit,
    onTop: (() -> Unit)?,
): Modifier {
    val scope = rememberCoroutineScope()
    val direction = LocalLayoutDirection.current
    val holdMs = LocalViewConfiguration.current.longPressTimeoutMillis
    // OK went down here and is not used up yet by holding it.
    var pressed by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(state.hasFocus) { if (!state.hasFocus) { pressed = false; holding?.cancel() } }
    return onKeyEvent { e ->
        val down = e.type == KeyEventType.KeyDown
        val again = e.nativeKeyEvent.repeatCount > 0
        // Keys come here again, so whatever was opened from the row is gone.
        if (down && !again && state.held) state.release()
        when (e.key) {
            Key.DirectionUp -> {
                if (down) {
                    if (onTop != null && state.index == 0) { if (!again) onTop() } else state.step(down = false, held = again)
                }
                true
            }
            Key.DirectionDown -> {
                if (down) state.step(down = true, held = again || onTop != null)
                true
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                val row = state.row
                if (down && !again && row != null) {
                    pressed = true
                    holding?.cancel()
                    holding = holdOn(row)?.let { hold -> scope.launch { delay(holdMs); if (pressed) { pressed = false; hold() } } }
                } else if (e.type == KeyEventType.KeyUp && pressed) {
                    pressed = false
                    holding?.cancel()
                    if (row != null) press(row)
                }
                true
            }
            Key.Menu -> {
                val hold = state.row?.let(holdOn)
                if (hold != null && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && !again) hold()
                hold != null
            }
            else -> if (e.key.horizontalDirection(direction) == HorizontalDirection.END) {
                if (down && !again) onRight()
                true
            } else false
        }
    }
}

/** The field above the list while searching for a group. Back empties it and puts the whole list back. */
@Composable
private fun GroupSearchField(state: GroupColumnState, query: String, onQueryChange: (String) -> Unit, nothingFound: Boolean, onEnd: () -> Unit) {
    val scope = rememberCoroutineScope()
    var fieldFocused by remember { mutableStateOf(false) }
    // Just asked for: start typing. A search that was still there from before only shows what it found.
    val typeAtOnce = remember { query.isEmpty() }
    // Left without a search: the field goes again. The wait covers the focus moving between the field and the list.
    LaunchedEffect(fieldFocused || state.hasFocus, query.isEmpty()) {
        if (!fieldFocused && !state.hasFocus && query.isEmpty()) { delay(500); state.searching = false }
    }
    BackHandler(enabled = fieldFocused || state.hasFocus) {
        onQueryChange("")
        state.searching = false
        state.focus()
        // Nothing found means there was no list to focus yet.
        scope.launch { withFrameNanos { }; state.focus() }
    }
    StageSearchField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = stringResource(R.string.groups_search),
        autoEdit = typeAtOnce,
        onEnd = onEnd,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.mpx, end = 12.mpx, bottom = 14.mpx)
            .onFocusChanged { fieldFocused = it.hasFocus }
            .onPreviewKeyEvent { e ->
                when (e.key) {
                    Key.DirectionDown -> { if (e.type == KeyEventType.KeyDown && !nothingFound) state.focus(); true }
                    Key.DirectionUp -> true
                    else -> false
                }
            },
        fieldModifier = Modifier.focusRequester(state.searchField),
    )
}

/** One row. The focus is drawn here by the state, because the column itself is what holds it. */
@Composable
private fun GroupColumnLine(
    flight: FavoriteFlight?,
    row: GroupColumnRow,
    text: GroupColumnText,
    state: GroupColumnState,
    open: Boolean,
    gap: Boolean,
    count: Int?,
    mark: PlaylistMark?,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val here by remember(row.id, state) { derivedStateOf { state.hasFocus && state.row?.id == row.id } }
    val accent = stageAccent.accent
    val title = remember(row, text) { text.title(row) }
    StageSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = StageRadii.Row,
        highlighted = here,
        modifier = Modifier
            .padding(top = if (gap) HeadingGap else 0.mpx, bottom = RowPitch - RowHeight)
            .fillMaxWidth()
            .height(RowHeight)
            .then(if (open && !here) Modifier.stageSelectedBar(accent, 9.mpx) else Modifier)
            .padding(horizontal = 12.mpx)
            .fillMaxSize()
            .semantics { selected = open }
            .focusProperties { canFocus = false },
    ) {
        val number = when (row) {
            is GroupColumnRow.Group -> count?.let { remember(it) { formatCount(it) } }
            is GroupColumnRow.Heading -> headingCount(title, row, text)
            else -> null
        }
        GroupColumnWords(row, title, number, icon = groupColumnIcon(row, count, state.type), open, mark?.shownColor, flight)
    }
}

/** What stands in a row: the icon, the name with its tags, the count, the chevron of a heading and the dot of the playlist. */
@Composable
private fun GroupColumnWords(row: GroupColumnRow, title: String, number: String?, icon: RowIcon?, open: Boolean, dot: Color?, flight: FavoriteFlight?) {
    val measurer = rememberKeptMeasurer()
    val heading = row as? GroupColumnRow.Heading
    val tags = (row as? GroupColumnRow.Group)?.group?.tags?.takeIf { it.isNotEmpty() }
    val titleStyle = stageText(28, if (heading != null && !heading.nested) 700 else 600)
    val tagStyle = stageText(22, 500)
    val numberStyle = if (heading != null) tagStyle else stageText(24, 500)
    val quiet = if (open) stageAccent.accent else StageColors.Muted
    val titleColor = if (row !is GroupColumnRow.Group && heading == null) quiet else if (open) stageAccent.accent else StageColors.Text
    val tagColor = StageColors.Dim
    val iconColor = when (icon?.isHeart) {
        true -> if (icon.isFilled) StageColors.Favorite else StageColors.Text
        else -> quiet
    }
    val heartColor = StageColors.Favorite
    val anchor = if (flight == null) Modifier else {
        val heart = remember(flight) { HeartAnchor() }
        DisposableEffect(heart) {
            onDispose { if (flight.target === heart) flight.target = null }
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val inset = with(LocalDensity.current) { (14 + (icon?.size ?: 0) / 2).mpx.toPx() }
        Modifier.onGloballyPositioned {
            flight.target = heart
            heart.coordinates = it
            heart.iconOffset = (inset - it.size.width / 2f) * (if (rtl) -1 else 1)
        }
    }
    Spacer(
        Modifier
            .fillMaxSize()
            .then(anchor)
            .spokenAs(listOf(title, tags, number))
            .drawWithCache {
                val height = size.height.toInt()
                val gap = 12.mpx.roundToPx()
                val start = 14.mpx.roundToPx() + if (heading == null) 46.mpx.roundToPx() else 0
                var end = size.width.toInt() - 16.mpx.roundToPx()
                val dotSize = 10.mpx.roundToPx()
                val dotStart = end - dotSize
                if (dot != null) end = dotStart - dotSize
                val chevronSize = 28.mpx.roundToPx()
                val chevronStart = end - chevronSize
                if (heading != null) end = chevronStart - 10.mpx.roundToPx()
                val numberText = number?.let { measurer.line(it, numberStyle, end - start - gap) }
                val numberStart = end - (numberText?.size?.width ?: 0)
                if (numberText != null) end = numberStart - gap
                val tagText = tags?.let { measurer.line(it, tagStyle, end - start - gap) }
                if (tagText != null) end -= tagText.size.width + gap
                val titleText = measurer.line(title, titleStyle, end - start)
                val tagStart = start + titleText.size.width + gap
                val iconSize = icon?.size?.mpx?.roundToPx() ?: 0
                fun place(from: Int, width: Int, high: Int) = fromStart(from, middle(height, high), width)
                fun place(from: Int, text: TextLayoutResult) = place(from, text.size.width, text.size.height)
                onDrawBehind {
                    if (icon != null) {
                        val at = place(14.mpx.roundToPx() + icon.start.mpx.roundToPx(), iconSize, iconSize)
                        drawStageGlyph(icon.icon, iconColor, at, iconSize.toFloat(), icon.isFilled)
                    }
                    drawText(titleText, titleColor, place(start, titleText))
                    if (tagText != null) drawText(tagText, tagColor, place(tagStart, tagText))
                    if (numberText != null) {
                        val at = place(numberStart, numberText)
                        val pulse = flight?.pulse ?: 0f
                        if (pulse == 0f) drawText(numberText, quiet, at)
                        else {
                            val pivot = at + Offset(numberText.size.width / 2f, numberText.size.height / 2f)
                            scale(1f + 0.18f * pulse, pivot) { drawText(numberText, lerp(quiet, heartColor, pulse), at) }
                        }
                    }
                    if (heading != null) {
                        val at = place(chevronStart, chevronSize, chevronSize)
                        val chevron = when {
                            heading.open -> OwnTVIcon.CHEVRON_DOWN
                            layoutDirection == LayoutDirection.Rtl -> OwnTVIcon.CHEVRON_LEFT
                            else -> OwnTVIcon.CHEVRON
                        }
                        drawStageGlyph(chevron, quiet, at, chevronSize.toFloat())
                    }
                    if (dot != null) drawCircle(dot, dotSize / 2f, place(dotStart, dotSize, dotSize) + Offset(dotSize / 2f, dotSize / 2f))
                }
            },
    )
}

/** "132 groups" behind a heading, or only "132" where the name of the heading would be cut for it. */
@Composable
private fun headingCount(title: String, row: GroupColumnRow.Heading, text: GroupColumnText): String {
    val measurer = rememberKeptMeasurer()
    val density = LocalDensity.current
    val titleStyle = stageText(28, if (row.nested) 600 else 700)
    val countStyle = stageText(22, 500)
    return remember(title, row.groups, text, measurer, density, titleStyle, countStyle) {
        fun width(of: String, style: TextStyle) = measurer.measure(of, style, softWrap = false, maxLines = 1).size.width
        val room = with(density) { HeadingRoom.roundToPx() } - width(title, titleStyle)
        shortUnlessItFits(text.groups(row.groups), formatCount(row.groups), room) { width(it, countStyle) }
    }
}

/** [full] when it is no wider than [room], else [short]. */
internal fun shortUnlessItFits(full: String, short: String, room: Int, width: (String) -> Int): String =
    if (width(full) <= room) full else short

/** The icon in front of a name. A heart has its own colors and can be [isFilled]; [start] is the room before it. */
private class RowIcon(val icon: OwnTVIcon, val size: Int = 30, val isHeart: Boolean = false, val isFilled: Boolean = false, val start: Int = 0)

private fun groupColumnIcon(row: GroupColumnRow, count: Int?, type: MediaType): RowIcon? = when (row) {
    is GroupColumnRow.Group -> when (row.group.item.key) {
        // An empty heart says there is nothing in it yet.
        LiveKey.Favorites -> RowIcon(OwnTVIcon.FAVORITE, size = 32, isHeart = true, isFilled = count != 0)
        LiveKey.History -> RowIcon(OwnTVIcon.CLOCK)
        LiveKey.Catchup -> RowIcon(OwnTVIcon.REWIND)
        LiveKey.All -> RowIcon(
            when (type) {
                MediaType.MOVIE -> OwnTVIcon.MOVIES
                MediaType.SERIES -> OwnTVIcon.SERIES
                else -> OwnTVIcon.LIVE_TV
            },
        )
        else -> when {
            row.group.item.locked -> RowIcon(OwnTVIcon.LOCK)
            row.group.isFavourite -> RowIcon(OwnTVIcon.FAVORITE, size = 24, isHeart = true, isFilled = true, start = 3)
            else -> null
        }
    }
    is GroupColumnRow.More -> RowIcon(OwnTVIcon.CHEVRON_DOWN)
    GroupColumnRow.Search -> RowIcon(OwnTVIcon.SEARCH)
    GroupColumnRow.Languages -> RowIcon(OwnTVIcon.LANGUAGE)
    is GroupColumnRow.Heading -> null
}

/** What the rows are called, in the app's language. */
internal class GroupColumnText(
    private val resources: Resources,
    private val locale: java.util.Locale,
    private val type: MediaType,
    private val groups: ColumnGroups,
) {
    fun title(row: GroupColumnRow): String = when (row) {
        is GroupColumnRow.Group -> row.group.label ?: listName(row.group.item.key)
        is GroupColumnRow.Heading -> heading(row.section)
        is GroupColumnRow.More -> resources.getString(R.string.groups_show_more, formatCount(row.hidden))
        GroupColumnRow.Search -> resources.getString(R.string.groups_search)
        GroupColumnRow.Languages -> resources.getString(if (groups.languagesChosen) R.string.groups_languages_change else R.string.groups_languages_choose)
    }

    fun groups(count: Int): String = resources.getQuantityString(R.plurals.groups_count, count, formatCount(count))

    fun listName(key: LiveKey): String = resources.getString(
        when (key) {
            LiveKey.Favorites -> R.string.content_category_favorites
            LiveKey.History -> R.string.content_category_recently_watched
            LiveKey.Catchup -> R.string.content_catchup
            else -> when (type) {
                MediaType.MOVIE -> R.string.content_category_all_movies
                MediaType.SERIES -> R.string.content_category_all_series
                else -> R.string.content_category_all_channels
            }
        },
    )

    private fun heading(section: GroupSection): String = when (section) {
        GroupSection.Favourites -> resources.getString(R.string.groups_favourites)
        GroupSection.Own -> resources.getString(R.string.groups_own)
        GroupSection.Others -> resources.getString(R.string.groups_others)
        is GroupSection.Language -> GroupLanguage.label(section.code, locale)
        is GroupSection.OtherLanguage -> GroupLanguage.label(section.code, locale)
        GroupSection.General -> {
            val country = groups.plainCountry
            if (groups.languagesChosen) resources.getString(R.string.groups_general)
            else if (country == null) resources.getString(R.string.content_live_groups)
            else resources.getString(R.string.content_live_groups_country, country)
        }
    }
}

/**
 * The key hints for the row that has the focus, for the screen's hint line. They change with every row, so read
 * them in a composable of their own.
 */
@Composable
internal fun groupColumnHints(state: GroupColumnState): List<Pair<String, String>> {
    val row = state.row
    val ok = when (row) {
        is GroupColumnRow.Heading -> if (row.open) R.string.content_close else R.string.settings_key_open
        is GroupColumnRow.More -> R.string.groups_key_all
        else -> R.string.settings_key_open
    }
    val hold = when {
        row is GroupColumnRow.Group && row.group.isGroup -> R.string.groups_key_menu
        row is GroupColumnRow.Heading && row.section.isLanguage -> R.string.groups_languages_change
        else -> null
    }
    val left = HorizontalDirection.START.arrow(LocalLayoutDirection.current)
    return listOfNotNull(
        stringResource(R.string.common_ok) to stringResource(ok),
        hold?.let { stringResource(R.string.content_key_hold_ok) to stringResource(it) },
        left to stringResource(R.string.content_key_menu),
    )
}