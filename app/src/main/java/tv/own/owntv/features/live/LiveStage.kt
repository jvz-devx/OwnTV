package tv.own.owntv.features.live

import tv.own.owntv.ui.theme.stageTone
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.parser.EpgDetails
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.features.groups.GroupRow
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.groups.groupRows
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.trapVerticalFocusExit
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.shownColor
import tv.own.owntv.ui.stage.PlaylistMark
import tv.own.owntv.ui.stage.StageGroupLabel
import tv.own.owntv.ui.stage.StagePlaylistMark
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSearchField
import tv.own.owntv.ui.stage.StageSheetItem
import tv.own.owntv.ui.stage.StageSpecChip
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTag
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * What Live TV draws beside its rows: the logo, the times, the preview with its programme, and the category
 * list that the guide, Movies and Series draw. LiveScreen owns the state and the focus; these only draw.
 */

private val Tabular = "tnum"

/**
 * `.plate`: the logo, radius 12 (the guide's 10). Transparent logos keep their transparency; only one
 * that would be unreadable on the dark UI gets a plate ([ChannelLogoTile]). A white plate under every
 * logo made white-ink logos (Sky) vanish.
 */
@Composable
internal fun LivePlate(
    logoUrl: String?,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    radius: androidx.compose.ui.unit.Dp = StageRadii.Plate,
) {
    Box(Modifier.size(width, height).clip(RoundedCornerShape(radius))) {
        ChannelLogoTile(logoUrl = logoUrl, modifier = Modifier.fillMaxSize(), fill = StageColors.ControlFill) {
            OwnTVIcon(OwnTVIcon.LIVE_TV, tint = StageColors.Dim, modifier = Modifier.align(Alignment.Center).size(height * 0.5f))
        }
    }
}

internal fun minutesLeft(p: XtEpgEntry, nowMs: Long = System.currentTimeMillis()): Long =
    ((p.stopMs - nowMs).coerceAtLeast(0) + 59_999) / 60_000

internal fun progressOf(p: XtEpgEntry, nowMs: Long = System.currentTimeMillis()): Float {
    val span = (p.stopMs - p.startMs).coerceAtLeast(1)
    return ((nowMs - p.startMs).toFloat() / span).coerceIn(0f, 1f)
}

/**
 * The wall clock, ticking on each minute boundary. A row's time left and progress read the clock only
 * when it recomposes, and a row whose programme has not changed is skipped — so without a ticking
 * input they freeze at the moment the list was drawn.
 */
@Composable
internal fun rememberMinuteClock(): Long {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000 - (System.currentTimeMillis() % 60_000))
            nowMs = System.currentTimeMillis()
        }
    }
    return nowMs
}

/** "Horror · 2026 · FSK 16 · 105 min": only what the feed carries, null when it carries nothing. */
@Composable
private fun detailsLine(details: EpgDetails?): String? {
    val length = details?.lengthMin?.let { stringResource(R.string.player_duration_minutes, it) }
    return (details?.categoryList.orEmpty() + listOfNotNull(details?.year?.toString(), details?.rating, length))
        .joinToString(" · ").takeIf { it.isNotEmpty() }
}

/**
 * What is on, beside a list of channels: the picture, or the logo while nothing plays, and under it the
 * programme with its time, how far it is, what it is about, and what comes next and later. It is for reading
 * only: the whole schedule, with what each programme can do, is the Program details page.
 *
 * [channel] is the one in the picture. Without a programme [title] is what stands under it. [plate] names the
 * channel in the picture itself, for when that is not the channel the text is about.
 */
