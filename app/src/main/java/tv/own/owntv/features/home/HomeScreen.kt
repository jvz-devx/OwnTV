package tv.own.owntv.features.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import org.koin.androidx.compose.koinViewModel
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.features.epg.DayList
import tv.own.owntv.features.epg.EpgViewModel
import tv.own.owntv.features.epg.ProgrammeDayPage
import tv.own.owntv.features.epg.rememberDayAhead
import tv.own.owntv.features.groups.GroupColumnState
import tv.own.owntv.features.groups.GroupLanguage
import tv.own.owntv.features.groups.GroupSection
import tv.own.owntv.features.groups.groupColumnHints
import tv.own.owntv.features.groups.preferredLanding
import tv.own.owntv.features.groups.rememberGroupColumnState
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.features.live.LiveViewModel
import tv.own.owntv.features.live.displayLabel
import tv.own.owntv.features.live.rememberMinuteClock
import tv.own.owntv.features.look.intro.LocalFocusHeld
import tv.own.owntv.features.movies.MovieViewModel
import tv.own.owntv.features.series.SeriesViewModel
import tv.own.owntv.features.shell.LocalShowChannelNumbers
import tv.own.owntv.features.sports.SportsViewModel
import tv.own.owntv.player.shownChannelName
import tv.own.owntv.ui.components.InAppToast
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.components.rememberFavouriteToast
import tv.own.owntv.ui.components.rememberInAppToast
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.stage.LocalPageTurns
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeader
import tv.own.owntv.ui.stage.StageHintLine
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/**
 * Home: the groups of Live TV in the column, and beside them a stage ([HomeStage]) that shows what has the focus
 * large. Under it are the rows: what the user was watching, what is on now on their channels, then films and series.
 * Up and Down go from heading to heading ([HomeFocus]); Left from the start of a row and Back go to the groups.
 */
