package tv.own.owntv.features.more

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.downloads.recordingWhen
import tv.own.owntv.features.home.ChannelPlate
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.features.shell.components.ClearHistoryDialog
import tv.own.owntv.features.vod.FoundPosterArt
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.stageStillBackground
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx

private val HistoryTabs = listOf(null, MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
private val HistoryRowHeight = 104.mpx

/** What the focus is on, as far as the key hints care. [plays]: OK on the row starts it, and does not only open it. */
private data class HistorySpot(val plays: Boolean, val onCell: Boolean)

/** What was watched, newest first. OK plays on from where it stopped; the cell beside a row takes it off the list. */
@Composable
internal fun HistoryPage(
    vm: MoreCountsViewModel,
    setEntry: (() -> Boolean) -> Unit,
    onClearHistory: (MediaType?) -> Unit,
    onPlayChannel: (Long) -> Unit,
    onPlayMovie: (Long, Long) -> Unit,
    onPlayEpisode: (Long, Long, Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
) {
    val activeScope by vm.activeScope.collectAsStateWithLifecycle()
    val rawCounts by vm.history.collectAsStateWithLifecycle()
    val rawLists by vm.historyLists.collectAsStateWithLifecycle()
    // Refuse snapshots from another profile or an older lock state before the first composition paints them.
    val counts = if (rawCounts.matches(activeScope)) rawCounts else TypeCounts()
    val loaded = rawLists.matches(activeScope)
    val lists = if (loaded) rawLists else HistoryLists()
    val place = vm.place.history
    val tab = place.tab
    val entries = remember(lists, tab) {
        when (tab) {
            null -> lists.newestFirst()
            MediaType.LIVE -> lists.live
            MediaType.MOVIE -> lists.movies
            else -> lists.series
        }
    }
    var showClear by remember { mutableStateOf(false) }
    val tabFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val list = rememberListState(place)
    val rows = rememberRowFocus(place, list)
    // Key both the ordered key list and lookup map on entries so order-only updates keep focus indices aligned.
    val index = remember(entries) { historyKeyIndex(entries) }
    val keys = index.keys
    val byKey = index.byKey
    // Read only inside the hint line so stepping between rows or to the remove cell never recomposes the page.
    val spot = remember(rows, byKey) {
        derivedStateOf {
            rows.focused?.let(byKey::get)?.let { HistorySpot(it.plays, rows.onCell) }
        }
    }

    val play: (HistoryEntry) -> Unit = { e ->
        when (e.type) {
            MediaType.LIVE -> onPlayChannel(e.id)
            MediaType.MOVIE -> onPlayMovie(e.id, e.positionMs)
            else -> e.episode?.let { onPlayEpisode(e.id, it.id, e.positionMs) } ?: onOpenSeries(e.id)
        }
    }
    val toTabs: () -> Boolean = { runCatching { tabFocus.requestFocus() }.getOrDefault(false) }
    rows.Follow(keys, loaded = loaded, otherwise = toTabs, itemOf = keys::indexOf)
    SideEffect { setEntry { rows.enter(keys, loaded = loaded, otherwise = toTabs) } }

    val titles = rememberShownTitles()
    val remove = stringResource(R.string.settings_customize_remove)
    LibraryPageFrame(
        title = stringResource(R.string.content_category_history),
        count = counts.total.toString(),
        hints = emptyList(),
        hintsOf = {
            buildList {
                val on = spot.value
                add(
                    stringResource(R.string.common_ok) to stringResource(
                        when {
                            on == null -> R.string.content_key_select
                            on.onCell -> R.string.content_remove_history
                            on.plays -> R.string.content_key_watch
                            else -> R.string.settings_key_open
                        },
                    ),
                )
                if (on != null && !on.onCell) add(HorizontalDirection.END.arrow(LocalLayoutDirection.current) to remove)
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
                selected = HistoryTabs.indexOf(tab),
                onSelect = { place.open(HistoryTabs[it]) },
                focus = tabFocus,
                modifier = Modifier.onFocusChanged { if (it.hasFocus) rows.left() },
            )
            Spacer(Modifier.weight(1f))
            if (counts.total > 0) {
                StageTool(stringResource(R.string.settings_clear_history), onClick = { showClear = true }, icon = OwnTVIcon.TRASH, danger = true, modifier = Modifier.onFocusChanged { if (it.hasFocus) rows.left() })
            }
        },
    ) {
        if (!loaded) return@LibraryPageFrame
        if (entries.isEmpty()) {
            LibraryNote(stringResource(R.string.more_history_empty))
            return@LibraryPageFrame
        }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), state = list, contentPadding = PaddingValues(bottom = 24.mpx)) {
            itemsIndexed(entries, key = { _, e -> rowKey(e) }) { i, e ->
                LibraryRow(
                    onClick = { play(e) },
                    height = HistoryRowHeight,
                    rowModifier = rows.modifier(rowKey(e)),
                    picture = { HistoryArt(e, titles) },
                    cell = { rowFocused ->
                        LibraryCell(OwnTVIcon.CLOSE, remove, visible = rowFocused, modifier = rows.cellModifier(rowKey(e)), onClick = {
                            // The removed row takes its focus with it, so the one beside it gets it first.
                            val next = neighbourOf(entries, i)
                            scope.launch {
                                if (next == null || !rows.reveal(rowKey(next))) toTabs()
                                vm.removeHistory(e)
                            }
                        })
                    },
                ) {
                    LibraryRowText(if (e.type == MediaType.LIVE) e.title else titles.of(e.title), historyLine(e, titles))
                    if (e.durationMs > 0 && e.positionMs > 0) {
                        StageProgress((e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f), Modifier.width(150.mpx), flat = true)
                    }
                }
            }
        }
    }
    if (showClear) {
        ClearHistoryDialog(
            onClear = { t -> showClear = false; toTabs(); onClearHistory(t) },
            onDismiss = { showClear = false },
        )
    }
}