@Composable
internal fun LiveStagePane(
    channel: ChannelEntity?,
    channelName: String?,
    nowNext: EpgNowNext?,
    previewEngine: tv.own.owntv.player.LivePreviewEngine,
    showVideo: Boolean,
    singleSessionBlocked: Boolean,
    showNumber: Boolean,
    modifier: Modifier = Modifier,
    title: String? = channelName,
    plate: Boolean = false,
    /** How much of the description there is room for. */
    descriptionLines: Int = 3,
) {
    val previewState by previewEngine.state.collectAsStateWithLifecycle()
    val streamChips by previewEngine.streamChips.collectAsStateWithLifecycle()
    val playing = showVideo && previewState != tv.own.owntv.player.LivePreviewEngine.State.ERROR &&
        previewState != tv.own.owntv.player.LivePreviewEngine.State.IDLE
    val loading = showVideo && previewState == tv.own.owntv.player.LivePreviewEngine.State.LOADING
    Column(modifier) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(StageRadii.Row))
                .background(StageColors.Raised),
            contentAlignment = Alignment.Center,
        ) {
            if (channel != null) {
                // The logo has two thirds of the picture, in a small pane and in a large one.
                ChannelLogoTile(
                    logoUrl = channel.displayLogoUrl,
                    modifier = Modifier.size(maxWidth * 0.66f, maxHeight * 0.73f),
                    fill = Color.Transparent,
                ) { OwnTVIcon(OwnTVIcon.LIVE_TV, tint = StageColors.Dim, modifier = Modifier.size(56.mpx)) }
            }
            if (playing) tv.own.owntv.player.ExoPreviewSurface(engine = previewEngine, modifier = Modifier.fillMaxSize())
            if (loading) OwnTVSpinner(sizeDp = 28)
            if (playing && streamChips.isNotEmpty()) {
                Row(Modifier.align(Alignment.TopEnd).padding(10.mpx), horizontalArrangement = Arrangement.spacedBy(6.mpx)) {
                    // Three facts, quality, frame rate and sound. The aspect ratio ("16:9") and the declared
                    // bitrate ("4.2 Mbps") are left out.
                    streamChips.filterNot { it.contains(':') || it.endsWith("Mbps") }.forEach { StageSpecChip(it) }
                }
            }
            if (plate && channel != null) {
                Text(
                    listOfNotNull(channel.number?.takeIf { showNumber }?.toString(), channelName).joinToString("  "),
                    style = stageText(22, 600), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.mpx)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(StageRadii.Plate)).padding(horizontal = 12.mpx, vertical = 4.mpx),
                )
            }
            if (singleSessionBlocked && !playing) {
                Text(
                    stringResource(R.string.content_preview_single_stream),
                    style = stageText(22, 600), color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(14.mpx)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(StageRadii.Plate)).padding(horizontal = 12.mpx, vertical = 6.mpx),
                )
            }
        }
        val now = nowNext?.now
        (now?.title ?: title)?.let {
            Text(
                it, style = stageText(32, 700, (-0.3).mpxSp).copy(lineHeight = 40.mpxSp), color = StageColors.Text,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.mpx),
            )
        }
        if (now != null) {
            val clockMs = rememberMinuteClock()
            val formatTime = rememberSystemTimeFormatter()
            Text(
                stringResource(R.string.content_live_time_range_plain, formatTime(now.startMs), formatTime(now.stopMs)),
                style = stageText(24, 500).copy(fontFeatureSettings = Tabular), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.mpx),
            )
            detailsLine(nowNext.nowDetails)?.let {
                Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StageProgress(progressOf(now, clockMs), Modifier.padding(top = 16.mpx, bottom = 18.mpx).fillMaxWidth())
            now.description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, style = stageText(24, 500).copy(lineHeight = 33.mpxSp), color = StageColors.Body,
                    maxLines = descriptionLines, overflow = TextOverflow.Ellipsis,
                    // Takes what is left, so a long text never pushes the next programmes off the screen.
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        val coming = listOfNotNull(nowNext?.next, nowNext?.upcoming?.firstOrNull())
        if (coming.isNotEmpty()) {
            val line = StageColors.Line
            Column(
                Modifier.padding(top = 24.mpx).fillMaxWidth()
                    .drawBehind { drawRect(line, size = Size(size.width, 2.mpx.toPx())) }
                    .padding(top = 20.mpx),
                verticalArrangement = Arrangement.spacedBy(12.mpx),
            ) { coming.forEach { LiveScheduleItem(it) } }
        }
    }
}

