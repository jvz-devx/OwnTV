package tv.own.owntv.features.more

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.EpgProgrammeEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.live.GuideSlot
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.episodes.newEpisodesLabel
import tv.own.owntv.features.home.ChannelPlate
import tv.own.owntv.features.home.shownName
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.features.vod.FoundPosterArt
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StagePoster
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** A favourite's place in the page: its type and its id there. */
internal typealias FavouriteKey = Pair<MediaType, Long>

/** What the focus is on, as far as the key hints care. [removed]: its heart was taken away. */
internal data class FavouriteSpot(val type: MediaType, val onHeart: Boolean, val removed: Boolean)

internal fun favouriteSpotOf(
    focused: FavouriteKey?,
    onCell: Boolean,
    removed: Set<FavouriteKey>,
): FavouriteSpot? = focused?.let { FavouriteSpot(it.first, onCell, it in removed) }

/** A film or show, as one kind of card. */
private data class PosterItem(val key: FavouriteKey, val name: String, val art: String?)

private val FilterTypes = listOf(null, MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
private const val POSTERS_PER_ROW = 5

/**
 * Everything the profile marked with a heart: channels as rows with what is on now, films and shows as
 * posters under them. An item whose heart is taken away stays, with an empty heart, until another tab or
 * page is opened.
 */
@Composable
internal fun FavoritesPage(
    vm: MoreCountsViewModel,
    /** Hands the Library what going into the page does. */
    setEntry: (() -> Boolean) -> Unit,
    onPlayChannel: (Long) -> Unit,
    onPlayMovie: (Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
) {
    val activeScope by vm.activeScope.collectAsStateWithLifecycle()
    val rawCounts by vm.favorites.collectAsStateWithLifecycle()
    val rawStored by vm.favouriteLists.collectAsStateWithLifecycle()
    // Refuse snapshots from another profile or an older lock state before the first composition paints them.
    val counts = if (rawCounts.matches(activeScope)) rawCounts else TypeCounts()
    val loaded = rawStored.matches(activeScope)
    val stored = if (loaded) rawStored else FavouriteLists()
    val move by vm.move.collectAsStateWithLifecycle()
    val place = vm.place.favorites
    val filter = place.tab
    val tabFocus = remember { FocusRequester() }
    val list = rememberListState(place)
    val rows = rememberRowFocus(place, list)

    // Touched here means its heart was pressed since this tab opened: it stays listed whatever the heart says.
    // Keyed on activeScope as well so a profile switch or category relock drops retained rows immediately.
    var touched by remember(filter, activeScope) { mutableStateOf(emptySet<FavouriteKey>()) }
    val removedState = remember(filter, activeScope) { mutableStateOf(emptySet<FavouriteKey>()) }
    var removed by removedState
    val touchedLive = remember(touched) { touched.filter { it.first == MediaType.LIVE }.mapTo(HashSet()) { it.second } }
    val touchedMovies = remember(touched) { touched.filter { it.first == MediaType.MOVIE }.mapTo(HashSet()) { it.second } }
    val touchedSeries = remember(touched) { touched.filter { it.first == MediaType.SERIES }.mapTo(HashSet()) { it.second } }
    val retainedRemovedLive = remember(removed) { removed.filter { it.first == MediaType.LIVE }.mapTo(HashSet()) { it.second } }

    // Cache membership merges separately from guide ticks so minute refreshes skip list and poster work.
    val shownLive = remember(filter, activeScope) { arrayOf(stored.live) }
    val shownMovies = remember(filter, activeScope) { arrayOf(stored.movies) }
    val shownSeries = remember(filter, activeScope) { arrayOf(stored.series) }
    val shownOnNow = remember(filter, activeScope) { arrayOf(stored.onNow) }
    val mergedLive = remember(stored.live, touchedLive, filter, activeScope) {
        keepListed(shownLive[0], stored.live, touchedLive) { it.id }
    }
    val mergedMovies = remember(stored.movies, touchedMovies, filter, activeScope) {
        keepListed(shownMovies[0], stored.movies, touchedMovies) { it.id }
    }
    val mergedSeries = remember(stored.series, touchedSeries, filter, activeScope) {
        keepListed(shownSeries[0], stored.series, touchedSeries) { it.id }
    }
    val mergedOnNow = remember(stored.onNow, retainedRemovedLive, filter, activeScope) {
        mergeFavouriteOnNow(shownOnNow[0], stored.onNow, retainedRemovedLive)
    }
    SideEffect {
        shownLive[0] = mergedLive
        shownMovies[0] = mergedMovies
        shownSeries[0] = mergedSeries
        shownOnNow[0] = mergedOnNow
    }
    fun toggle(key: FavouriteKey) {
        touched = touched + key
        if (key in removed) {
            removed = removed - key
            vm.addFavourite(key.first, key.second)
        } else {
            removed = removed + key
            vm.removeFavourite(key.first, key.second)
        }
    }

    // Keyed on activeScope so a profile switch or category relock drops any open menu or return target at once.
    var menu by remember(activeScope) { mutableStateOf<Pair<FavouriteKey, String>?>(null) }
    var returnTo by remember(activeScope) { mutableStateOf<FavouriteKey?>(null) }
    val activeMove = move?.takeIf { it.matches(activeScope) }
    LaunchedEffect(menu, activeMove, activeScope) {
        val target = returnTo
        if (menu == null && activeMove == null && target != null) {
            withFrameNanos { }
            // Its new place comes with the next reading of the list, and the focus goes along then.
            rows.reveal(target)
            returnTo = null
        }
    }

    val titles = rememberShownTitles()
    val newEpisodes by vm.newEpisodes.collectAsStateWithLifecycle()
    val live = remember(mergedLive, filter) { if (filter == null || filter == MediaType.LIVE) mergedLive else emptyList() }
    val posters = remember(mergedMovies, mergedSeries, filter, titles) {
        val movies = if (filter == null || filter == MediaType.MOVIE) mergedMovies.map { posterOf(it, titles) } else emptyList()
        val series = if (filter == null || filter == MediaType.SERIES) mergedSeries.map { posterOf(it, titles) } else emptyList()
        movies + series
    }
    val posterChunks = remember(posters) { posters.chunked(POSTERS_PER_ROW) }
    val keys = remember(live, posters) { live.map { MediaType.LIVE to it.id } + posters.map { it.key } }

    // Tick the guide only while the page is started and showing live rows, preserving the due deadline across tab switches.
    val latestRefreshedAt by rememberUpdatedState(stored.now)
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasVisibleLive = loaded && live.isNotEmpty()
    LaunchedEffect(hasVisibleLive, lifecycleOwner) {
        if (!hasVisibleLive) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastBaseline = latestRefreshedAt
            while (true) {
                val now = System.currentTimeMillis()
                val waitMs = remainingGuideDelayMs(maxOf(lastBaseline, latestRefreshedAt), now)
                if (waitMs > 0L) delay(waitMs)
                lastBaseline = System.currentTimeMillis()
                vm.refreshOnNow()
            }
        }
    }
    val toTabs: () -> Boolean = { runCatching { tabFocus.requestFocus() }.getOrDefault(false) }
    rows.Follow(keys, loaded = loaded, otherwise = toTabs) { favouriteItemOf(keys.indexOf(it), channels = live.size, perRow = POSTERS_PER_ROW) }
    SideEffect { setEntry { rows.enter(keys, loaded = loaded, otherwise = toTabs) } }
    // Read only inside the hint line so moving to the heart cell and back does not recompose the page.
    // Keyed on activeScope and removedState so a cold-open unready->ready transition never captures an older holder.
    val spot = remember(rows, filter, activeScope, removedState) {
        derivedStateOf { favouriteSpotOf(rows.focused, rows.onCell, removedState.value) }
    }

    val add = stringResource(R.string.content_add_favourite)
    val remove = stringResource(R.string.content_remove_favourite)
    val end = HorizontalDirection.END.arrow(LocalLayoutDirection.current)
    LibraryPageFrame(
        title = stringResource(R.string.content_category_favorites),
        count = counts.total.toString(),
        hints = emptyList(),
        hintsOf = {
            buildList {
                val on = spot.value
                add(
                    stringResource(R.string.common_ok) to when {
                        on == null -> stringResource(R.string.content_key_select)
                        on.onHeart -> if (on.removed) add else remove
                        on.type == MediaType.SERIES -> stringResource(R.string.settings_key_open)
                        else -> stringResource(R.string.content_key_watch)
                    },
                )
                if (on != null && !on.onHeart) {
                    // Beside a poster is the next poster: its heart is in the menu.
                    if (on.type == MediaType.LIVE) add(end to stringResource(R.string.library_key_heart))
                    add(stringResource(R.string.content_key_hold_ok) to stringResource(R.string.content_key_options))
                }
                add(stringResource(R.string.common_back) to stringResource(R.string.nav_library))
            }
        },
        tools = {
            LibraryTabs(
                tabs = listOf(
                    LibraryTab(stringResource(R.string.content_epg_all), counts.total),
                    LibraryTab(stringResource(R.string.common_nav_live_tv), counts.live),
                    LibraryTab(stringResource(R.string.common_nav_movies), counts.movies),
                    LibraryTab(stringResource(R.string.common_nav_series), counts.series),
                ),
                selected = FilterTypes.indexOf(filter),
                onSelect = { place.open(FilterTypes[it]) },
                focus = tabFocus,
                modifier = Modifier.onFocusChanged { if (it.hasFocus) rows.left() },
            )
        },
    ) {
        if (!loaded) return@LibraryPageFrame
        if (keys.isEmpty()) {
            LibraryNote(stringResource(R.string.more_fav_empty_title), stringResource(R.string.more_fav_empty_body))
            return@LibraryPageFrame
        }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), state = list, contentPadding = PaddingValues(bottom = 24.mpx)) {
            items(live, key = { "live" + it.id }, contentType = { "live" }) { channel ->
                val key = MediaType.LIVE to channel.id
                val favourite = key !in removed
                val name = channel.shownName()
                val programme = mergedOnNow[channel.id]?.now
                ChannelRow(
                    channel = channel,
                    name = name,
                    programme = programme,
                    now = if (programme != null) stored.now else 0L,
                    onPlay = onPlayChannel,
                    rowModifier = rows.modifier(key),
                    onLongClick = { returnTo = key; menu = key to name },
                ) { rowFocused ->
                    StageHeartCell(favourite, if (favourite) remove else add, onToggle = { toggle(key) }, visible = favourite || rowFocused, modifier = rows.cellModifier(key))
                }
            }
            if (posterChunks.isNotEmpty()) {
                if (live.isNotEmpty()) item(key = "heading") { LibraryHeading(stringResource(R.string.more_fav_movies_series)) }
                posterRows(posterChunks) { item ->
                    StagePoster(
                        title = item.name,
                        line = stringResource(if (item.key.first == MediaType.MOVIE) R.string.search_movie else R.string.search_series),
                        onClick = { if (item.key.first == MediaType.MOVIE) onPlayMovie(item.key.second) else onOpenSeries(item.key.second) },
                        onLongClick = { returnTo = item.key; menu = item.key to item.name },
                        width = 223.mpx, height = 317.mpx,
                        favorite = item.key !in removed,
                        label = if (item.key.first == MediaType.SERIES) newEpisodesLabel(newEpisodes[item.key.second]) else null,
                        artworkUsesFocusPalette = false,
                        modifier = rows.modifier(item.key),
                    ) {
                        FoundPosterArt(item.key.second, isSeries = item.key.first == MediaType.SERIES, item.art, item.name)
                    }
                }
            }
        }
    }

    visibleMenuTarget(menu, activeScope, keys)?.let { (key, name) ->
        val favourite = key !in removed
        LibraryMenu(name, onDismiss = { menu = null }) { first ->
            StagePopupOption(
                if (favourite) remove else add, onClick = { toggle(key); menu = null }, modifier = first,
                leading = { StagePopupIcon(OwnTVIcon.FAVORITE) },
            )
            // An item without its heart has no place in the order any more.
            if (favourite) {
                StagePopupOption(
                    stringResource(R.string.content_move), onClick = { menu = null; vm.startMove(key.first, key.second) },
                    leading = { StagePopupIcon(OwnTVIcon.MOVE) },
                )
            }
        }
    }
    activeMove?.let { m ->
        MoveOrderOverlay(
            title = stringResource(R.string.content_move),
            // Channels are named without their tags already.
            itemNames = if (m.type == MediaType.LIVE) m.names else m.names.map(titles::of),
            activeIndex = m.index,
            onMove = vm::move,
            onCommit = vm::commitMove,
            onCancel = vm::cancelMove,
        )
    }
}

