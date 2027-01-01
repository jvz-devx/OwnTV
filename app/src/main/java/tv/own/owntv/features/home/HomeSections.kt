package tv.own.owntv.features.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.core.database.dao.TrendingDao
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.home.HeroItem
import tv.own.owntv.core.home.TrendingHomeItem
import tv.own.owntv.core.home.homeKey
import tv.own.owntv.core.launcher.LauncherContinuationItem
import tv.own.owntv.core.launcher.LauncherContinuationKind
import tv.own.owntv.core.launcher.LauncherDeepLink
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.metadata.MetadataImages
import tv.own.owntv.core.model.HomeLiveRowMode
import tv.own.owntv.core.model.HomeRow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.core.sports.SportsConfig
import tv.own.owntv.core.sports.model.Match
import tv.own.owntv.features.episodes.SeriesNews
import tv.own.owntv.features.episodes.newEpisodesLabel
import tv.own.owntv.features.sports.MatchCard
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.stage.PosterLabel
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.PosterImage
import tv.own.owntv.ui.stage.StagePoster
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.theme.mpx
import java.util.Locale

/** What Home shows under one heading. */
internal sealed class HomeSection(val id: String) {
    abstract val keys: List<String>

    /** True only for sections that read live channel facts or the minute clock. */
    open val usesFacts: Boolean get() = false

    /** In place of the favourites, while there are none. */
    class Welcome : HomeSection(HomeRow.FAVORITE_CHANNELS.name) {
        override val keys = listOf("choose")
        override fun equals(other: Any?): Boolean = other is Welcome
        override fun hashCode(): Int = id.hashCode()
    }

    data class Channels(val row: HomeRow, val channels: List<ChannelEntity>, val withProgramme: Boolean) : HomeSection(row.name) {
        override val usesFacts: Boolean get() = true
        override val keys: List<String> by lazy { channels.map { it.id.toString() } }
    }

    data class Group(val shown: HomeGroupChannels, val channels: List<ChannelEntity>) : HomeSection("GROUP") {
        override val usesFacts: Boolean get() = true
        override val keys: List<String> by lazy { channels.map { it.id.toString() } }
    }

    data class KeepWatching(val items: List<HeroItem>) : HomeSection(HomeRow.HERO.name) {
        override val usesFacts: Boolean get() = true
        override val keys: List<String> by lazy { items.map { it.homeKey } }
    }

    /** Series the user follows that have a new episode. Not a row of core, so it has a name of its own. */
    data class NewEpisodes(val items: List<SeriesNews>) : HomeSection("NEW_EPISODES") {
        override val keys: List<String> by lazy { items.map { it.series.id.toString() } }
    }

    data class Sports(val matches: List<Match>) : HomeSection(HomeRow.LIVE_SPORTS.name) {
        override val usesFacts: Boolean get() = true
        override val keys: List<String> by lazy { matches.map { it.key } }
    }

    data class Continue(val row: HomeRow, val items: List<LauncherContinuationItem>) : HomeSection(row.name) {
        override val keys: List<String> by lazy { items.map { it.stableKey } }
    }

    data class Movies(val items: List<MovieEntity>) : HomeSection(HomeRow.FAVORITE_MOVIES.name) {
        override val keys: List<String> by lazy { items.map { it.id.toString() } }
    }

    /** [fresh]: how many new episodes a series has. */
    data class Series(val items: List<SeriesEntity>, val fresh: Map<Long, Int>) : HomeSection(HomeRow.FAVORITE_SERIES.name) {
        override val keys: List<String> by lazy { items.map { it.id.toString() } }
    }

    /** Trending and the other lists of TMDB. */
    data class Titles(val row: HomeRow, val items: List<TrendingHomeItem>) : HomeSection(row.name) {
        override val keys: List<String> by lazy { items.map { it.stableKey } }
    }
}

/** Keeps the previous section instance where the newly built one is equal, so unchanged rows skip recomposing. */
internal fun reuseEqualSections(previous: List<HomeSection>, next: List<HomeSection>): List<HomeSection> {
    if (previous.isEmpty() || next.isEmpty()) return next
    val byId = previous.associateBy { it.id }
    return next.map { section -> byId[section.id]?.takeIf { it == section } ?: section }
}

