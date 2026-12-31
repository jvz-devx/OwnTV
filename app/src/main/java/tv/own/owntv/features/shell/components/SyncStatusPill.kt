package tv.own.owntv.features.shell.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.core.download.DownloadActivityTracker
import tv.own.owntv.core.network.ConnectivityObserver
import tv.own.owntv.core.recording.RecordingActivityTracker
import tv.own.owntv.core.recording.RecordingProgress
import tv.own.owntv.core.sports.RebuildState
import tv.own.owntv.core.sports.SportsActivityTracker
import tv.own.owntv.core.sync.EpgActivityTracker
import tv.own.owntv.core.sync.SyncActivityTracker
import tv.own.owntv.core.sync.SyncProgressCounts
import tv.own.owntv.core.sync.SyncResult
import tv.own.owntv.core.sync.TrendingActivityTracker
import tv.own.owntv.core.util.classifySyncFailure
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.components.compactCount
import tv.own.owntv.ui.components.displayText
import tv.own.owntv.ui.components.rememberSpinnerStep
import tv.own.owntv.ui.stage.stageGlass
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * Unobtrusive "sync running" pill (shell overlay, bottom middle). Reflects BOTH catalog syncs (a
 * backgrounded first import, the movies/series remainder worker, auto refresh — all funnel through
 * SyncManager → [SyncActivityTracker]) AND EPG/guide syncs (manual resync from Settings, auto startup
 * refresh — [EpgSyncWorker] → [EpgActivityTracker]). Semi-transparent, never focusable, renders nothing
 * when no sync is active. The shell hides it during fullscreen playback.
 *
 * **One line per running sync.** It used to show a single line for whichever sync happened to be
 * first, with the rest collapsed into "(+2 more) · EPG too" — so with a playlist and a guide running
 * together you could see neither one's progress. Two playlists syncing at once were entirely
 * indistinguishable. Now every active sync gets its own row with its own counter, capped at
 * [MAX_ROWS] so a many-source setup can't grow the overlay across the screen.
 */