private const val ON_NOW_REFRESH_MS = 60_000L

/** Remaining milliseconds until the next guide refresh is due, or 0 when overdue. */
internal fun remainingGuideDelayMs(
    lastRefreshedMs: Long,
    nowMs: Long,
    intervalMs: Long = ON_NOW_REFRESH_MS,
): Long {
    if (lastRefreshedMs <= 0L) return intervalMs
    val elapsed = (nowMs - lastRefreshedMs).coerceAtLeast(0L)
    return (intervalMs - elapsed).coerceAtLeast(0L)
}

/** Keeps a saved long-press menu visible only while the current access scope is ready and still includes its row. */
internal fun visibleMenuTarget(
    menu: Pair<FavouriteKey, String>?,
    activeScope: LibraryScope,
    visibleKeys: List<FavouriteKey>,
): Pair<FavouriteKey, String>? =
    menu?.takeIf { activeScope.ready && it.first in visibleKeys }

/**
 * Uses [fresh] guide slots for every current channel so ended programmes clear when [GuideReader]
 * omits them, keeping [previous] slots only for channels deliberately retained after unfavoriting.
 */
internal fun mergeFavouriteOnNow(
    previous: Map<Long, GuideSlot>,
    fresh: Map<Long, GuideSlot>,
    retainedRemovedLiveIds: Set<Long>,
): Map<Long, GuideSlot> {
    if (retainedRemovedLiveIds.isEmpty() || previous.isEmpty()) return fresh
    var merged: HashMap<Long, GuideSlot>? = null
    for (id in retainedRemovedLiveIds) {
        if (id !in fresh) {
            val kept = previous[id] ?: continue
            if (merged == null) merged = HashMap(fresh)
            merged[id] = kept
        }
    }
    return merged ?: fresh
}

