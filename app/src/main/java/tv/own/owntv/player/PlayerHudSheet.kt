package tv.own.owntv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.own.owntv.R
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.features.live.LivePlate
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.TitleCover
import tv.own.owntv.ui.components.rememberShownTitles
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.StageTitleArt
import tv.own.owntv.ui.stage.stageControl
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * The player's sheet: a solid panel over the bottom of the picture. On the left what is playing, on the
 * right its title, the time, the timeline and the buttons, on the same line every other screen starts on.
 */

internal val HUD_SHEET_HEIGHT = 336.mpx

/** Where the sheet's right part starts: the menu's width plus the column, as on every other screen. */
private val SHEET_MAIN = StageFrame.Nav + StageFrame.Main
private const val SHEET_MAIN_WIDTH = 1220
private val WHO_START = 176.mpx
private val WHO_WIDTH = 392.mpx

private const val BUTTON_TEXT = 27
/** What a button takes beside its word: 20 before the icon, the icon 34, 14 between, 24 at the end. */
private const val BUTTON_CHROME = 92
private const val BUTTON_GAP = 10
/** A row with few buttons does not stretch them into bars. */
private const val BUTTON_MAX_STRETCH = 60

/** Where the focus is in the sheet. */
internal sealed interface HudSpot {
    data class Button(val action: HudAction) : HudSpot
    data object More : HudSpot
    data object Timeline : HudSpot
}

/** The sheet's focus: a requester for every stop, and the last one that had it, to return to after a panel. */
internal class HudFocus {
    private val buttons = HudAction.entries.associateWith { FocusRequester() }
    private val more = FocusRequester()
    val timeline = FocusRequester()

    var spot by mutableStateOf<HudSpot>(HudSpot.Button(HudAction.PLAY_PAUSE))

    fun requester(spot: HudSpot): FocusRequester = when (spot) {
        is HudSpot.Button -> buttons.getValue(spot.action)
        HudSpot.More -> more
        HudSpot.Timeline -> timeline
    }

    /** Pause: where the sheet opens, and where the focus goes when its own place is gone. */
    fun toPlay() {
        runCatching { requester(HudSpot.Button(HudAction.PLAY_PAUSE)).requestFocus() }
    }

    fun restore() {
        if (!runCatching { requester(spot).requestFocus() }.getOrDefault(false)) toPlay()
    }
}

/** What the timeline needs. Position, duration and offset are read by the bar alone, so only it redraws. */
internal class HudTimeline(
    val positionMs: () -> Long,
    val durationMs: () -> Long,
    val offsetSec: () -> Int?,
    val channel: DirectTuneChannelInfo?,
    val goLive: HudGoLive?,
    val onScrubLive: ((Int) -> Unit)?,
    val programmes: List<LiveProgramme>,
    val gaps: () -> List<LongRange>,
)

@Composable
internal fun BoxScope.HudSheet(
    player: PlaybackEngine,
    /** A channel, live or its archive: it has a logo, a guide and a name of its own beside the programme. */
    isChannel: Boolean,
    isLive: Boolean,
    playingCleanly: Boolean,
    chips: List<String>,
    guide: EpgNowNext?,
    timeline: HudTimeline,
    watchingMs: () -> Long?,
    buttons: Map<HudAction, HudButton>,
    layout: HudLayout,
    focus: HudFocus,
    /** False while something else holds the remote, so a changing row does not take it. */
    ownsFocus: Boolean,
    skipFocus: FocusRequester?,
    onMore: () -> Unit,
    matchLine: (@Composable () -> Unit)?,
) {
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    val behindLive = collectBehindLive(timeline.goLive)
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(HUD_SHEET_HEIGHT).lookBackdrop(LookScreen.PLAYER)) {
        HudWho(meta, player, isChannel, chips, timeline.durationMs, guide, matchLine)
        Column(Modifier.padding(start = SHEET_MAIN, top = 20.mpx).width(SHEET_MAIN_WIDTH.mpx)) {
            Row(Modifier.fillMaxWidth().height(60.mpx), horizontalArrangement = Arrangement.spacedBy(28.mpx), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { HudTitle(meta, isChannel, guide, timeline) }
                // Read inside: the archive's moment advances every second.
                HudClockSlot(watchingMs)
            }
            Spacer(Modifier.height(12.mpx))
            Box(Modifier.fillMaxWidth().height(40.mpx), contentAlignment = Alignment.CenterStart) {
                HudTimelineRow(player, isLive, playingCleanly, guide, timeline, behindLive, focus, skipFocus)
            }
            Spacer(Modifier.height(22.mpx))
            HudButtonRow(buttons, layout, timeline, behindLive, focus, ownsFocus, onMore)
        }
        val spot = remember(focus) { { focus.spot } }
        Box(
            Modifier.align(Alignment.BottomStart).padding(start = SHEET_MAIN, bottom = StageFrame.HintBottom).width(SHEET_MAIN_WIDTH.mpx).height(StageFrame.HintHeight),
            contentAlignment = Alignment.CenterStart,
        ) { HudHints(spot, buttons) }
    }
}