/** "20:30  The late news": one of the programmes after this one. */
@Composable
private fun LiveScheduleItem(p: XtEpgEntry) {
    val formatTime = rememberSystemTimeFormatter()
    Row(horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
        Text(
            formatTime(p.startMs), style = stageText(24, 500).copy(fontFeatureSettings = Tabular), color = StageColors.Muted,
            // Wide enough for "20:30"; "11:45 PM" takes more.
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(min = 70.mpx),
        )
        Text(p.title, style = stageText(24, 500), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Scroll only as far as the focused item, plus one row of room, needs (the TV default pins it a third down). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal val edgeScrollSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // One row of room kept ahead of the highlight, so the next row is already laid out: a held
        // ▲/▼ otherwise outran the list at the edge and stopped.
        val room = size.coerceAtMost((containerSize - size).coerceAtLeast(0f) / 2f)
        val lead = offset - room
        val trailing = offset + size + room - containerSize
        return when {
            lead >= 0f && trailing <= 0f -> 0f
            lead < 0f || size > containerSize -> lead
            else -> trailing
        }
    }
}

/** A category as the Stage sheet / column shows it: the rail item, its parsed name and its count. */
internal data class LiveCategoryEntry(
    val item: LiveRailItem,
    val label: String,
    val name: ProviderName?,
    val icon: OwnTVIcon?,
    val count: Int?,
    val mark: PlaylistMark?,
)

/**
 * Live TV's category list as the sheet and column draw it — the fixed entries with their icons, the
 * provider groups parsed into name and tags — and the "GROUPS · DE" heading above the groups. The TV
 * Guide's category sheet is this same list.
 */
@Composable
internal fun liveCategoryEntries(railItems: List<LiveRailItem>, railCounts: Map<tv.own.owntv.core.live.LiveKey, Int>): Pair<List<LiveCategoryEntry>, String> {
    val recentLabel = stringResource(R.string.content_category_recently_watched)
    val entries = railItems.map { item ->
        val label = if (item.key == tv.own.owntv.core.live.LiveKey.History) recentLabel else item.displayLabel()
        val parsed = if (item.key is tv.own.owntv.core.live.LiveKey.Folder || item.key is tv.own.owntv.core.live.LiveKey.Custom) ProviderTags.parse(label) else null
        LiveCategoryEntry(
            item = item,
            label = parsed?.name ?: label,
            name = parsed,
            icon = when (item.key) {
                tv.own.owntv.core.live.LiveKey.Favorites -> OwnTVIcon.FAVORITE
                tv.own.owntv.core.live.LiveKey.History -> OwnTVIcon.HISTORY
                tv.own.owntv.core.live.LiveKey.Catchup -> OwnTVIcon.REWIND
                tv.own.owntv.core.live.LiveKey.All -> OwnTVIcon.LIVE_TV
                else -> if (item.locked) OwnTVIcon.LOCK else null
            },
            count = if (item.sealed) null else railCounts[item.key],
            mark = null,
        )
    }
    val labelled = entries.labelledBySection(generalCountry = true)
    val groupCountry = entries.sharedCountryIn(GroupSection.General)
    val heading = (if (groupCountry != null) stringResource(R.string.content_live_groups_country, groupCountry) else stringResource(R.string.content_live_groups))
        .uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale)
    return labelled to heading
}

private fun List<LiveCategoryEntry>.sharedCountryIn(section: GroupSection): String? =
    ProviderTags.sharedCountry(filter { it.item.section == section }.mapNotNull { it.name })

/**
 * The entries with their final names. A group keeps its "UK|" unless every group in its part of the list
 * has the same one: then the heading above, or the part itself, already says it. [generalCountry] = that
 * holds for the groups under the plain "Groups" heading too, because the heading shows the country.
 */
internal fun List<LiveCategoryEntry>.labelledBySection(generalCountry: Boolean): List<LiveCategoryEntry> {
    val shared = HashMap<GroupSection, String?>()
    return map { e ->
        val section = e.item.section
        val name = e.name ?: return@map e
        val country = when (section) {
            null, GroupSection.Others, is GroupSection.OtherLanguage, GroupSection.Own -> null
            GroupSection.General -> if (generalCountry) shared.getOrPut(section) { sharedCountryIn(section) } else null
            else -> shared.getOrPut(section) { sharedCountryIn(section) }
        }
        e.copy(label = ProviderTags.groupLabel(name, country))
    }
}

