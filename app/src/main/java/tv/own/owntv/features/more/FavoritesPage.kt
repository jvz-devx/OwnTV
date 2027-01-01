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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.MovieEntity
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.episodes.newEpisodesLabel
import tv.own.owntv.features.home.ChannelPlate
import tv.own.owntv.features.home.shownName
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.posters.PosterTitle
import tv.own.owntv.ui.components.MoveOrderOverlay
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.PosterImage
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.RowsAreComing
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageHeartCell
import tv.own.owntv.ui.stage.StagePopupIcon
import tv.own.owntv.ui.stage.StagePopupOption
import tv.own.owntv.ui.stage.StagePoster
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.inTurns
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** A favourite's place in the page: its type and its id there. */
internal typealias FavouriteKey = Pair<MediaType, Long>

/** What the focus is on, as far as the key hints care. [removed]: its heart was taken away. */
private data class FavouriteSpot(val type: MediaType, val onHeart: Boolean, val removed: Boolean)

/** A film or show, as one kind of card. */
private data class PosterItem(val key: FavouriteKey, val name: String, val art: String?, val posterTitle: PosterTitle)

private val FilterTypes = listOf(null, MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
private const val POSTERS_PER_ROW = 5

/** A row of posters fits in this, also with large text. */
private val PosterRowRoom = 480.mpx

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
    val view by vm.view.collectAsStateWithLifecycle()
    val counts = vm.favorites.collectAsStateWithLifecycle().value.visibleIn(view)
    val stored by vm.favouriteLists.collectAsStateWithLifecycle()
    val move by vm.move.collectAsStateWithLifecycle()
    val place = vm.place.favorites
    val filter = place.tab
    val tabFocus = remember { FocusRequester() }
    val list = rememberListState(place)
    // Only the tab the page opens with comes bit by bit: nothing hides that when another one is chosen.
    val firstList = remember(place) { list }
    val rows = rememberRowFocus(place, list)

    // Touched here means its heart was pressed since this tab opened: it stays listed whatever the heart says.
    // Another profile gets another place, and starts without them.
    var touched by remember(place, filter) { mutableStateOf(emptySet<FavouriteKey>()) }
    var removed by remember(place, filter) { mutableStateOf(emptySet<FavouriteKey>()) }
    val shown = remember(place, filter) { arrayOf(stored) }
    val lists = remember(stored, touched, place, filter, view) {
        stored.keeping(shown[0], touched).visibleIn(view)
    }
    SideEffect { shown[0] = lists }
    // An update can have moved a title to a locked folder. A Move that names it ends, and it is not kept here either.
    LaunchedEffect(stored) {
        if (move?.isIn(stored) == false) vm.cancelMove()
        val gone = vm.gone(touched)
        touched = touched - gone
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

    // What is on a channel now changes while the page is open.
    LaunchedEffect(Unit) {
        while (true) {
            delay(ON_NOW_REFRESH_MS)
            vm.refreshOnNow()
        }
    }

    val titles = rememberShownTitles()
    val newEpisodes by vm.newEpisodes.collectAsStateWithLifecycle()
    val live = if (filter == null || filter == MediaType.LIVE) lists.live else emptyList()
    val posters = remember(lists, filter, titles) {
        val movies = if (filter == null || filter == MediaType.MOVIE) lists.movies.map { posterOf(it, titles) } else emptyList()
        val series = if (filter == null || filter == MediaType.SERIES) lists.series.map { posterOf(it, titles) } else emptyList()
        movies + series
    }
    val keys = remember(live, posters) { live.map { MediaType.LIVE to it.id } + posters.map { it.key } }
    val toTabs: () -> Boolean = { runCatching { tabFocus.requestFocus() }.getOrDefault(false) }

    var menu by remember { mutableStateOf<Pair<FavouriteKey, String>?>(null) }
    // The menu goes with its row: a lock that shut meanwhile takes both away.
    val menuShown = menu?.takeIf { it.first in keys }
    SideEffect { if (menuShown == null) menu = null }
    var returnTo by remember { mutableStateOf<FavouriteKey?>(null) }
    LaunchedEffect(menu, move) {
        val target = returnTo
        if (menu == null && move == null && target != null) {
            withFrameNanos { }
            // Its new place comes with the next reading of the list, and the focus goes along then.
            if (!rows.reveal(target) && target !in keys) rows.enter(keys, toTabs)
            returnTo = null
        }
    }
    rows.Follow(keys, toTabs) { favouriteItemOf(keys.indexOf(it), channels = live.size, perRow = POSTERS_PER_ROW) }
    SideEffect { setEntry { rows.enter(keys, toTabs) } }
    // Derived, so a step to the next row of the same kind draws nothing again. Read in the hint line only.
    val spot = remember(rows, filter) {
        derivedStateOf { rows.focused?.let { FavouriteSpot(it.first, rows.onCell, it in removed) } }
    }

    val add = stringResource(R.string.content_add_favourite)
    val remove = stringResource(R.string.content_remove_favourite)
    val end = HorizontalDirection.END.arrow(LocalLayoutDirection.current)
    val selectedTab = FilterTypes.indexOf(filter)
    LibraryPageFrame(
        listTab = selectedTab,
        title = stringResource(R.string.content_category_favorites),
        count = counts.total.toString(),
        hintsOf = { buildList {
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
        } },
        tools = {
            LibraryTabs(
                tabs = listOf(
                    LibraryTab(stringResource(R.string.content_epg_all), counts.total),
                    LibraryTab(stringResource(R.string.common_nav_live_tv), counts.live),
                    LibraryTab(stringResource(R.string.common_nav_movies), counts.movies),
                    LibraryTab(stringResource(R.string.common_nav_series), counts.series),
                ),
                selected = selectedTab,
                onSelect = { place.open(FilterTypes[it]) },
                focus = tabFocus,
                modifier = Modifier.onFocusChanged { if (it.hasFocus) rows.left() },
            )
        },
    ) {
        if (keys.isEmpty()) {
            if (lists.profileId >= 0) LibraryNote(stringResource(R.string.more_fav_empty_title), stringResource(R.string.more_fav_empty_body)) else RowsAreComing()
            return@LibraryPageFrame
        }
        LazyColumn(
            Modifier.fillMaxSize().focusGroup().inTurns(
                list, first = if (live.isEmpty()) PosterRowRoom else LibraryFrame.RowHeight * 2, step = LibraryFrame.RowHeight,
                // Active on later visits too: composing the column, channels and posters in one frame exceeds 12 ms.
                enabled = place.row == null && list === firstList,
            ),
            state = list, contentPadding = PaddingValues(bottom = 24.mpx),
        ) {
            items(live, key = { "live" + it.id }, contentType = { "live" }) { channel ->
                val key = MediaType.LIVE to channel.id
                val favourite = key !in removed
                val name = channel.shownName()
                ChannelRow(
                    channel, name, lists, onPlayChannel, rows.modifier(key),
                    onLongClick = { returnTo = key; menu = key to name },
                ) { rowFocused ->
                    StageHeartCell(favourite, if (favourite) remove else add, onToggle = { toggle(key) }, visible = favourite || rowFocused, modifier = rows.cellModifier(key))
                }
            }
            if (posters.isNotEmpty()) {
                if (live.isNotEmpty()) item(key = "heading") { LibraryHeading(stringResource(R.string.more_fav_movies_series)) }
                posterRows(posters) { item ->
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
                        PosterImage(item.art, item.posterTitle, Modifier.fillMaxSize()) {
                            tv.own.owntv.ui.components.TitleCover(item.name)
                        }
                    }
                }
            }
        }
    }

    menuShown?.let { (key, name) ->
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
    move?.let { m ->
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

private fun posterOf(movie: MovieEntity, titles: ShownTitles) = PosterItem(MediaType.MOVIE to movie.id, titles.of(movie.name), movie.posterUrl, PosterTitle.movie(movie))
private fun posterOf(series: SeriesEntity, titles: ShownTitles) = PosterItem(MediaType.SERIES to series.id, titles.of(series.name), series.posterUrl, PosterTitle.series(series))

/** Posters in rows of five, as items of the page's one list. */
private fun LazyListScope.posterRows(posters: List<PosterItem>, card: @Composable (PosterItem) -> Unit) {
    val rows = posters.chunked(POSTERS_PER_ROW)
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
    lists: FavouriteLists,
    onPlay: (Long) -> Unit,
    rowModifier: Modifier,
    onLongClick: () -> Unit,
    heart: @Composable (rowFocused: Boolean) -> Unit,
) {
    val programme = lists.onNow[channel.id]?.now
    LibraryRow(
        onClick = { onPlay(channel.id) }, onLongClick = onLongClick, rowModifier = rowModifier, cell = { heart(it) },
        picture = { ChannelPlate(channel, Modifier.size(96.mpx, 60.mpx)) },
    ) {
        LibraryRowText(
            name,
            programme?.title ?: stringResource(R.string.library_nothing_on),
        )
        if (programme != null) {
            val duration = (programme.stopMs - programme.startMs).coerceAtLeast(1L)
            Text(
                timeLeftText(((programme.stopMs - lists.now).coerceAtLeast(0L) + 59_999L) / 60_000L),
                style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            )
            StageProgress(((lists.now - programme.startMs).toFloat() / duration).coerceIn(0f, 1f), Modifier.width(150.mpx), flat = true)
        }
    }
}