/**
 * The sections to draw, in order, without the ones that have nothing in them. The favourites are the exception:
 * without any, they say how to add one. [favourites] are the ones to show, with those taken away on this visit.
 * The channels of [group] that are among them are not shown a second time, nor is a film or episode that Keep
 * watching shows further up.
 *
 * New episodes stand right under Keep watching, also when that is switched off. An episode that is in both is only
 * shown as new, because that says more: nothing of it was watched yet.
 */
internal fun homeSections(
    state: HomeUiState,
    favourites: List<ChannelEntity>,
    group: HomeGroupChannels?,
    matches: List<Match>,
    hidden: Set<Long>,
): List<HomeSection> {
    val rows = homeRowOrder(state.config)
    val news = state.news?.takeIf { it.rowOn }?.items.orEmpty().take(NEW_EPISODES)
    val fresh = news.mapTo(HashSet()) { it.episodeId }
    val shown = if (news.isEmpty()) state else state.copy(
        heroItems = besideNews(state.heroItems, fresh) { it.continuation?.nextEpisodeId },
        continueSeries = besideNews(state.continueSeries, fresh) { it.nextEpisodeId },
    )
    val kept = shown.heroItems.mapNotNullTo(HashSet()) { it.continuation?.stableKey }
    return homeRowOrder(state.config.copy(hidden = emptySet())).flatMap { row ->
        val own = if (row in rows) homeSectionsOf(row, rows, kept, shown, favourites, group, matches, hidden) else emptyList()
        if (row == HomeRow.HERO && news.isNotEmpty()) own + HomeSection.NewEpisodes(news) else own
    }
}

/** The episode to start when the last one was watched to the end. Null for one the user began, and for a film. */
private val LauncherContinuationItem.nextEpisodeId: Long?
    get() = targetItemId.takeIf { kind == LauncherContinuationKind.EPISODE && positionMs <= 0 }

/** What the row [row] of Home shows. [kept] is what Keep watching has. */
private fun homeSectionsOf(
    row: HomeRow,
    rows: List<HomeRow>,
    kept: Set<String>,
    state: HomeUiState,
    favourites: List<ChannelEntity>,
    group: HomeGroupChannels?,
    matches: List<Match>,
    hidden: Set<Long>,
): List<HomeSection> {
    fun continued(from: List<LauncherContinuationItem>) =
        beyondKeepWatching(rows, row, from, kept, LauncherContinuationItem::stableKey).takeIf { it.isNotEmpty() }?.let { HomeSection.Continue(row, it) }
    fun channels(from: List<ChannelEntity>, mode: HomeLiveRowMode) =
        from.filter { it.id !in hidden }.takeIf { it.isNotEmpty() }?.let { HomeSection.Channels(row, it, mode == HomeLiveRowMode.ON_NOW) }
    return when (row) {
        HomeRow.FAVORITE_CHANNELS -> listOf(
            channels(favourites, state.config.favoriteLiveMode) ?: HomeSection.Welcome(),
            group?.let { besideFavourites(it.channels, hidden + favourites.map(ChannelEntity::id), GROUP_CHANNELS, ChannelEntity::id) }
                ?.takeIf { it.isNotEmpty() }?.let { HomeSection.Group(group, it) },
        )
        HomeRow.RECENT_CHANNELS -> listOf(channels(state.recentLive, state.config.recentLiveMode))
        HomeRow.HERO -> listOf(state.heroItems.takeIf { it.isNotEmpty() }?.let(HomeSection::KeepWatching))
        HomeRow.LIVE_SPORTS -> listOf(matches.takeIf { it.isNotEmpty() }?.let(HomeSection::Sports))
        HomeRow.CONTINUE_MOVIES -> listOf(continued(state.continueMovies))
        HomeRow.CONTINUE_SERIES -> listOf(continued(state.continueSeries))
        HomeRow.FAVORITE_MOVIES -> listOf(state.favoriteMovies.takeIf { it.isNotEmpty() }?.let(HomeSection::Movies))
        HomeRow.FAVORITE_SERIES -> listOf(state.favoriteSeries.takeIf { it.isNotEmpty() }?.let { HomeSection.Series(it, state.news?.counts.orEmpty()) })
        // A handful of titles is no trend, so the row waits until there are enough.
        HomeRow.TRENDING -> listOf(state.trendingItems.takeIf { it.size >= TrendingDao.MIN_ELIGIBLE_ITEMS }?.let { HomeSection.Titles(row, it) })
        HomeRow.TMDB_POPULAR, HomeRow.TMDB_TOP_RATED, HomeRow.TMDB_NEW ->
            listOf(state.tmdbRows[row]?.takeIf { it.isNotEmpty() }?.let { HomeSection.Titles(row, it) })
    }.filterNotNull()
}