/** What stands above a part of the group list; [general] is the screen's own heading for the plain groups. */
@Composable
private fun groupHeading(section: GroupSection, general: String, languagesChosen: Boolean): String {
    val locale = androidx.compose.ui.text.intl.Locale.current.platformLocale
    return when (section) {
        GroupSection.Favourites -> stringResource(R.string.groups_favourites).uppercase(locale)
        GroupSection.Own -> stringResource(R.string.groups_own).uppercase(locale)
        is GroupSection.Language -> tv.own.owntv.features.groups.GroupLanguage.label(section.code, locale).uppercase(locale)
        GroupSection.General -> if (languagesChosen) stringResource(R.string.groups_general).uppercase(locale) else general
        GroupSection.Others, is GroupSection.OtherLanguage -> stringResource(R.string.groups_others).uppercase(locale)
    }
}

/**
 * The categories: the glass sheet (450 wide, radius 32, "Categories · Live TV") or the flat
 * column (the Movies column). Search, the fixed entries with icons and counts, then
 * "GROUPS · DE" and the provider groups with their tags, counts and playlist marks. The selected
 * category is accent text plus the dot (sheet) or the 4 px bar (column).
 *
 * Focus rules: entering lands on the open category, never a row only browsed;
 * vertical exits are trapped; Right hands focus to the channel list ([onNavigateRight]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LiveCategories(
    entries: List<LiveCategoryEntry>,
    selectedIndex: Int,
    groupsHeading: String,
    sheet: Boolean,
    listState: LazyListState,
    onSelect: (Int) -> Unit,
    onLongSelect: (Int) -> Unit,
    onNavigateRight: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    focusRowIndex: Int? = null,
    onRowFocused: () -> Unit = {},
    /** Which row has focus as the user moves (Movies / Series: CH± steps from it without selecting). */
    onRowFocus: (Int) -> Unit = {},
    /** The sheet's heading and the line beside it; the TV Guide says "Guide category · Same list as Live TV". */
    sheetTitle: String = stringResource(R.string.content_category_browser_title),
    sheetHint: String = stringResource(R.string.common_nav_live_tv),
    /** The category search, held by the screen's view model so it survives the player (issue: a
     *  search for one of 100 categories was gone on return). Null = kept here, for this composition. */
    searchQuery: String? = null,
    onSearchQueryChange: ((String) -> Unit)? = null,
) {
    var localQuery by remember { mutableStateOf("") }
    val query = searchQuery ?: localQuery
    val setQuery: (String) -> Unit = onSearchQueryChange ?: { localQuery = it }
    // Null = the user has not touched it: open only while the category on screen is in there.
    var othersOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Boolean?>(null) }
    val selectedInOthers = entries.getOrNull(selectedIndex)?.item?.section is GroupSection.OtherLanguage
    val rows = remember(entries, query, othersOpen, selectedInOthers) {
        val q = query.trim()
        groupRows(
            sections = entries.map { it.item.section },
            matches = if (q.isEmpty()) null else { i -> entries[i].label.contains(q, ignoreCase = true) },
            othersOpen = othersOpen ?: selectedInOthers,
            offerLanguages = true,
        )
    }
    // The place of an entry among the lines, or -1 when it is folded away or not found by the search.
    val placeOf: (Int) -> Int = { index -> rows.indexOfFirst { it is GroupRow.Entry && it.index == index } }
    val languagesChosen = entries.any { it.item.section is GroupSection.Language || it.item.section is GroupSection.OtherLanguage }
    var choosingLanguages by remember { mutableStateOf(false) }
    val rowFocusers = remember(rows.size) { List(rows.size) { FocusRequester() } }
    val searchFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // CH+/− in the categories changes the selection; the highlight follows it there.
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(selectedIndex) {
        val pos = placeOf(selectedIndex)
        if (!hasFocus || pos < 0) return@LaunchedEffect
        runCatching { listState.scrollToItem(pos + 1) } // +1: the search field is item 0
        withFrameNanos { }
        runCatching { rowFocusers[pos].requestFocus() }
    }
    LaunchedEffect(focusRowIndex, rows) {
        val target = focusRowIndex ?: return@LaunchedEffect
        placeOf(target).takeIf { it >= 0 }?.let { pos ->
            // A row further than the screen (a CH± jump) is not composed yet: scroll to it first.
            if (!runCatching { rowFocusers[pos].requestFocus() }.getOrDefault(false)) {
                runCatching { listState.scrollToItem(pos + 1) } // +1: the search field is item 0
                withFrameNanos { }
                runCatching { rowFocusers[pos].requestFocus() }
            }
        }
        onRowFocused()
    }
    // The search stays until it is cleared: Back inside the list clears it and returns to the field,
    // so a long filtered list is one press from the top. With no search, Back does what it always did.
    androidx.activity.compose.BackHandler(enabled = hasFocus && query.isNotEmpty()) {
        setQuery("")
        scope.launch {
            runCatching { listState.scrollToItem(0) }
            withFrameNanos { }
            runCatching { searchFocus.requestFocus() }
        }
    }
    val catLayoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val rightKey = Modifier.onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key.horizontalDirection(catLayoutDirection) == HorizontalDirection.END) { onNavigateRight(); true } else false
    }
    val a = stageAccent
    Column(
        modifier
            .then(if (sheet) Modifier.stageGlass(StageRadii.Sheet, overContent = true).padding(horizontal = 16.mpx, vertical = 26.mpx) else Modifier),
    ) {
        if (sheet) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.mpx, end = 14.mpx, bottom = 16.mpx),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sheetTitle, style = stageText(26, 800), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(sheetHint, style = stageText(17, 400), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.mpx))
            }
        }
        // Edge-only scrolling, as the channel list (no double step on ▼).
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides edgeScrollSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties {
                    onEnter = {
                        val pos = placeOf(selectedIndex)
                        val target = if (pos in rowFocusers.indices) rowFocusers[pos] else searchFocus
                        if (!runCatching { target.requestFocus() }.getOrDefault(false)) {
                            scope.launch {
                                runCatching { listState.scrollToItem(if (pos >= 0) pos + 1 else 0) }
                                withFrameNanos { }
                                runCatching { target.requestFocus() }
                            }
                        }
                    }
                }
                .trapVerticalFocusExit()
                .focusGroup(),
            // Room for the 2 px outer focus ring, which the list would otherwise clip.
            contentPadding = PaddingValues(start = 4.mpx, end = 4.mpx, top = 4.mpx, bottom = 8.mpx),
        ) {
            item(key = "__search__") {
                StageSearchField(
                    query = query,
                    onQueryChange = setQuery,
                    placeholder = stringResource(R.string.content_search_categories).trimEnd('…'),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = if (sheet) 8.mpx else 0.mpx, end = if (sheet) 8.mpx else 0.mpx, bottom = if (sheet) 14.mpx else 16.mpx),
                    fieldModifier = Modifier.focusRequester(searchFocus),
                    onEnd = onNavigateRight,
                    height = if (sheet) 54.mpx else 48.mpx,
                    radius = if (sheet) 16.mpx else 15.mpx,
                    horizontalPadding = if (sheet) 16.mpx else 18.mpx,
                )
            }
            rows.forEachIndexed { pos, row ->
                if (row is GroupRow.Heading) {
                    item(key = "__heading__${row.section}") {
                        val heading = groupHeading(row.section, groupsHeading, languagesChosen)
                        if (sheet) StageGroupLabel(heading, sheet = true)
                        else Text(
                            heading, style = stageText(12.5f, 800, 0.13.em), color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 14.mpx, top = 8.mpx, bottom = 8.mpx),
                        )
                    }
                    return@forEachIndexed
                }
                if (row !is GroupRow.Entry) {
                    item(key = if (row is GroupRow.Others) "__others__" else "__languages__") {
                        val others = row as? GroupRow.Others
                        LiveCategoryAction(
                            text = stringResource(
                                if (others != null) R.string.groups_others
                                else if (languagesChosen) R.string.groups_languages_change else R.string.groups_languages_choose,
                            ),
                            icon = when (others?.open) {
                                null -> OwnTVIcon.LANGUAGE
                                true -> OwnTVIcon.CHEVRON_UP
                                false -> OwnTVIcon.CHEVRON_DOWN
                            },
                            count = others?.groups,
                            sheet = sheet,
                            onClick = { if (others != null) othersOpen = !others.open else choosingLanguages = true },
                            modifier = Modifier.focusRequester(rowFocusers[pos]).then(rightKey),
                        )
                    }
                    return@forEachIndexed
                }
                val index = row.index
                val entry = entries[index]
                item(key = entry.item.key.toString()) {
                    val rowModifier = Modifier.focusRequester(rowFocusers[pos]).then(rightKey)
                        .onFocusChanged { if (it.hasFocus) onRowFocus(index) }
                    val selected = index == selectedIndex
                    if (sheet) {
                        StageSheetItem(
                            text = entry.label,
                            onClick = { onSelect(index) },
                            icon = entry.icon,
                            count = entry.count?.let { tv.own.owntv.ui.components.formatCount(it) },
                            selected = selected,
                            maxLines = 2,
                            tags = if (entry.name?.tags.isNullOrEmpty()) null else { focused ->
                                entry.name.tags.forEach { StageTag(it, onAccent = if (focused) a.onAccent else null) }
                            },
                            trailing = entry.mark?.let { m -> { _ -> StagePlaylistMark(m) } },
                            onLongClick = { onLongSelect(index) },
                            modifier = rowModifier,
                        )
                    } else {
                        LiveColumnItem(entry, selected, onClick = { onSelect(index) }, onLongClick = { onLongSelect(index) }, modifier = rowModifier)
                    }
                }
            }
        }
        }
    }
    if (choosingLanguages) {
        tv.own.owntv.features.groups.GroupLanguagesPage(onDismiss = {
            choosingLanguages = false
            scope.launch {
                withFrameNanos { }
                // Back to the row it was opened from, which the answer may have moved.
                val pos = rows.indexOf(GroupRow.Languages)
                runCatching { listState.scrollToItem(pos + 1) }
                withFrameNanos { }
                runCatching { rowFocusers[pos].requestFocus() }
            }
        })
    }
}