@Composable
fun HomeScreen(
    vm: HomeViewModel,
    /** The shell's own Movies and Series view models: the menu of a title downloads through them. */
    movieVm: MovieViewModel,
    seriesVm: SeriesViewModel,
    onPlayMovie: (movieId: Long, positionMs: Long) -> Unit,
    onPlayEpisode: (seriesId: Long, episodeId: Long, positionMs: Long) -> Unit,
    /** [key] is the list of Live TV that the channels to zap through come from. */
    onPlayChannel: (channelId: Long, zapChannels: List<ChannelEntity>, key: LiveKey?) -> Unit,
    onActivateTrending: (TrendingHomeItem, onUnavailable: () -> Unit) -> Unit,
    onOpenMovie: (MovieEntity) -> Unit,
    /** [atNew]: on its first new episode. */
    onOpenSeries: (series: SeriesEntity, atNew: Boolean) -> Unit,
    onOpenTrendingSearch: (String) -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    /** Take the focus, on the item it was on last: the user comes back from the player or another screen. */
    restoreFocus: Boolean = false,
    /** The same, coming back from the search that "All versions" opened. */
    restoreTrendingSearchFocus: Boolean = false,
    onRestored: () -> Unit = {},
    previewEnabled: Boolean = true,
    /** Where Down from the pills at the top of the screen goes. */
    firstRowFocusRequester: FocusRequester? = null,
    /** Hands the shell the way in from the menu: the group column. Null on leaving. */
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
    /** Sports Hub: OK on a Live sports card opens its match page. */
    onOpenMatch: (Match) -> Unit = {},
    /** Opens a group in Live TV, with the focus on its channels. */
    onOpenGroup: (LiveKey) -> Unit = {},
    /** Plays a program from its start. Without it the menu of a channel has no "Program details". */
    onPlayCatchup: ((ChannelEntity, EpgProgrammeEntity) -> Unit)? = null,
    sportsVm: SportsViewModel = koinViewModel(),
    liveVm: LiveViewModel = koinViewModel(),
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val backdrops = vm.heroBackdrops.collectAsStateWithLifecycle()
    // Asked for only while the row is switched on; off costs nothing.
    val matches = if (HomeRow.LIVE_SPORTS in state.config.hidden) emptyList() else sportsVm.homeRow.collectAsStateWithLifecycle().value
    val sportsConfig by sportsVm.sportsConfig.collectAsStateWithLifecycle()
    val rail by liveVm.railItems.collectAsStateWithLifecycle()
    val favoriteChannels by liveVm.favoriteIds.collectAsStateWithLifecycle()
    val favoriteMovies by vm.favoriteMovieIds.collectAsStateWithLifecycle()
    val favoriteSeries by vm.favoriteSeriesIds.collectAsStateWithLifecycle()
    val favoriteTitle = { item: TrendingHomeItem ->
        when (item) {
            is TrendingHomeItem.Movie -> item.movie.id in favoriteMovies
            is TrendingHomeItem.Series -> item.series.id in favoriteSeries
        }
    }
    val scope = rememberCoroutineScope()
    val column = rememberGroupColumnState(MediaType.LIVE)
    val unit = with(LocalDensity.current) { 1.mpx.toPx() }
    val turns = LocalPageTurns.current
    val focus = remember(vm, unit) { HomeFocus(scope, unit, vm.spot, complete = { turns?.finish() }) { vm.spot = it } }
    val toast = rememberInAppToast()
    val sayFavourite = rememberFavouriteToast(toast)
    val now = rememberMinuteClock()

    // What was taken away on this visit. A favourite keeps its place with an empty heart, a hidden channel goes
    // at once; the next visit reads both from the database.
    var removed by remember { mutableStateOf(emptySet<Long>()) }
    var hidden by remember { mutableStateOf(emptySet<Long>()) }
    val shownFavourites = remember { arrayOf(emptyList<ChannelEntity>()) }
    val favourites = remember(state.favoriteLive, removed) {
        keepRemoved(shownFavourites[0], state.favoriteLive, removed) { it.id }
    }
    SideEffect { shownFavourites[0] = favourites }

    val group = remember(rail) { homeGroup(rail) }
    val groupKey = group?.key
    // A category of the user's own keeps its key when a lock closes or opens, while its channels do not stay the same.
    val sealedFolders by liveVm.sealedFolders.collectAsStateWithLifecycle()
    // Not after the other rows but beside them, so this one does not push them down later.
    LaunchedEffect(groupKey, sealedFolders) {
        if (groupKey != null && sealedFolders == null) return@LaunchedEffect
        val contextKey = (groupKey as? LiveKey.Folder)?.let { liveVm.folderKey(it.id) }.orEmpty()
        vm.loadGroupChannels(groupKey, contextKey, own = liveVm::ownCategoryChannels, sealed = sealedFolders) { liveVm.nowPlayingFor(it).keys }
    }
    val groupChannels by vm.groupChannels.collectAsStateWithLifecycle()

    val keptSections = remember { arrayOf(emptyList<HomeSection>()) }
    val sections = remember(state, favourites, groupChannels, matches, hidden) {
        val built = if (state.isLoading) emptyList() else homeSections(state, favourites, groupChannels, matches, hidden)
        reuseEqualSections(keptSections[0], built)
    }
    // Publish after commit so an abandoned composition cannot replace the previous section list.
    SideEffect { keptSections[0] = sections }
    val channels = remember(sections) {
        // Also those of a row without programmes: the stage says what is on.
        sections.flatMap { section ->
            when (section) {
                is HomeSection.Channels -> section.channels
                is HomeSection.Group -> section.channels
                is HomeSection.KeepWatching -> section.items.mapNotNull { (it as? HeroItem.LiveHero)?.channel }
                else -> emptyList()
            }
        }.distinctBy { it.id }
    }
    LaunchedEffect(channels, now) { liveVm.keepNowPlaying(channels) }
    val programmes by liveVm.nowProgrammes.collectAsStateWithLifecycle()
    // Reads the programmes itself when a tile asks, so new ones draw only the tiles that show them.
    val onNow = remember(now) {
        { channel: ChannelEntity ->
            onNow(state.favoriteGuide.programmes[channel.id] ?: state.recentGuide.programmes[channel.id], programmes[channel.id], now)
        }
    }

    // The focus. A change of the sections can take the focused item away, so whether Home had the focus is noted
    // before that change is drawn.
    val shapes = remember(sections) { sections.map { it.shape } }
    val hadFocus = remember(shapes) { Snapshot.withoutReadObservation { focus.inContent } }
    SideEffect { focus.update(shapes) }
    LaunchedEffect(shapes) {
        if (!hadFocus) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (!column.hasFocus && !focus.enter()) column.focus()
    }
    val restore = restoreFocus || restoreTrendingSearchFocus
    val focusHeld = LocalFocusHeld.current
    LaunchedEffect(restore, state.isLoading, focusHeld) {
        if (!restore || state.isLoading || focusHeld) return@LaunchedEffect
        // Back from the player is another visit.
        removed = emptySet()
        withFrameNanos { }
        if (!focus.enter()) column.focus()
        onRestored()
    }
    DisposableEffect(onEntryHook) {
        onEntryHook?.invoke { column.focus() || focus.enter() }
        onDispose { onEntryHook?.invoke(null) }
    }
    BackHandler(enabled = focus.inContent) { column.focus() }

    // What lies over Home. The focus returns to the item it came from.
    val pages = remember { HomeTitlePages() }
    var menu by remember { mutableStateOf<ChannelMenu?>(null) }
    var details by remember { mutableStateOf<ChannelMenu?>(null) }
    var detailsAhead by remember { mutableStateOf<DayList?>(null) }
    val covered = pages.open || menu != null || details != null
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (covered) wasCovered = true
        else if (wasCovered) {
            wasCovered = false
            withFrameNanos { }
            withFrameNanos { }
            focus.enter()
        }
    }

    LaunchedEffect(previewEnabled) { vm.setPreviewEnabled(previewEnabled) }
    // Somebody new has the welcome card at the top, and nothing to show large yet.
    val hasStage = sections.isNotEmpty() && sections.first() !is HomeSection.Welcome
    // Read by the stage itself, so a step along a row does not draw the whole screen again.
    val stage = rememberHomeStage(vm, enabled = !covered, plays = { focus.inContent }) {
        val spot = focus.spot
        when {
            !hasStage -> null
            focus.inContent && spot != null -> sections.firstOrNull { it.id == spot.section }?.let { it.stageItem(it.keys.indexOf(spot.key)) }
            // The focus comes back to where it was.
            covered || restore || focus.isArriving -> null
            else -> sections.first().stageItem(0)
        }
    }

    val unavailable = stringResource(R.string.home_trending_unavailable)
    // Where the card for someone without favourites leads: the groups they chose, else everything.
    val start = remember(rail) { preferredLanding(rail, hasFavourites = false)?.let { key -> rail.firstOrNull { it.key == key } } }
    val actions = rememberHomeActions(HomeActions(
        onWatch = { channel, among, key -> onPlayChannel(channel.id, among, key) },
        onChannelMenu = { channel, among, key -> menu = ChannelMenu(channel, among, key) },
        onChoose = { onOpenGroup(start?.key ?: LiveKey.All) },
        onKeepWatching = { item ->
            when (item) {
                is HeroItem.MovieHero -> onPlayMovie(item.movie.id, item.positionMs)
                is HeroItem.SeriesHero -> onPlayEpisode(item.series.id, item.episode.id, item.positionMs)
                is HeroItem.LiveHero -> onPlayChannel(item.channel.id, state.recentLive, LiveKey.History)
            }
        },
        onMatch = onOpenMatch,
        onContinue = { row, item ->
            if (row == HomeRow.CONTINUE_MOVIES) onPlayMovie(item.sourceItemId, item.positionMs) else onPlayEpisode(0L, item.targetItemId, item.positionMs)
        },
        onMovie = onOpenMovie,
        onSeries = { onOpenSeries(it, false) },
        onNewEpisode = { onOpenSeries(it.series, true) },
        onTitle = { item ->
            onActivateTrending(item) {
                toast.show(unavailable)
                vm.refresh()
            }
        },
        onTitleMenu = { pages.menu = it },
    ))
    val facts = remember(now, onNow, favoriteChannels, removed) { HomeChannelFacts(now, onNow, favoriteChannels, removed) }
    val titles = rememberShownTitles()
    val startName = start?.displayLabel()?.let { label -> remember(label) { ProviderTags.parse(label).name } }
    // Of the group whose channels are on screen, which is the old one until those of another are read.
    val groupTitle = remember(rail, groupChannels?.group) { rail.firstOrNull { it.key == groupChannels?.group } }?.let { homeGroupTitle(it) }

    Box(modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) onChildFocused() }) {
        if (hasStage) HomeScene(stage)
        HomeGroupColumn(
            vm = liveVm, column = column, groups = rail, counted = !state.isLoading,
            onOpenGroup = onOpenGroup, onRight = { focus.enter() }, toast = toast,
        )
        HomeHeader(vm, Modifier.padding(start = StageFrame.Main))
        if (hasStage) HomeStageText(stage, facts, Modifier.padding(start = StageFrame.Main))
        when {
            sections.isNotEmpty() -> HomePage(focus, top = if (hasStage) homeRowsTop() else StageFrame.BodyTop - 4.mpx, onStart = { column.focus() }) {
                itemsIndexed(sections, key = { _, section -> section.id }, contentType = { _, section -> section::class }) { i, section ->
                    HomeSectionView(
                        section, focus, actions,
                        facts = if (section.usesFacts) facts else null,
                        titles = titles,
                        backdrops = backdrops,
                        sportsConfig = sportsConfig,
                        favoriteTitles = favoriteTitle,
                        group = startName,
                        groupTitle = groupTitle,
                        first = firstRowFocusRequester.takeIf { i == 0 },
                    )
                }
            }
            state.isLoading -> Unit
            homeRowOrder(state.config).isEmpty() -> HomeNote(stringResource(R.string.home_no_rows), stringResource(R.string.home_enable_rows))
            else -> HomeNote(stringResource(R.string.home_start_watching), stringResource(R.string.home_continue_empty))
        }
        HomeHints(column, focus, sections, Modifier.padding(start = StageFrame.Main))
    }

    menu?.let { open ->
        val channel = open.channel
        val favorite = channel.id in favoriteChannels
        val ahead = if (onPlayCatchup == null) null else rememberDayAhead(koinViewModel<EpgViewModel>(), channel, startMs = null)
        HomeChannelMenu(
            channel = channel,
            onNow = onNow(channel),
            favorite = favorite,
            onFavorite = {
                sayFavourite(shownChannelName(channel.name), !favorite)
                removed = if (favorite) removed + channel.id else removed - channel.id
                liveVm.toggleFavorite(channel)
                menu = null
            },
            onDetails = if (onPlayCatchup == null) null else { { menu = null; detailsAhead = ahead?.value; details = open } },
            onHide = {
                liveVm.hideChannel(channel)
                hidden = hidden + channel.id
                menu = null
            },
            onDismiss = { menu = null },
        )
    }
    details?.let { open ->
        ProgrammeDayPage(
            vm = koinViewModel<EpgViewModel>(),
            channel = open.channel,
            showNumber = LocalShowChannelNumbers.current,
            focusStartMs = null,
            onWatch = { details = null; onPlayChannel(open.channel.id, open.among, open.key) },
            onPlayFromStart = { programme -> onPlayCatchup?.invoke(open.channel, programme) },
            onDismiss = { details = null; detailsAhead = null },
            ahead = detailsAhead,
        )
    }
    HomeTitlePages(
        pages, vm, movieVm, seriesVm, favoriteTitle, toast,
        onAllVersions = { onOpenTrendingSearch(it.snapshot.canonicalTitle) },
    )
    InAppToast(toast)
}