/** The film or episode of a Keep watching tile as the rows to continue have it. A channel is in neither. */
internal val HeroItem.continuation: LauncherContinuationItem?
    get() = when (this) {
        is HeroItem.MovieHero -> item
        is HeroItem.SeriesHero -> item
        is HeroItem.LiveHero -> null
    }

/** The section as the D-pad sees it. */
internal val HomeSection.shape: HomeShape
    get() {
        fun row(width: Float, gap: Float, height: Float, lead: Float = 0f) =
            HomeShape(id, keys, width, gap, HomeSize.HEADING + height + HomeSize.SECTION_GAP, lead = lead)
        return when (this) {
            is HomeSection.Welcome -> row(HomeSize.TILE, 0f, HomeSize.WELCOME + 8f)
            is HomeSection.KeepWatching -> row(HomeSize.TILE, HomeSize.TILE_GAP, HomeSize.TILE_HEIGHT)
            is HomeSection.Channels -> row(HomeSize.TILE, HomeSize.TILE_GAP, HomeSize.CHANNEL_HEIGHT)
            is HomeSection.Group -> {
                val lines = (keys.size + GRID_COLUMNS - 1) / GRID_COLUMNS
                row(HomeSize.CELL, HomeSize.CELL_GAP, lines * (HomeSize.CELL_HEIGHT + HomeSize.CELL_LINE_GAP)).copy(columns = GRID_COLUMNS)
            }
            is HomeSection.Sports -> row(HomeSize.MATCH, HomeSize.MATCH_GAP, HomeSize.MATCH_HEIGHT, lead = HomeSize.INSET)
            is HomeSection.NewEpisodes, is HomeSection.Continue, is HomeSection.Movies, is HomeSection.Series, is HomeSection.Titles ->
                row(HomeSize.POSTER, HomeSize.POSTER_GAP, HomeSize.POSTER_HEIGHT, lead = HomeSize.INSET)
        }
    }

private const val GRID_COLUMNS = 3

/** Two lines of the grid. */
private const val GROUP_CHANNELS = 2 * GRID_COLUMNS

/** As many series as the row of new episodes has. The others have their label in Series. */
private const val NEW_EPISODES = 20

/** What a channel tile says besides its name. */
@Stable
internal class HomeChannelFacts(
    val now: Long,
    val onNow: (ChannelEntity) -> OnNow?,
    val favorites: Set<Long>,
    /** Favourites taken away on this visit: still in their row, with an empty heart. */
    val removed: Set<Long>,
)

/** What OK, holding OK and Menu do on the items of Home. */
@Stable
internal class HomeActions(
    val onWatch: (channel: ChannelEntity, among: List<ChannelEntity>, key: LiveKey?) -> Unit,
    val onChannelMenu: (channel: ChannelEntity, among: List<ChannelEntity>, key: LiveKey?) -> Unit,
    val onChoose: () -> Unit,
    val onKeepWatching: (HeroItem) -> Unit,
    val onMatch: (Match) -> Unit,
    val onContinue: (HomeRow, LauncherContinuationItem) -> Unit,
    val onMovie: (MovieEntity) -> Unit,
    val onSeries: (SeriesEntity) -> Unit,
    val onNewEpisode: (SeriesNews) -> Unit,
    val onTitle: (TrendingHomeItem) -> Unit,
    val onTitleMenu: (TrendingHomeItem) -> Unit,
)

/** One object for as long as Home is shown, so a new [current] draws no tile again. Each call goes to the newest. */
@Composable
internal fun rememberHomeActions(current: HomeActions): HomeActions {
    val newest by rememberUpdatedState(current)
    return remember {
        HomeActions(
            onWatch = { channel, among, key -> newest.onWatch(channel, among, key) },
            onChannelMenu = { channel, among, key -> newest.onChannelMenu(channel, among, key) },
            onChoose = { newest.onChoose() },
            onKeepWatching = { newest.onKeepWatching(it) },
            onMatch = { newest.onMatch(it) },
            onContinue = { row, item -> newest.onContinue(row, item) },
            onMovie = { newest.onMovie(it) },
            onSeries = { newest.onSeries(it) },
            onNewEpisode = { newest.onNewEpisode(it) },
            onTitle = { newest.onTitle(it) },
            onTitleMenu = { newest.onTitleMenu(it) },
        )
    }
}