@Composable
private fun HudClockSlot(watchingMs: () -> Long?) = PlayerClock(watchingMs())

private const val ART_WAIT_MS = 1_500L

/** The logo or the title art, the name under it, then the facts of the stream and what comes next. */
@Composable
private fun HudWho(
    meta: MediaMeta,
    player: PlaybackEngine,
    isChannel: Boolean,
    chips: List<String>,
    durationMs: () -> Long,
    guide: EpgNowNext?,
    matchLine: (@Composable () -> Unit)?,
) {
    val separator = stringResource(R.string.content_metadata_separator)
    val episode = meta.seasonNumber != null || meta.episodeNumber != null
    val art = meta.titleLogoUrl.takeUnless { isChannel }
    var artFailed by remember(art) { mutableStateOf(false) }
    val showArt = art != null && !artFailed
    val titles = rememberShownTitles()
    val show = meta.subtitle?.let(titles::of)
    // The title art is often looked up while the film opens. Nothing is shown in its place until then.
    var isLate by remember(meta.title) { mutableStateOf(false) }
    if (!isChannel && art == null) LaunchedEffect(meta.title) { kotlinx.coroutines.delay(ART_WAIT_MS); isLate = true }
    Column(Modifier.padding(start = WHO_START, top = 36.mpx).width(WHO_WIDTH)) {
        Box(Modifier.height(150.mpx), contentAlignment = Alignment.CenterStart) {
            when {
                isChannel -> LivePlate(meta.logoUrl, 240.mpx, 150.mpx, StageRadii.Button, meta.title)
                showArt -> StageTitleArt(
                    url = art, contentDescription = if (episode) show else meta.shownTitle(titles = titles),
                    onFailed = { artFailed = true }, modifier = Modifier.fillMaxSize(),
                )
                isLate || artFailed || !meta.logoUrl.isNullOrBlank() -> Box(
                    Modifier.size(240.mpx, 150.mpx).clip(RoundedCornerShape(StageRadii.Button)).background(StageColors.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    val title = if (episode) show else meta.shownTitle(titles = titles)
                    if (meta.logoUrl.isNullOrBlank() && !title.isNullOrBlank()) TitleCover(title)
                    else OwnTVIcon(if (episode) OwnTVIcon.SERIES else OwnTVIcon.MOVIES, StageColors.Dim, Modifier.size(64.mpx))
                    if (!meta.logoUrl.isNullOrBlank()) AsyncImage(model = meta.logoUrl, contentDescription = null, modifier = Modifier.fillMaxSize())
                }
            }
        }
        // A channel's number stands before its name: this is where you look it up after zapping. The show's
        // name is left out where its art already says it.
        val name = when {
            isChannel -> listOfNotNull(meta.subtitle?.takeIf { it.isNotBlank() && meta.rewindStartMs == null }, meta.shownTitle(isChannel = true)).joinToString(" ")
            episode && !showArt -> show.orEmpty()
            else -> ""
        }
        if (name.isNotBlank()) {
            Text(
                name, style = stageText(34, 700).copy(lineHeight = 42.mpxSp), color = StageColors.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.mpx),
            )
        } else {
            Spacer(Modifier.height(14.mpx))
        }
        // Channels never show duration, and growing recordings only change the minute figure once a minute.
        val durationMin by remember(isChannel, durationMs) {
            derivedStateOf { if (isChannel) 0L else durationMs() / 60_000L }
        }
        val facts = buildList {
            if (!isChannel) {
                meta.seasonNumber?.let { add(stringResource(R.string.player_season_number, it)) }
                meta.year?.takeIf { it.isNotBlank() }?.let(::add)
                durationMin.takeIf { it > 0 }?.let { add(stringResource(R.string.player_duration_minutes, it)) }
            }
            addAll(chips)
            // The dot stays with what is before it, so a second line does not start with one.
        }.joinToString(separator.replaceFirst(' ', '\u00A0'))
        HudSmallLine(facts, maxLines = if (name.isBlank()) 2 else 1)
        when {
            matchLine != null -> matchLine()
            isChannel -> guide?.next?.let { next ->
                val formatTime = rememberSystemTimeFormatter()
                HudSmallLine(stringResource(R.string.player_next_programme, formatTime(next.startMs), next.title))
            }
        }
    }
}