@Composable
fun SyncStatusPill(modifier: Modifier = Modifier) {
    val catalogTracker: SyncActivityTracker = koinInject()
    val epgTracker: EpgActivityTracker = koinInject()
    val trendingTracker: TrendingActivityTracker = koinInject()
    val downloadTracker: DownloadActivityTracker = koinInject()
    val recordingTracker: RecordingActivityTracker = koinInject()
    val sportsTracker: SportsActivityTracker = koinInject()
    val connectivity: ConnectivityObserver = koinInject()

    // Track only the structural set of running tasks here so counter ticks recompose only the single leaf text
    // that changed, while additions, removals, switches, and completions land immediately with zero delay.
    val structureFlow = remember(catalogTracker, epgTracker, trendingTracker, downloadTracker, recordingTracker, sportsTracker) {
        observePillRowStructure(
            catalog = catalogTracker.active,
            epg = epgTracker.active,
            trending = trendingTracker.active,
            download = downloadTracker.active,
            recordings = recordingTracker.active,
            sportsRunning = sportsTracker.rebuild.map { it is RebuildState.Running },
        )
    }
    val initialStructure = remember(catalogTracker, epgTracker, trendingTracker, downloadTracker, recordingTracker, sportsTracker) {
        pillRowStructure(
            recordingIds = recordingTracker.active.value.keys,
            downloadId = downloadTracker.active.value?.id,
            catalogIds = catalogTracker.active.value.keys,
            trendingIds = trendingTracker.active.value.keys,
            epgIds = epgTracker.active.value.keys,
            sportsRunning = sportsTracker.rebuild.value is RebuildState.Running,
        )
    }
    val structure by structureFlow.collectAsStateWithLifecycle(initialValue = initialStructure)
    val lastCompleted by catalogTracker.lastCompleted.collectAsStateWithLifecycle()
    val lastTrendingCompleted by trendingTracker.lastCompleted.collectAsStateWithLifecycle()
    val sportsRebuild by sportsTracker.rebuild.collectAsStateWithLifecycle()
    // A failed rebuild is said once, for 5 s, when it happens — not again each time the pill returns.
    var sportsSeen by remember { mutableStateOf(sportsRebuild) }
    var sportsFailed by remember { mutableStateOf(false) }
    LaunchedEffect(sportsRebuild) {
        val was = sportsSeen
        sportsSeen = sportsRebuild
        if (sportsRebuild == RebuildState.Failed && was is RebuildState.Running) {
            sportsFailed = true
            delay(5000)
            sportsFailed = false
        }
    }
    val named = rememberPillNamedTitles(downloadTracker, recordingTracker)

    val completedQueue = remember { mutableStateListOf<SyncActivityTracker.CompletedSync>() }
    var currentCompleted by remember { mutableStateOf<SyncActivityTracker.CompletedSync?>(null) }
    var currentTrendingCompleted by remember { mutableStateOf<TrendingActivityTracker.CompletedBuild?>(null) }

    LaunchedEffect(lastCompleted) {
        val completed = lastCompleted ?: return@LaunchedEffect
        if (completedQueue.none { it.timestamp == completed.timestamp && it.sourceId == completed.sourceId }) {
            completedQueue.add(completed)
        }
    }

    LaunchedEffect(lastTrendingCompleted) {
        val completed = lastTrendingCompleted ?: return@LaunchedEffect
        currentTrendingCompleted = completed
        trendingTracker.consumeCompleted(completed.timestamp)
    }

    LaunchedEffect(currentCompleted, completedQueue.size) {
        if (currentCompleted == null && completedQueue.isNotEmpty()) {
            val next = completedQueue.removeAt(0)
            currentCompleted = next
            // Keep the just-finished catalog row visible while its follow-up Trending build runs;
            // this makes the two backend phases readable together instead of replacing one another.
            catalogTracker.consumeCompleted(next.timestamp)
        }
    }

    LaunchedEffect(currentCompleted) {
        if (currentCompleted != null) {
            delay(5000)
            currentCompleted = null
        }
    }

    LaunchedEffect(currentTrendingCompleted) {
        if (currentTrendingCompleted != null) {
            delay(5000)
            currentTrendingCompleted = null
        }
    }

    if (!structure.anyActive && currentCompleted == null && currentTrendingCompleted == null && !sportsFailed) return

    // The key hints share this line and end where the pill starts.
    val taken = tv.own.owntv.ui.stage.LocalHintLineTaken.current
    DisposableEffect(taken) { onDispose { taken.intValue = 0 } }

    val shown = structure.rows.take(MAX_ROWS)
    val hidden = structure.rows.size - shown.size
    val step = rememberSpinnerStep()
    // Allocate a recording size formatter only while a recording row is actually shown.
    val sizeFormat = if (shown.any { it is SyncRowKey.Recording }) rememberRecordingSizeFormat() else null

    Column(
        modifier = modifier
            .padding(end = tv.own.owntv.ui.stage.StageFrame.End, bottom = 28.mpx)
            // The start of this line is for the key hints.
            .onSizeChanged { taken.intValue = it.width }
            .widthIn(max = 760.mpx)
            .stageGlass(tv.own.owntv.ui.theme.StageRadii.Button, overContent = true)
            .padding(horizontal = 24.mpx, vertical = 12.mpx),
        verticalArrangement = Arrangement.spacedBy(6.mpx),
    ) {
        shown.forEach { row ->
            key(row) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OwnTVSpinner(sizeDp = 16, step = step)
                    SyncRowText(
                        row = row,
                        catalogTracker = catalogTracker,
                        epgTracker = epgTracker,
                        trendingTracker = trendingTracker,
                        downloadTracker = downloadTracker,
                        recordingTracker = recordingTracker,
                        named = named,
                        sizeFormat = sizeFormat,
                    )
                }
            }
        }
        if (structure.hasCatalog) {
            Text(
                stringResource(R.string.sync_slow_notice),
                style = stageText(22, 500),
                color = StageColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hidden > 0) {
            Text(
                pluralStringResource(R.plurals.sync_status_more, hidden, hidden),
                style = stageText(24, 500),
                color = StageColors.ItemText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        currentCompleted?.let { completed ->
            Text(
                completedLine(completed, online = connectivity.isOnlineNow()),
                style = stageText(24, 500),
                color = StageColors.ItemText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (sportsFailed) {
            Text(
                stringResource(R.string.sports_rebuild_failed),
                style = stageText(24, 500),
                color = StageColors.ItemText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        currentTrendingCompleted?.let { completed ->
            Text(
                trendingCompletedLine(completed),
                style = stageText(24, 500),
                color = StageColors.ItemText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                trendingCompletedDetailLine(completed),
                style = stageText(24, 500),
                color = StageColors.ItemText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Structural identity of one active pill row; changes only when a task starts, finishes, or switches. */
internal sealed interface SyncRowKey {
    data class Recording(val id: Long) : SyncRowKey
    data class Download(val id: Long) : SyncRowKey
    data class Catalog(val sourceId: Long) : SyncRowKey
    data class Trending(val sourceId: Long) : SyncRowKey
    data class TrendingDetail(val sourceId: Long) : SyncRowKey
    data class Epg(val sourceId: Long) : SyncRowKey
    data object Sports : SyncRowKey
}

internal data class PillRowStructure(
    val rows: List<SyncRowKey> = emptyList(),
    val hasCatalog: Boolean = false,
) {
    val anyActive: Boolean get() = rows.isNotEmpty()
}

/**
 * Stable priority order of running tasks: recordings first (time-critical and unrecoverable), then
 * downloads, then catalog syncs, trending builds, guide syncs, and sports rebuild.
 */
internal fun pillRowStructure(
    recordingIds: Set<Long>,
    downloadId: Long?,
    catalogIds: Set<Long>,
    trendingIds: Set<Long>,
    epgIds: Set<Long>,
    sportsRunning: Boolean,
): PillRowStructure {
    val rows = buildList {
        recordingIds.sorted().forEach { add(SyncRowKey.Recording(it)) }
        downloadId?.let { add(SyncRowKey.Download(it)) }
        catalogIds.sorted().forEach { add(SyncRowKey.Catalog(it)) }
        trendingIds.sorted().forEach {
            add(SyncRowKey.Trending(it))
            add(SyncRowKey.TrendingDetail(it))
        }
        epgIds.sorted().forEach { add(SyncRowKey.Epg(it)) }
        if (sportsRunning) add(SyncRowKey.Sports)
    }
    return PillRowStructure(rows = rows, hasCatalog = catalogIds.isNotEmpty())
}

/** Immediate structural updates whenever any task starts, ends, or switches; ignores counter-only ticks. */
internal fun observePillRowStructure(
    catalog: Flow<Map<Long, SyncActivityTracker.ActiveSync>>,
    epg: Flow<Map<Long, EpgActivityTracker.ActiveEpgSync>>,
    trending: Flow<Map<Long, TrendingActivityTracker.ActiveBuild>>,
    download: Flow<DownloadActivityTracker.ActiveDownload?>,
    recordings: Flow<Map<Long, RecordingProgress>>,
    sportsRunning: Flow<Boolean>,
): Flow<PillRowStructure> = combine(
    combine(
        recordings.map { it.keys }.distinctUntilChanged(),
        download.map { it?.id }.distinctUntilChanged(),
        catalog.map { it.keys }.distinctUntilChanged(),
        trending.map { it.keys }.distinctUntilChanged(),
        epg.map { it.keys }.distinctUntilChanged(),
    ) { recIds, dlId, catIds, trendIds, epgIds ->
        pillRowStructure(recIds, dlId, catIds, trendIds, epgIds, sportsRunning = false)
    },
    sportsRunning.distinctUntilChanged(),
) { base, sports ->
    if (!sports) base else base.copy(rows = base.rows + SyncRowKey.Sports)
}.distinctUntilChanged()

/** Observes one task's live progress slice on the tracker's original cadence. */
internal fun <K, V> observeTaskSlice(source: Flow<Map<K, V>>, key: K): Flow<V?> =
    source.map { it[key] }.distinctUntilChanged()

@Composable
private fun SyncRowText(
    row: SyncRowKey,
    catalogTracker: SyncActivityTracker,
    epgTracker: EpgActivityTracker,
    trendingTracker: TrendingActivityTracker,
    downloadTracker: DownloadActivityTracker,
    recordingTracker: RecordingActivityTracker,
    named: PillNamedTitles,
    sizeFormat: NumberFormat?,
) {
    when (row) {
        is SyncRowKey.Recording -> RecordingRowText(row.id, recordingTracker.active, row.id in named.recordings, checkNotNull(sizeFormat))
        is SyncRowKey.Download -> DownloadRowText(row.id, downloadTracker.active, row.id in named.downloads)
        is SyncRowKey.Catalog -> CatalogRowText(row.sourceId, catalogTracker.active)
        is SyncRowKey.Trending -> TrendingRowText(row.sourceId, trendingTracker.active, detail = false)
        is SyncRowKey.TrendingDetail -> TrendingRowText(row.sourceId, trendingTracker.active, detail = true)
        is SyncRowKey.Epg -> EpgRowText(row.sourceId, epgTracker.active)
        SyncRowKey.Sports -> PillLineText(stringResource(R.string.sports_rebuilding))
    }
}

@Composable
private fun PillLineText(text: String) {
    Text(
        text,
        style = stageText(24, 500),
        color = StageColors.ItemText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CatalogRowText(sourceId: Long, active: StateFlow<Map<Long, SyncActivityTracker.ActiveSync>>) {
    val flow = remember(sourceId, active) { observeTaskSlice(active, sourceId) }
    val sync by flow.collectAsStateWithLifecycle(initialValue = active.value[sourceId])
    val current = sync ?: return
    val stage = current.stage
    // The `|| count > 0` on each active flag mirrors ManageSourcesScreen: the syncer clears a phase's
    // active flag when it moves on, and without this a finished phase's count would vanish from the line
    // mid-sync. Counts are cumulative, so a type that never runs (M3U movies/series) stays at 0 and is
    // left out.
    val counts = stage?.let {
        SyncProgressCounts(
            live = it.liveProcessed,
            movies = it.moviesProcessed,
            series = it.seriesProcessed,
            liveActive = it.liveActive || it.liveProcessed > 0,
            moviesActive = it.moviesActive || it.moviesProcessed > 0,
            seriesActive = it.seriesActive || it.seriesProcessed > 0,
        )
    }
    val countsText = counts?.displayText().orEmpty()
    val text = if (countsText.isBlank()) stringResource(R.string.sync_status_catalog, current.sourceName)
    else stringResource(R.string.sync_status_catalog_with_counts, current.sourceName, countsText)
    PillLineText(text)
}

@Composable
private fun EpgRowText(sourceId: Long, active: StateFlow<Map<Long, EpgActivityTracker.ActiveEpgSync>>) {
    val flow = remember(sourceId, active) { observeTaskSlice(active, sourceId) }
    val sync by flow.collectAsStateWithLifecycle(initialValue = active.value[sourceId])
    val current = sync ?: return
    val context = LocalContext.current
    val countParts = buildList {
        if (current.channels > 0) add(pluralStringResource(R.plurals.sync_count_channels, current.channels, compactCount(context, current.channels)))
        if (current.programmes > 0) add(pluralStringResource(R.plurals.sync_count_epg, current.programmes, compactCount(context, current.programmes)))
    }
    val countsText = countParts.joinToString(stringResource(R.string.sync_counts_separator))
    val text = if (countsText.isBlank()) stringResource(R.string.sync_status_epg, current.sourceName)
    else stringResource(R.string.sync_status_epg_with_counts, current.sourceName, countsText)
    PillLineText(text)
}

@Composable
private fun RecordingRowText(
    id: Long,
    active: StateFlow<Map<Long, RecordingProgress>>,
    named: Boolean,
    sizeFormat: NumberFormat,
) {
    val flow = remember(id, active) { observeTaskSlice(active, id) }
    val recording by flow.collectAsStateWithLifecycle(initialValue = active.value[id])
    val current = recording ?: return
    // No percentage: a recording ends on the clock, not on a byte count, so there is nothing to be
    // a percentage of. With the size as it grows: the bytes already written are the only sign it is moving.
    val text = listOfNotNull(
        if (named) stringResource(R.string.recording_pill_line, current.title) else stringResource(R.string.recording_pill_line_locked),
        current.bytes.takeIf { it > 0 }
            ?.let { stringResource(R.string.common_size_mb, sizeFormat.format(it / 1_048_576.0)) },
    ).joinToString(stringResource(R.string.content_epg_bits_separator))
    PillLineText(text)
}

@Composable
private fun DownloadRowText(
    id: Long,
    active: StateFlow<DownloadActivityTracker.ActiveDownload?>,
    named: Boolean,
) {
    val flow = remember(id, active) { active.map { it?.takeIf { d -> d.id == id } }.distinctUntilChanged() }
    val download by flow.collectAsStateWithLifecycle(initialValue = active.value?.takeIf { it.id == id })
    val current = download ?: return
    val percent = current.progress?.let { (it * 100).toInt() }
    val text = when {
        percent == null -> if (named) stringResource(R.string.sync_status_download, current.title)
            else stringResource(R.string.sync_status_download_locked)
        named -> stringResource(R.string.sync_status_download_with_progress, current.title, percent)
        else -> stringResource(R.string.sync_status_download_locked_with_progress, percent)
    }
    PillLineText(text)
}

@Composable
private fun TrendingRowText(
    sourceId: Long,
    active: StateFlow<Map<Long, TrendingActivityTracker.ActiveBuild>>,
    detail: Boolean,
) {
    val flow = remember(sourceId, active) { observeTaskSlice(active, sourceId) }
    val build by flow.collectAsStateWithLifecycle(initialValue = active.value[sourceId])
    val current = build ?: return
    val text = if (!detail) {
        when (current.stage) {
            TrendingActivityTracker.Stage.STARTING -> stringResource(R.string.sync_status_trending_starting, current.sourceName)
            TrendingActivityTracker.Stage.RECEIVED -> pluralStringResource(
                R.plurals.sync_status_trending_received,
                current.candidates,
                current.candidates,
            )
            TrendingActivityTracker.Stage.PREPARING -> stringResource(R.string.sync_status_trending_preparing)
            TrendingActivityTracker.Stage.MATCHING_MOVIES -> stringResource(R.string.sync_status_trending_matching_movies)
            TrendingActivityTracker.Stage.MATCHING_SERIES -> stringResource(R.string.sync_status_trending_matching_series)
            TrendingActivityTracker.Stage.LOADING_SEASONS -> stringResource(R.string.sync_status_trending_loading_seasons)
            TrendingActivityTracker.Stage.ENRICHING -> pluralStringResource(
                R.plurals.sync_status_trending_building,
                current.matched,
                current.matched,
            )
            TrendingActivityTracker.Stage.PUBLISHING -> pluralStringResource(
                R.plurals.sync_status_trending_publishing,
                current.matched,
                current.matched,
            )
        }
    } else {
        when (current.stage) {
            TrendingActivityTracker.Stage.STARTING -> stringResource(R.string.sync_status_trending_detail_waiting)
            TrendingActivityTracker.Stage.RECEIVED -> stringResource(
                R.string.sync_status_trending_detail_received,
                current.movieCandidates,
                current.seriesCandidates,
            )
            TrendingActivityTracker.Stage.PREPARING -> stringResource(
                R.string.sync_status_trending_detail_preparing,
                current.preparationProcessed,
                current.preparationTotal,
            )
            TrendingActivityTracker.Stage.MATCHING_MOVIES -> stringResource(
                R.string.sync_status_trending_detail_movies,
                current.movieChecked,
                current.movieCandidates,
                current.movieMatches,
                current.movieTarget,
            )
            TrendingActivityTracker.Stage.MATCHING_SERIES -> stringResource(
                R.string.sync_status_trending_detail_series,
                current.seriesChecked,
                current.seriesCandidates,
                current.seriesMatches,
                current.seriesTarget,
            )
            TrendingActivityTracker.Stage.LOADING_SEASONS -> stringResource(
                R.string.sync_status_trending_detail_loading_seasons,
                current.seasonsProcessed,
                current.seasonsTotal,
            )
            TrendingActivityTracker.Stage.ENRICHING,
            TrendingActivityTracker.Stage.PUBLISHING -> stringResource(
                R.string.sync_status_trending_detail_selected,
                current.movieMatches,
                current.seriesMatches,
                current.finalItems,
            )
        }
    }
    PillLineText(text)
}

@Composable
private fun completedLine(completed: SyncActivityTracker.CompletedSync, online: Boolean): String = when (val result = completed.result) {
    is SyncResult.Success -> {
        val changes = buildList {
            if (result.categoriesAdded > 0) {
                add(pluralStringResource(R.plurals.sync_categories_added, result.categoriesAdded, result.categoriesAdded))
            }
            if (result.categoriesRemoved > 0) {
                add(pluralStringResource(R.plurals.sync_categories_removed, result.categoriesRemoved, result.categoriesRemoved))
            }
        }.joinToString(stringResource(R.string.sync_counts_separator))
        if (changes.isBlank()) stringResource(R.string.sync_status_complete, completed.sourceName)
        else stringResource(R.string.sync_status_complete_with_changes, completed.sourceName, changes)
    }
    is SyncResult.Failed -> stringResource(
        R.string.sync_status_failed,
        completed.sourceName,
        classifySyncFailure(result.message, online).displayText(),
    )
    SyncResult.Cancelled -> stringResource(R.string.sync_status_cancelled, completed.sourceName)
}

@Composable
private fun trendingCompletedLine(completed: TrendingActivityTracker.CompletedBuild): String = when {
    completed.preservedFailure -> stringResource(R.string.sync_status_trending_preserved)
    completed.eligible -> pluralStringResource(
        R.plurals.sync_status_trending_ready,
        completed.itemCount,
        completed.itemCount,
    )
    else -> pluralStringResource(
        R.plurals.sync_status_trending_below_minimum,
        completed.itemCount,
        completed.itemCount,
    )
}

@Composable
private fun trendingCompletedDetailLine(completed: TrendingActivityTracker.CompletedBuild): String = stringResource(
    R.string.sync_status_trending_detail_completed,
    completed.movieMatches,
    completed.movieCandidates,
    completed.seriesMatches,
    completed.seriesCandidates,
)

/** Beyond this many concurrent syncs the pill summarises the rest, rather than covering the screen. */
private const val MAX_ROWS = 4

internal fun recordingSizeFormat(locale: Locale): NumberFormat =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }

@Composable
private fun rememberRecordingSizeFormat(): NumberFormat {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { recordingSizeFormat(locale) }
}