/**
 * One section: its heading and its items. [first] is the way down from the pills at the top of the screen; it
 * is given to the first section and leads to the item that was focused there last.
 */
@Composable
internal fun HomeSectionView(
    section: HomeSection,
    focus: HomeFocus,
    actions: HomeActions,
    facts: HomeChannelFacts?,
    titles: ShownTitles,
    backdrops: State<Map<String, String>>,
    sportsConfig: SportsConfig,
    favoriteTitles: (TrendingHomeItem) -> Boolean,
    group: String?,
    groupTitle: String?,
    first: FocusRequester?,
) {
    val line = focus.line(section.id)
    @Composable
    fun item(index: Int): Modifier {
        val base = Modifier.homeItem(focus, section.id, section.keys[index])
        if (first == null) return base
        // Derived per tile so stepping left or right in the first row recomposes only the two tiles that changed.
        val isLast by remember(line, index) { derivedStateOf { index == line.last } }
        return if (isLast) base.focusRequester(first) else base
    }

    Column(Modifier.fillMaxWidth().padding(bottom = HomeSize.SECTION_GAP.mpx)) {
        when (section) {
            is HomeSection.Welcome -> {
                HomeHeading(stringResource(R.string.home_favorites_on_now))
                WelcomeCard(
                    group, actions.onChoose, buttonModifier = item(0),
                    modifier = Modifier.padding(start = HomeSize.INSET.mpx, end = 64.mpx, top = 4.mpx, bottom = 4.mpx),
                )
            }
            is HomeSection.Channels -> {
                val channelFacts = checkNotNull(facts)
                HomeHeading(
                    if (section.row == HomeRow.FAVORITE_CHANNELS && section.withProgramme) stringResource(R.string.home_favorites_on_now)
                    else section.row.displayTitle(),
                )
                val key = if (section.row == HomeRow.FAVORITE_CHANNELS) LiveKey.Favorites else LiveKey.History
                HomeItemRow(section, line, section.channels) { i, channel ->
                    val programme = if (section.withProgramme) channelFacts.onNow(channel) else null
                    val menu = { actions.onChannelMenu(channel, section.channels, key) }
                    ChannelTile(
                        channel = channel,
                        line = programme?.title,
                        progress = programme?.progress(channelFacts.now),
                        onClick = { actions.onWatch(channel, section.channels, key) },
                        onLongClick = menu,
                        // In the row of favourites only the exception needs a mark.
                        favorite = if (section.row == HomeRow.FAVORITE_CHANNELS) false.takeIf { channel.id in channelFacts.removed } else true.takeIf { channel.id in channelFacts.favorites },
                        modifier = item(i).menuKey(menu),
                    )
                }
            }
            is HomeSection.Group -> {
                val channelFacts = checkNotNull(facts)
                HomeHeading(groupTitle.orEmpty())
                Column(verticalArrangement = Arrangement.spacedBy(HomeSize.CELL_LINE_GAP.mpx)) {
                    section.channels.chunked(GRID_COLUMNS).forEachIndexed { r, cells ->
                        Row(horizontalArrangement = Arrangement.spacedBy(HomeSize.CELL_GAP.mpx)) {
                            cells.forEachIndexed { c, channel ->
                                val menu = { actions.onChannelMenu(channel, section.shown.all, section.shown.group) }
                                ChannelCell(
                                    channel = channel,
                                    line = channelFacts.onNow(channel)?.title,
                                    favorite = true.takeIf { channel.id in channelFacts.favorites },
                                    onClick = { actions.onWatch(channel, section.shown.all, section.shown.group) },
                                    onLongClick = menu,
                                    modifier = item(r * GRID_COLUMNS + c).menuKey(menu),
                                )
                            }
                        }
                    }
                }
            }
            is HomeSection.KeepWatching -> {
                val channelFacts = checkNotNull(facts)
                HomeHeading(HomeRow.HERO.displayTitle())
                HomeItemRow(section, line, section.items) { i, item ->
                    HomeTile(
                        name = when (item) {
                            is HeroItem.MovieHero -> titles.headline(item.item.title).withoutYear()
                            is HeroItem.SeriesHero -> titles.headline(item.series.name).withoutYear()
                            is HeroItem.LiveHero -> item.channel.shownName()
                        },
                        line = keepWatchingLine(item, channelFacts.now),
                        progress = item.durationMs.takeIf { it > 0 }?.let { item.positionMs.toFloat() / it },
                        onClick = { actions.onKeepWatching(item) },
                        modifier = item(i),
                    ) { KeepWatchingPicture(item, backdrops.value[item.homeKey], titles) }
                }
            }
            is HomeSection.NewEpisodes -> {
                HomeHeading(stringResource(R.string.home_row_new_episodes))
                HomeItemRow(section, line, section.items) { i, news ->
                    HomePoster(
                        titles.of(news.series.name), news.series.posterUrl, PosterTitle.series(news.series), onClick = { actions.onNewEpisode(news) }, modifier = item(i),
                        line = stringResource(R.string.content_season_episode, news.season, news.number),
                        label = newEpisodesLabel(news.count),
                    )
                }
            }
            is HomeSection.Sports -> {
                val channelFacts = checkNotNull(facts)
                HomeHeading(HomeRow.LIVE_SPORTS.displayTitle())
                HomeItemRow(section, line, section.matches) { i, match ->
                    val open = { actions.onMatch(match) }
                    MatchCard(
                        match, featured = false, config = sportsConfig, now = channelFacts.now, reminded = false,
                        onClick = open, onPlay = open, onHold = open, modifier = item(i),
                    )
                }
            }
            is HomeSection.Continue -> {
                HomeHeading(section.row.displayTitle())
                HomeItemRow(section, line, section.items) { i, item ->
                    HomePoster(
                        titles.of(item.title), item.posterUrl, remember(item) { item.posterTitle() }, onClick = { actions.onContinue(section.row, item) }, modifier = item(i),
                        progress = item.durationMs.takeIf { it > 0 }?.let { item.positionMs.toFloat() / it },
                    )
                }
            }
            is HomeSection.Movies -> {
                HomeHeading(HomeRow.FAVORITE_MOVIES.displayTitle())
                HomeItemRow(section, line, section.items) { i, movie ->
                    HomePoster(titles.of(movie.name), movie.posterUrl, PosterTitle.movie(movie), onClick = { actions.onMovie(movie) }, modifier = item(i))
                }
            }
            is HomeSection.Series -> {
                HomeHeading(HomeRow.FAVORITE_SERIES.displayTitle())
                HomeItemRow(section, line, section.items) { i, series ->
                    HomePoster(
                        titles.of(series.name), series.posterUrl, PosterTitle.series(series), onClick = { actions.onSeries(series) }, modifier = item(i),
                        label = newEpisodesLabel(section.fresh[series.id]),
                    )
                }
            }
            is HomeSection.Titles -> {
                HomeHeading(section.row.displayTitle())
                HomeItemRow(section, line, section.items) { i, title ->
                    val menu = { actions.onTitleMenu(title) }
                    HomePoster(
                        titles.of(title.name), title.poster, title.posterTitle, onClick = { actions.onTitle(title) }, onLongClick = menu,
                        rating = title.snapshot.rating?.let { String.format(Locale.getDefault(), "%.1f", it) },
                        favorite = favoriteTitles(title),
                        modifier = item(i).menuKey(menu),
                    )
                }
            }
        }
    }
}