private fun posterOf(movie: MovieEntity, titles: ShownTitles) = PosterItem(MediaType.MOVIE to movie.id, titles.of(movie.name), movie.posterUrl)
private fun posterOf(series: SeriesEntity, titles: ShownTitles) = PosterItem(MediaType.SERIES to series.id, titles.of(series.name), series.posterUrl)

/** Posters in rows of five, as items of the page's one list. */
private fun LazyListScope.posterRows(rows: List<List<PosterItem>>, card: @Composable (PosterItem) -> Unit) {
    items(rows, key = { row -> "posters" + row.first().key.first.name + row.first().key.second }, contentType = { "posters" }) { row ->
        Row(
            Modifier.fillMaxWidth().padding(start = StageFrame.RowInset, top = 12.mpx, bottom = 16.mpx).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(24.mpx),
        ) {
            // By key, or a poster that moves would leave its focus behind on the one that takes its place.
            row.forEach { item -> key(item.key) { card(item) } }
        }
    }
}

/** A favourite channel: its logo, its name, and what is on now with how far that is. */
@Composable
private fun ChannelRow(
    channel: ChannelEntity,
    name: String,
    programme: EpgProgrammeEntity?,
    now: Long,
    onPlay: (Long) -> Unit,
    rowModifier: Modifier,
    onLongClick: () -> Unit,
    heart: @Composable (rowFocused: Boolean) -> Unit,
) {
    LibraryRow(
        onClick = { onPlay(channel.id) }, onLongClick = onLongClick, rowModifier = rowModifier,
        picture = { ChannelPlate(channel, Modifier.size(96.mpx, 60.mpx)) },
        cell = { heart(it) },
    ) {
        LibraryRowText(
            name,
            programme?.title ?: stringResource(R.string.library_nothing_on),
        )
        if (programme != null) {
            val duration = (programme.stopMs - programme.startMs).coerceAtLeast(1L)
            Text(
                timeLeftText(((programme.stopMs - now).coerceAtLeast(0L) + 59_999L) / 60_000L),
                style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            )
            StageProgress(((now - programme.startMs).toFloat() / duration).coerceIn(0f, 1f), Modifier.width(150.mpx), flat = true)
        }
    }
}