/** A row of the group list's own, in the look of the groups around it: the folded languages, the question. */
@Composable
private fun LiveCategoryAction(text: String, icon: OwnTVIcon, count: Int?, sheet: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shown = count?.let { tv.own.owntv.ui.components.formatCount(it) }
    if (sheet) {
        StageSheetItem(text = text, onClick = onClick, icon = icon, count = shown, modifier = modifier.padding(top = 8.mpx))
        return
    }
    val a = stageAccent
    StageSurface(onClick = onClick, radius = 15.mpx, modifier = modifier.fillMaxWidth().padding(top = 8.mpx, bottom = 2.mpx).heightIn(min = 52.mpx)) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.mpx, vertical = 7.mpx),
            horizontalArrangement = Arrangement.spacedBy(12.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            OwnTVIcon(icon, on ?: StageColors.Muted, Modifier.size(20.mpx))
            Text(text, style = stageText(18.5f, 600), color = on ?: StageColors.ItemText, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (shown != null) Text(shown, style = stageText(15, 700), color = on ?: StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * `.fcat` (the Separate column): 52 high, radius 15, 18.5/600, gap 12, 2 px between rows; the
 * selected one is accent text with the 4 px glowing bar at its left edge; one tag, the count 15/700
 * dim, and the playlist's 7 px dot. Focused = FILLED.
 */
@Composable
private fun LiveColumnItem(
    entry: LiveCategoryEntry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val a = stageAccent
    StageSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = 15.mpx,
        modifier = modifier.fillMaxWidth().padding(bottom = 2.mpx).heightIn(min = 52.mpx)
            .then(if (selected) Modifier.stageSelectedBar(a.accent, 14.mpx) else Modifier),
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.mpx, vertical = 7.mpx),
            horizontalArrangement = Arrangement.spacedBy(12.mpx),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = if (focused) a.onAccent else null
            entry.icon?.let { OwnTVIcon(it, on ?: StageColors.Muted, Modifier.size(20.mpx)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.mpx)) {
                Text(
                    entry.label, style = stageText(18.5f, 600),
                    color = on ?: if (selected) a.accent else stageTone(Color(0xFFCDD7D3), StageColors.ItemText),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                // Tags on their own line, so a long name is never cut for them.
                val tags = entry.name?.tags.orEmpty()
                if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.mpx)) { tags.forEach { StageTag(it, onAccent = on) } }
            }
            entry.count?.let { Text(tv.own.owntv.ui.components.formatCount(it), style = stageText(15, 700), color = on ?: StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            entry.mark?.let { m -> Box(Modifier.size(7.mpx).background(m.shownColor, RoundedCornerShape(50))) }
        }
    }
}