/** A row that scrolls sideways, moving no further than the focused item needs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> HomeItemRow(section: HomeSection, line: HomeLine, items: List<T>, item: @Composable (index: Int, item: T) -> Unit) {
    val shape = remember(section) { section.shape }
    val density = LocalDensity.current
    val scroll = remember(density, shape.lead) {
        with(density) { RowScroll(lead = shape.lead.mpx.toPx(), trail = (HomeSize.ROW_END + shape.lead).mpx.toPx()) }
    }
    val poster = shape.width == HomeSize.POSTER
    CompositionLocalProvider(LocalBringIntoViewSpec provides scroll) {
        LazyRow(
            state = line.list,
            horizontalArrangement = Arrangement.spacedBy(shape.gap.mpx),
            contentPadding = PaddingValues(
                start = shape.lead.mpx, end = (HomeSize.ROW_END + shape.lead).mpx,
                // The focus fill of a poster reaches past its picture and title.
                top = if (poster) 12.mpx else 0.mpx, bottom = if (poster) 10.mpx else 0.mpx,
            ),
            modifier = Modifier.fillMaxWidth()
                .inTurns(line.list, first = shape.width.mpx, step = (shape.width + shape.gap).mpx, orientation = Orientation.Horizontal),
        ) {
            itemsIndexed(items, key = { i, _ -> section.keys[i] }) { i, value -> item(i, value) }
        }
    }
}

@Composable
private fun HomePoster(
    title: String,
    url: String?,
    posterTitle: PosterTitle?,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
    rating: String? = null,
    favorite: Boolean = false,
    progress: Float? = null,
    line: String? = null,
    label: PosterLabel? = null,
) {
    StagePoster(
        title = title, onClick = onClick, onLongClick = onLongClick,
        width = HomeSize.POSTER.mpx, height = HomeSize.POSTER_PICTURE.mpx,
        compact = true, rating = rating, favorite = favorite, progress = progress, line = line, label = label,
        artworkUsesFocusPalette = false, modifier = modifier,
    ) { PosterImage(url, posterTitle, Modifier.fillMaxSize()) { tv.own.owntv.ui.components.TitleCover(title) } }
}

/** The Menu key opens the same menu as holding OK. */
@Composable
private fun Modifier.menuKey(open: () -> Unit): Modifier {
    val latest by rememberUpdatedState(open)
    val onKey = remember {
        { e: KeyEvent ->
            (e.key == Key.Menu && e.type == KeyEventType.KeyDown).also { if (it && e.nativeKeyEvent.repeatCount == 0) latest() }
        }
    }
    return onPreviewKeyEvent(onKey)
}

