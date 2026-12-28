package tv.own.owntv.features.more

import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.map
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.downloads.recordingWhen
import tv.own.owntv.features.home.ChannelPlate
import tv.own.owntv.features.home.timeLeftText
import tv.own.owntv.features.shell.components.ClearHistoryDialog
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageTool
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx

private val HistoryTabs = listOf(null, MediaType.LIVE, MediaType.MOVIE, MediaType.SERIES)
private val HistoryRowHeight = 104.mpx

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
    val counts by vm.history.collectAsStateWithLifecycle()
    val lists by vm.historyLists.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf<MediaType?>(null) }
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
    val rows = rememberRowFocus<String>()
    val keys = entries.map(::rowKey)

    val play: (HistoryEntry) -> Unit = { e ->
        when (e.type) {
            MediaType.LIVE -> onPlayChannel(e.id)
            MediaType.MOVIE -> onPlayMovie(e.id, e.positionMs)
            else -> e.episode?.let { onPlayEpisode(e.id, it.id, e.positionMs) } ?: onOpenSeries(e.id)
        }
    }
    val toTabs: () -> Boolean = { runCatching { tabFocus.requestFocus() }.getOrDefault(false) }
    SideEffect { setEntry { rows.enter(keys) || toTabs() } }

    val remove = stringResource(R.string.settings_customize_remove)
    LibraryPageFrame(
        title = stringResource(R.string.content_category_history),
        count = counts.total.toString(),
        hints = listOf(
            stringResource(R.string.common_ok) to stringResource(R.string.content_key_watch),
            HorizontalDirection.END.arrow(LocalLayoutDirection.current) to remove,
            stringResource(R.string.common_back) to stringResource(R.string.nav_library),
        ),
        tools = {
            LibraryTabs(
                tabs = listOf(
                    LibraryTab(stringResource(R.string.content_epg_all), counts.total),
                    LibraryTab(stringResource(R.string.common_nav_live_tv), counts.live),
                    LibraryTab(stringResource(R.string.common_nav_movies), counts.movies),
                    LibraryTab(stringResource(R.string.common_nav_series), counts.series),
                ),
                selected = HistoryTabs.indexOf(tab),
                onSelect = { tab = HistoryTabs[it]; rows.forget() },
                focus = tabFocus,
            )
            Spacer(Modifier.weight(1f))
            if (counts.total > 0) {
                StageTool(stringResource(R.string.settings_clear_history), onClick = { showClear = true }, icon = OwnTVIcon.TRASH, danger = true)
            }
        },
    ) {
        if (entries.isEmpty()) {
            LibraryNote(stringResource(R.string.more_history_empty))
            return@LibraryPageFrame
        }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(bottom = 24.mpx)) {
            itemsIndexed(entries, key = { _, e -> rowKey(e) }) { i, e ->
                LibraryRow(
                    onClick = { play(e) },
                    height = HistoryRowHeight,
                    rowModifier = rows.modifier(rowKey(e)),
                    cell = { rowFocused ->
                        LibraryCell(OwnTVIcon.CLOSE, remove, visible = rowFocused, onClick = {
                            // The removed row takes its focus with it, so the one beside it gets it first.
                            val next = neighbourOf(entries, i)
                            if (next == null || !rows.request(rowKey(next))) toTabs()
                            vm.removeHistory(e)
                        })
                    },
                ) {
                    HistoryArt(e)
                    LibraryRowText(e.title, historyLine(e))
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

private fun rowKey(e: HistoryEntry): String = e.type.name + e.id

@Composable
private fun HistoryArt(e: HistoryEntry) {
    Box(
        Modifier.size(142.mpx, 80.mpx).clip(RoundedCornerShape(StageRadii.Plate)).background(stageStillBack),
        contentAlignment = Alignment.Center,
    ) {
        when {
            e.channel != null -> ChannelPlate(e.channel, Modifier.size(96.mpx, 60.mpx))
            !e.art.isNullOrBlank() -> AsyncImage(model = e.art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> OwnTVIcon(if (e.type == MediaType.MOVIE) OwnTVIcon.MOVIES else OwnTVIcon.SERIES, StageColors.Dim, Modifier.size(34.mpx))
        }
    }
}

/** "Movie · 1999 · Today 9:14 PM · 41 min left", or the episode for a show. */
@Composable
private fun historyLine(e: HistoryEntry): String {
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
            e.episode?.let { ep -> stringResource(R.string.content_season_episode, ep.seasonNumber, ep.episodeNumber) + (ep.name.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") },
            recordingWhen(e.watchedAt), left,
        )
    }.joinToString(stringResource(R.string.content_epg_bits_separator))
}
