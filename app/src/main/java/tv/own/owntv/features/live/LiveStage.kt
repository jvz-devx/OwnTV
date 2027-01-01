package tv.own.owntv.features.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.epg.displayLogoUrl
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.core.parser.EpgDetails
import tv.own.owntv.core.parser.XtEpgEntry
import tv.own.owntv.ui.components.ChannelLogoTile
import tv.own.owntv.ui.components.ChannelNamePlate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.OwnTVSpinner
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.drawnAt
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.stage.LocalPictureFocus
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSpecChip
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/*
 * What Live TV draws beside its rows: the logo, the times and the preview with its programme. LiveScreen owns
 * the state and the focus; these only draw.
 */

private val Tabular = "tnum"

/**
 * `.plate`: the logo, radius 12 (the guide's 10). Transparent logos keep their transparency; only one
 * that would be unreadable on the dark UI gets a plate ([ChannelLogoTile]). A white plate under every
 * logo made white-ink logos (Sky) vanish. Without a logo the plate says the [name] ([ChannelNamePlate]).
 */
@Composable
internal fun LivePlate(
    logoUrl: String?,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    radius: androidx.compose.ui.unit.Dp = StageRadii.Plate,
    name: String? = null,
) {
    val plate = Modifier.size(width, height).clip(RoundedCornerShape(radius))
    // A list without logos has only these: one canvas each, and nothing that could load.
    if (logoUrl.isNullOrBlank() && !name.isNullOrBlank()) return ChannelNamePlate(name, plate)
    Box(plate) {
        // Both fill the tile themselves.
        ChannelLogoTile(logoUrl = logoUrl, modifier = Modifier.fillMaxSize(), fill = Color.Transparent) {
            if (!name.isNullOrBlank()) ChannelNamePlate(name, Modifier.fillMaxSize()) else NamelessPlate(height * 0.5f)
        }
    }
}

/** Neither a logo nor a name. On its own, so that only this is composed again when the focus comes to its row. */
@Composable
private fun NamelessPlate(iconSize: Dp) {
    val palette = LocalStagePalette.current.let { if (LocalPictureFocus.current.value) it.onFocus else it }
    Box(Modifier.fillMaxSize().background(palette.controlFill), contentAlignment = Alignment.Center) {
        OwnTVIcon(OwnTVIcon.LIVE_TV, tint = palette.dim, modifier = Modifier.size(iconSize))
    }
}

/** The plate of a channel in the middle of its picture, while that is still black. */
internal val PicturePlate: Modifier = Modifier.size(224.mpx, 140.mpx).clip(RoundedCornerShape(StageRadii.Button))

internal fun minutesLeft(p: XtEpgEntry, nowMs: Long = System.currentTimeMillis()): Long =
    ((p.stopMs - nowMs).coerceAtLeast(0) + 59_999) / 60_000

internal fun progressOf(p: XtEpgEntry, nowMs: Long = System.currentTimeMillis()): Float {
    val span = (p.stopMs - p.startMs).coerceAtLeast(1)
    return ((nowMs - p.startMs).toFloat() / span).coerceIn(0f, 1f)
}

/**
 * The wall clock as a [State], ticking on each minute boundary. Callers that only pass it down to
 * rows avoid recomposing the whole screen on every minute tick.
 */
@Composable
internal fun rememberMinuteClockState(): State<Long> {
    val nowMs = remember { mutableLongStateOf(System.currentTimeMillis()) }
    OnEachMinute { nowMs.longValue = System.currentTimeMillis() }
    return nowMs
}

/**
 * The wall clock, ticking on each minute boundary. A row's time left and progress read the clock only
 * when it recomposes, and a row whose programme has not changed is skipped — so without a ticking
 * input they freeze at the moment the list was drawn.
 */
@Composable
internal fun rememberMinuteClock(): Long = rememberMinuteClockState().value

/** Runs [block] at the start of each minute. Not under the full-screen player: then once, when the page is back. */
@Composable
internal fun OnEachMinute(block: () -> Unit) {
    val latest by rememberUpdatedState(block)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val minute = remember { longArrayOf(System.currentTimeMillis() / 60_000) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                if (now / 60_000 != minute[0]) {
                    minute[0] = now / 60_000
                    latest()
                }
                kotlinx.coroutines.delay(60_000 - (now % 60_000))
            }
        }
    }
}

/** "Horror · 2026 · FSK 16 · 105 min": only what the feed carries, null when it carries nothing. */
@Composable
private fun detailsLine(details: EpgDetails?): String? {
    val length = details?.lengthMin?.let { stringResource(R.string.player_duration_minutes, it) }
    return (details?.categoryList.orEmpty() + listOfNotNull(details?.year?.toString(), details?.rating, length))
        .joinToString(" · ").takeIf { it.isNotEmpty() }
}