internal val TrendingHomeItem.name: String
    get() = when (this) {
        is TrendingHomeItem.Movie -> movie.name
        is TrendingHomeItem.Series -> series.name
    }

internal val TrendingHomeItem.id: Long
    get() = when (this) {
        is TrendingHomeItem.Movie -> movie.id
        is TrendingHomeItem.Series -> series.id
    }

/** The playlist's own, else the one that came with the list of what is popular. */
internal val TrendingHomeItem.poster: String?
    get() = when (this) {
        is TrendingHomeItem.Movie -> movie.posterUrl
        is TrendingHomeItem.Series -> series.posterUrl
    }?.takeIf { it.isNotBlank() } ?: MetadataImages.poster(snapshot.posterPath)

internal val TrendingHomeItem.posterTitle: PosterTitle
    get() = when (this) {
        is TrendingHomeItem.Movie -> PosterTitle.movie(movie)
        is TrendingHomeItem.Series -> PosterTitle.series(series)
    }

/**
 * What a missing poster is looked up with. The title of an item can be that of an episode, or one the user
 * gave it. Its link has the name the playlist gives the film or the show.
 */
private fun LauncherContinuationItem.posterTitle(): PosterTitle? = when (val link = LauncherDeepLink.parse(playbackUri)) {
    is LauncherDeepLink.Movie -> link.name?.let { PosterTitle(MediaType.MOVIE, it, year, link.itemId) }
    is LauncherDeepLink.Episode -> link.seriesName?.let { PosterTitle(MediaType.SERIES, it, year = null, id = link.seriesItemId) }
    else -> null
}

/** "S1 · E2 · 31 min left", "1 h 05 min left", or when a channel was last watched. */
@Composable
private fun keepWatchingLine(item: HeroItem, now: Long): String? {
    val left = if (item.durationMs > 0 && item.positionMs > 0) {
        timeLeftText(((item.durationMs - item.positionMs).coerceAtLeast(0L) + 59_999L) / 60_000L)
    } else null
    return when (item) {
        is HeroItem.MovieHero -> left
        is HeroItem.SeriesHero -> listOfNotNull(
            stringResource(R.string.content_season_episode, item.episode.seasonNumber, item.episode.episodeNumber),
            left,
        ).joinToString(stringResource(R.string.content_epg_bits_separator))
        is HeroItem.LiveHero -> relativeLastWatchedLabel(item.lastEngagementAt, now)
    }
}