internal fun rowKey(e: HistoryEntry): String = e.type.name + e.id

internal data class HistoryKeyIndex(
    val keys: List<String>,
    val byKey: Map<String, HistoryEntry>,
)

internal fun historyKeyIndex(entries: List<HistoryEntry>): HistoryKeyIndex {
    val keys = ArrayList<String>(entries.size)
    val byKey = HashMap<String, HistoryEntry>(entries.size)
    for (entry in entries) {
        val key = rowKey(entry)
        keys.add(key)
        byKey[key] = entry
    }
    return HistoryKeyIndex(keys, byKey)
}

@Composable
private fun HistoryArt(e: HistoryEntry, titles: ShownTitles) {
    Box(
        Modifier.size(142.mpx, 80.mpx).clip(RoundedCornerShape(StageRadii.Plate)).stageStillBackground(),
        contentAlignment = Alignment.Center,
    ) {
        when {
            e.channel != null -> ChannelPlate(e.channel, Modifier.size(96.mpx, 60.mpx))
            else -> FoundPosterArt(e.id, isSeries = e.type != MediaType.MOVIE, e.art, titles.of(e.title))
        }
    }
}

/** "Movie · 1999 · Today 9:14 PM · 41 min left", or the episode for a show. */
@Composable
private fun historyLine(e: HistoryEntry, titles: ShownTitles): String {
    val left = when {
        e.durationMs > 0 && e.positionMs > 0 -> timeLeftText(((e.durationMs - e.positionMs).coerceAtLeast(0L) + 59_999L) / 60_000L)
        // "0:14 watched": hours and minutes.
        e.positionMs > 0 -> (e.positionMs / 60_000L).let { m ->
            stringResource(R.string.content_watched_duration, String.format(LocalConfiguration.current.locales[0], "%d:%02d", m / 60, m % 60))
        }
        else -> null
    }
    return when (e.type) {
        MediaType.LIVE -> listOf(stringResource(R.string.common_nav_live_tv), recordingWhen(e.watchedAt))
        MediaType.MOVIE -> listOfNotNull(stringResource(R.string.search_movie), e.year?.toString(), recordingWhen(e.watchedAt), left)
        else -> listOfNotNull(
            e.episode?.let { ep -> stringResource(R.string.content_season_episode, ep.seasonNumber, ep.episodeNumber) + (titles.episode(ep.name, e.title)?.let { " $it" } ?: "") },
            recordingWhen(e.watchedAt), left,
        )
    }.joinToString(stringResource(R.string.content_epg_bits_separator))
}