/** Replace content immediately. Only the incoming layer moves, even on a held key. */
@Composable
private fun previewEntrance(channelId: Long?, content: Any?, ms: Int, logo: Boolean = false): Modifier {
    val duration = pageMotionMs(ms)
    if (duration == 0) return Modifier
    val progress = remember(channelId, content) { mutableFloatStateOf(0f) }
    LaunchedEffect(progress) { glide(duration) { progress.floatValue = it } }
    return Modifier.graphicsLayer {
        val remaining = 1f - progress.floatValue
        alpha = 1f - 0.62f * remaining
        if (logo) {
            scaleX = 1f - 0.09f * remaining
            scaleY = scaleX
        } else {
            translationY = 12.mpx.toPx() * remaining
        }
    }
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
    highlightedId: Long?,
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
    channelStep: ChannelStep? = null,
) {
    Column(modifier) {
        LivePicture(channel, channelName, previewEngine, showVideo, singleSessionBlocked, showNumber, plate, channelStep)
        // Nothing until the first channel gets the focus. Its text comes in the frame after that, not in the same one.
        var hasText by remember { mutableStateOf(title != null) }
        LaunchedEffect(title != null) {
            if (title == null || hasText) return@LaunchedEffect
            withFrameNanos { }
            hasText = true
        }
        if (!hasText) return@Column
        val now = nowNext?.now
        // One for the whole pane: what comes next is drawn anew at each step through the list, and a formatter is slow to make.
        val formatTime = rememberSystemTimeFormatter()
        val headline = previewEntrance(highlightedId, now?.startMs to (now?.title ?: title), 175)
        (now?.title ?: title)?.let {
            Text(
                it, style = stageText(32, 700, (-0.3).mpxSp).copy(lineHeight = 40.mpxSp), color = StageColors.Text,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = headline.padding(top = 20.mpx),
            )
        }
        if (now != null) {
            val clockMs = rememberMinuteClock()
            Text(
                stringResource(R.string.content_live_time_range_plain, formatTime(now.startMs), formatTime(now.stopMs)),
                style = stageText(24, 500).copy(fontFeatureSettings = Tabular), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = headline.padding(top = 4.mpx),
            )
            detailsLine(nowNext.nowDetails)?.let {
                Text(
                    it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = previewEntrance(highlightedId, it, 205),
                )
            }
            StageProgress(progressOf(now, clockMs), headline.padding(top = 16.mpx, bottom = 18.mpx).fillMaxWidth())
            now.description?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, style = stageText(24, 500).copy(lineHeight = 33.mpxSp), color = StageColors.Body,
                    maxLines = descriptionLines, overflow = TextOverflow.Ellipsis,
                    // Takes what is left, so a long text never pushes the next programmes off the screen.
                    modifier = Modifier.weight(1f, fill = false).then(previewEntrance(highlightedId, it, 220)),
                )
            }
        }
        val coming = listOfNotNull(nowNext?.next, nowNext?.upcoming?.firstOrNull())
        if (coming.isNotEmpty()) {
            val line = StageColors.Line
            val first = coming.first()
            val nextEntrance = previewEntrance(highlightedId, first.startMs to first.title, 235)
            Column(
                Modifier.padding(top = 24.mpx).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.mpx),
            ) {
                LiveScheduleItem(
                    first, formatTime,
                    nextEntrance.fillMaxWidth()
                        .drawBehind { drawRect(line, size = Size(size.width, 2.mpx.toPx())) }
                        .padding(top = 20.mpx),
                )
                coming.getOrNull(1)?.let { later ->
                    LiveScheduleItem(later, formatTime, previewEntrance(highlightedId, later.startMs to later.title, 270))
                }
            }
        }
    }
}

/** The picture of the pane. Apart from the text, which changes with every step through the list while this mostly stays. */
@Composable
private fun LivePicture(
    channel: ChannelEntity?,
    channelName: String?,
    previewEngine: tv.own.owntv.player.LivePreviewEngine,
    showVideo: Boolean,
    singleSessionBlocked: Boolean,
    showNumber: Boolean,
    plate: Boolean,
    channelStep: ChannelStep?,
) {
    val previewState by previewEngine.state.collectAsStateWithLifecycle()
    val streamChips by previewEngine.streamChips.collectAsStateWithLifecycle()
    val playing = showVideo && previewState != tv.own.owntv.player.LivePreviewEngine.State.ERROR &&
        previewState != tv.own.owntv.player.LivePreviewEngine.State.IDLE
    val loading = showVideo && previewState == tv.own.owntv.player.LivePreviewEngine.State.LOADING
    Box(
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
                modifier = Modifier.fillMaxWidth(0.66f).fillMaxHeight(0.73f)
                    .then(previewEntrance(channel.id, channel.displayLogoUrl, 205, logo = true))
                    .drawnAt { Offset(0f, (channelStep?.offset(channel.id) ?: 0f) * 22.mpx.toPx()) },
                fill = Color.Transparent,
            ) {
                ChannelNamePlate(channel.name, PicturePlate.then(previewEntrance(channel.id, channel.name, 165)))
            }
        }
        tv.own.owntv.player.PaneVideo(engine = previewEngine, playing = playing, modifier = Modifier.fillMaxSize())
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
                    .then(previewEntrance(channel.id, channelName, 175))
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
}

/** "20:30  The late news": one of the programmes after this one. */
@Composable
private fun LiveScheduleItem(p: XtEpgEntry, formatTime: (Long) -> String, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.mpx)) {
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

/** [edgeScrollSpec], silent while the screen glides to the next row itself: two scrolls would stop each other. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class StepScrollSpec : androidx.compose.foundation.gestures.BringIntoViewSpec {
    var isGliding = false

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (isGliding) 0f else edgeScrollSpec.calculateScrollDistance(offset, size, containerSize)
}