/** The channel a menu or page is open for, the channels it is zapped through with, and the list they come from. */
private class ChannelMenu(val channel: ChannelEntity, val among: List<ChannelEntity>, val key: LiveKey?)

/** "Dutch channels, on now", or with the name of the group where it is a favourite group of the user. */
@Composable
private fun homeGroupTitle(group: LiveRailItem): String {
    val locale = Locale.current.platformLocale
    val section = group.section
    return if (section is GroupSection.Language) stringResource(R.string.home_language_on_now, remember(section, locale) { GroupLanguage.label(section.code, locale) })
    else group.displayLabel().let { label -> stringResource(R.string.home_group_on_now, remember(label) { ProviderTags.parse(label).name }) }
}

/** The day, and how far a playlist is that still loads: the rows below fill up while it does. */
@Composable
private fun HomeHeader(vm: HomeViewModel, modifier: Modifier) {
    val loading by vm.libraryLoadingTitles.collectAsStateWithLifecycle()
    val day = rememberBestDateFormatter(HOME_DAY)
    StageHeader(
        title = day(rememberMinuteClock()),
        count = if (loading > 0) pluralStringResource(R.plurals.home_library_loading, loading, formatCount(loading)) else null,
        modifier = modifier,
    )
}

/** The scrolling part. It starts left of the headings by the room the focus fill of a tile takes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomePage(focus: HomeFocus, top: Dp, onStart: () -> Unit, content: LazyListScope.() -> Unit) {
    val direction = LocalLayoutDirection.current
    // Home can go while an item has the focus; then nothing in it has.
    DisposableEffect(focus) { onDispose { focus.inContent = false } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides StillPage) {
        LazyColumn(
            state = focus.list,
            contentPadding = PaddingValues(bottom = HomeFocus.AFTER_LAST.mpx),
            modifier = Modifier
                .padding(start = StageFrame.Main - StageFrame.RowInset, top = top, bottom = StageFrame.BodyBottom)
                .fillMaxSize()
                .onFocusChanged { focus.inContent = it.hasFocus }
                .onPreviewKeyEvent { focus.onKey(it, direction, onStart) }
                .inTurns(focus.list, first = HomeSize.HEADING.mpx, step = HomeSize.TILE_HEIGHT.mpx),
            content = content,
        )
    }
}

/** Said instead of the rows when there are none. */
@Composable
private fun HomeNote(title: String, text: String) {
    Column(
        Modifier.padding(start = StageFrame.Main, top = StageFrame.BodyTop, end = StageFrame.End),
        verticalArrangement = Arrangement.spacedBy(12.mpx),
    ) {
        Text(title, style = stageText(36, 700), color = StageColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(text, style = stageText(28, 500).copy(lineHeight = 40.mpxSp), color = StageColors.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** The keys of whatever has the focus. Apart from the screen, because they change with every step. */
@Composable
private fun BoxScope.HomeHints(column: GroupColumnState, focus: HomeFocus, sections: List<HomeSection>, modifier: Modifier) {
    val direction = LocalLayoutDirection.current
    val ok = stringResource(R.string.common_ok)
    val hold = stringResource(R.string.content_key_hold_ok)
    val right = HorizontalDirection.END.arrow(direction)
    val groups = stringResource(R.string.content_live_groups)
    // Derived so Left/Right within one row does not recompose the hint line.
    val focusedSection by remember(focus) { derivedStateOf { focus.spot?.section } }
    val hints = when {
        column.hasFocus -> groupColumnHints(column).let { it.dropLast(1) + (right to stringResource(R.string.home_key_back)) + it.last() }
        focus.inContent -> {
            val section = sections.firstOrNull { it.id == focusedSection }
            val press = when (section) {
                is HomeSection.Channels, is HomeSection.Group -> R.string.content_key_watch
                is HomeSection.Welcome -> R.string.home_key_choose
                is HomeSection.KeepWatching, is HomeSection.Continue -> R.string.home_row_keep_watching
                else -> R.string.settings_key_open
            }
            listOfNotNull(
                ok to stringResource(press),
                when (section) {
                    is HomeSection.Channels, is HomeSection.Group -> hold to stringResource(R.string.home_key_more)
                    is HomeSection.Titles -> hold to stringResource(R.string.content_key_options)
                    else -> null
                },
                HorizontalDirection.START.arrow(direction) to groups,
            )
        }
        else -> listOf(ok to stringResource(R.string.settings_key_open), right to groups)
    }
    StageHintLine(hints, modifier)
}

/** "Monday, December 28", as the user's language writes it. */
internal const val HOME_DAY = "EEEEdMMMM"