@Composable
private fun HudSmallLine(text: String, maxLines: Int = 1) {
    if (text.isBlank()) return
    Text(
        text, style = stageText(22, 500).copy(lineHeight = 29.mpxSp), color = StageColors.Muted,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/** The programme; a film or an episode by its own name; a channel without a guide by the channel's. */
@Composable
private fun HudTitle(meta: MediaMeta, isChannel: Boolean, guide: EpgNowNext?, timeline: HudTimeline) {
    val programme = if (isChannel) programmeOnScreen(guide, timeline.programmes, System.currentTimeMillis(), timeline.offsetSec() ?: 0) else null
    val title = programme?.title
        ?: meta.shownTitle(isChannel, rememberShownTitles())?.takeIf { it.isNotBlank() }
        ?: meta.episodeNumber?.let { stringResource(R.string.player_episode_number, it) }.orEmpty()
    Text(
        title, style = stageText(48, 700, (-0.96).mpxSp).copy(lineHeight = 60.mpxSp), color = StageColors.Text,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** The times and the bar between them. Which bar depends on what can be moved: a rewind, a file, or nothing. */
@Composable
private fun HudTimelineRow(
    player: PlaybackEngine,
    isLive: Boolean,
    playingCleanly: Boolean,
    guide: EpgNowNext?,
    timeline: HudTimeline,
    behindLive: androidx.compose.runtime.State<Long?>,
    focus: HudFocus,
    skipFocus: FocusRequester?,
) {
    val formatClock = rememberSystemTimeFormatter()
    val onFocused = remember(focus) { { focus.spot = HudSpot.Timeline } }
    val play = remember(focus) { focus.requester(HudSpot.Button(HudAction.PLAY_PAUSE)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.mpx), verticalAlignment = Alignment.CenterVertically) {
        when {
            timeline.onScrubLive != null -> {
                rememberHudClock()
                val nowMs = System.currentTimeMillis()
                val offset = timeline.offsetSec()
                HudTime(formatClock(nowMs - (offset ?: 0) * 1000L))
                LiveTimelineBar(
                    offsetSec = offset ?: 0, programmes = timeline.programmes, liveEdgeMs = nowMs, onScrub = timeline.onScrubLive,
                    focusRequester = focus.timeline, onFocused = onFocused, modifier = Modifier.weight(1f), downFocus = play, gaps = timeline.gaps,
                )
                ReturnToLiveBadge(player, playingCleanly, timeline.channel, offset, behindLive)
            }
            !isLive && timeline.durationMs() > 0 -> {
                val duration = timeline.durationMs()
                val seekStep by player.seekStepMs.collectAsStateWithLifecycle()
                val buffered by player.bufferedMs.collectAsStateWithLifecycle()
                val position = timeline.positionMs()
                HudTime(formatTime(position))
                SeekBar(
                    positionMs = position, durationMs = duration, bufferedMs = buffered, stepMs = seekStep,
                    onSeek = { player.seekBy(it) }, focusRequester = focus.timeline, onFocused = onFocused,
                    modifier = Modifier.weight(1f), upFocus = skipFocus, downFocus = play,
                )
                HudTime(stringResource(R.string.player_time_remaining, formatTime((duration - position).coerceAtLeast(0))))
            }
            isLive -> {
                val nowMs = rememberHudClock()
                val programme = programmeOnScreen(guide, timeline.programmes, nowMs, 0)
                if (programme != null) {
                    HudTime(formatClock(programme.startMs))
                    StageProgress(programme.progressAt(nowMs), Modifier.weight(1f))
                    HudTime(formatClock(programme.stopMs))
                }
                LiveDelayBadge(timeline.offsetSec(), behindLive)
            }
        }
    }
}

@Composable
private fun HudTime(text: String) {
    Text(
        text, style = stageText(26, 500).copy(textDirection = TextDirection.Content), color = StageColors.Muted,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** Which buttons stand in the row and which in the More panel, and how wide each is, in pixels. */
internal class HudLayout(val split: HudSplit, val widths: Map<HudAction, Int>, val moreWidth: Int, val room: Int, val gap: Int)

@Composable
internal fun rememberHudLayout(buttons: Map<HudAction, HudButton>, measurer: TextMeasurer): HudLayout {
    val style = stageText(BUTTON_TEXT, 600)
    val density = LocalDensity.current
    val more = stringResource(R.string.common_nav_more)
    val labels = buttons.mapValues { it.value.longestLabel }
    return remember(measurer, style, density, labels, more) {
        with(density) {
            val chrome = BUTTON_CHROME.mpx.roundToPx() + 1
            fun width(text: String) = measurer.measure(text, style, maxLines = 1).size.width + chrome
            val widths = labels.mapValues { width(it.value) }
            val room = SHEET_MAIN_WIDTH.mpx.roundToPx()
            val gap = BUTTON_GAP.mpx.roundToPx()
            val moreWidth = width(more)
            HudLayout(splitHudActions(labels.keys, room, gap, moreWidth) { widths.getValue(it) }, widths, moreWidth, room, gap)
        }
    }
}

/** Pause, the heart and what else fits, then More. The buttons share out what is left of the row. */
@Composable
private fun HudButtonRow(
    buttons: Map<HudAction, HudButton>,
    layout: HudLayout,
    timeline: HudTimeline,
    behindLive: androidx.compose.runtime.State<Long?>,
    focus: HudFocus,
    ownsFocus: Boolean,
    onMore: () -> Unit,
) {
    val density = LocalDensity.current
    // Its room is kept while the channel can fall behind: coming and going, it must not push another button out.
    val goLiveShown = rememberGoLiveShown(timeline.offsetSec, behindLive) {
        if (focus.spot == HudSpot.Button(HudAction.GO_LIVE)) focus.toPlay()
    }
    val drawn = remember(layout, goLiveShown) { layout.split.bar.filter { it != HudAction.GO_LIVE || goLiveShown } }
    // A button can go while it has the focus, when the channel stops offering what it does.
    // Watched in snapshotFlow so moving focus across buttons does not recompose the row.
    LaunchedEffect(drawn, ownsFocus, focus) {
        if (!ownsFocus) return@LaunchedEffect
        snapshotFlow { focus.spot }.collect { spot ->
            if (spot is HudSpot.Button && spot.action !in drawn) focus.toPlay()
        }
    }
    val used = drawn.sumOf { layout.widths.getValue(it) } + layout.moreWidth + layout.gap * drawn.size
    val stretch = with(density) { ((layout.room - used).coerceAtLeast(0) / (drawn.size + 1)).toDp() }.coerceAtMost(BUTTON_MAX_STRETCH.mpx)
    val moreModifier = remember(focus) {
        Modifier.focusRequester(focus.requester(HudSpot.More)).onFocusChanged { if (it.isFocused) focus.spot = HudSpot.More }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP.mpx)) {
        drawn.forEach { action ->
            val button = buttons.getValue(action)
            androidx.compose.runtime.key(action) {
                val buttonModifier = remember(focus, action) {
                    val spot = HudSpot.Button(action)
                    Modifier.focusRequester(focus.requester(spot))
                        .onFocusChanged { if (it.isFocused) focus.spot = spot }
                }
                HudBarButton(
                    label = button.label, icon = button.icon, width = with(density) { layout.widths.getValue(action).toDp() } + stretch,
                    favorite = action == HudAction.FAVOURITE && button.active,
                    live = action == HudAction.GO_LIVE,
                    onClick = button.onClick, onHold = onMore,
                    modifier = buttonModifier,
                )
            }
        }
        HudBarButton(
            label = stringResource(R.string.common_nav_more), icon = OwnTVIcon.MORE, width = with(density) { layout.moreWidth.toDp() } + stretch,
            onClick = onMore, onHold = onMore,
            modifier = moreModifier,
        )
    }
}

/** A button of the player: 72 high, an icon and its word. */
@Composable
internal fun HudBarButton(
    label: String,
    icon: OwnTVIcon,
    width: Dp,
    onClick: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    live: Boolean = false,
) {
    StageSurface(
        onClick = onClick, onLongClick = onHold, radius = StageRadii.Button,
        modifier = modifier.width(width).height(72.mpx),
        idle = Modifier.stageControl(StageRadii.Button),
        contentAlignment = Alignment.Center,
    ) { focused ->
        Row(horizontalArrangement = Arrangement.spacedBy(14.mpx), verticalAlignment = Alignment.CenterVertically) {
            val tint: Color = when {
                favorite -> StageColors.Favorite
                live -> LiveRed
                else -> StageColors.Text
            }
            TransportIcon(icon, tint, Modifier.size(34.mpx), filled = favorite || live)
            Text(
                label, style = stageText(BUTTON_TEXT, 600), color = if (focused) stageAccent.onAccent else StageColors.Text,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the remote does right now: OK by the button in focus, or the arrows on the timeline. */
@Composable
private fun HudHints(spot: () -> HudSpot, buttons: Map<HudAction, HudButton>) {
    val current = spot()
    val ok = stringResource(R.string.common_ok)
    val more = stringResource(R.string.player_bar_more_options)
    val first = when (current) {
        HudSpot.Timeline -> stringResource(R.string.player_hint_arrows) to stringResource(R.string.player_hint_seek)
        HudSpot.More -> ok to more
        is HudSpot.Button -> ok to buttons[current.action]?.hint.orEmpty()
    }
    StageKeyHints(
        listOfNotNull(
            first,
            (stringResource(R.string.content_key_hold_ok) to more).takeIf { current is HudSpot.Button },
            stringResource(R.string.common_back) to stringResource(R.string.content_close),
        ),
    )
}

private val ZERO_MS: () -> Long = { 0L }

/**
 * The same sheet when playing failed: what went wrong in place of the title, and the answers in place of the
 * buttons. It grows with a long message instead of cutting it.
 */
@Composable
internal fun BoxScope.HudErrorSheet(
    player: PlaybackEngine,
    isChannel: Boolean,
    title: String,
    lines: List<String>,
    /** Codec and engine text, for a report. */
    details: List<String>,
    buttons: @Composable () -> Unit,
) {
    val meta by player.currentMeta.collectAsStateWithLifecycle()
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().heightIn(min = HUD_SHEET_HEIGHT).lookBackdrop(LookScreen.PLAYER)) {
        HudWho(meta, player, isChannel, emptyList(), ZERO_MS, null, null)
        Column(Modifier.padding(start = SHEET_MAIN, top = 28.mpx, bottom = StageFrame.HintBottom).width(SHEET_MAIN_WIDTH.mpx)) {
            Text(title, style = stageText(40, 700, (-0.6).mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lines.forEach {
                Text(it, style = stageText(26, 500), color = StageColors.Body, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.mpx))
            }
            details.forEach {
                Text(it, style = stageText(22, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.mpx))
            }
            Row(Modifier.padding(top = 24.mpx), horizontalArrangement = Arrangement.spacedBy(14.mpx)) { buttons() }
        }
    }
}
