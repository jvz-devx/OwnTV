package tv.own.owntv.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.ui.format.localizedDecimal
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** What the player's screens share: the time texts, the live state and the two timelines. */

@Composable
internal fun formatTime(ms: Long): String = tv.own.owntv.ui.components.formatTimestamp(ms)

/** mm:ss for a seconds offset (150 is "2:30"). */
@Composable
internal fun mmss(sec: Int): String = tv.own.owntv.ui.components.formatTimestamp(sec * 1000L)

@Composable
internal fun formatSpeed(speed: Double): String = if (speed == 1.0) {
    stringResource(R.string.player_speed_normal_short)
} else {
    stringResource(R.string.player_speed, localizedDecimal(speed))
}

/** One line at the end of the live timeline: a dot in [tint] and what it says. */
@Composable
internal fun LiveStateText(text: String, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.mpx)) {
        Box(Modifier.size(14.mpx).background(tint, CircleShape))
        Text(
            text,
            style = stageText(26, 600).copy(textDirection = TextDirection.Content),
            color = StageColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The live state: red at the live edge, amber with the offset while behind it. */
@Composable
internal fun LiveStateBadge(offsetSec: Int?) {
    if (offsetSec != null && offsetSec > 1) {
        LiveStateText(stringResource(R.string.player_live_offset, mmss(offsetSec)), StageColors.Warn)
    } else {
        LiveStateText(stringResource(R.string.player_live), LiveRed)
    }
}

/** The red of a live mark, the same one the badge on a preview has. */
internal val LiveRed = Color(0xFFFF4D4D)

/** The colours a timeline draws its marks in; a draw scope cannot read the theme itself. */
private class TimelineInks(val fill: Color, val track: Color, val ahead: Color, val text: Color, val page: Color, val focus: Color)

/**
 * A bar the remote can move along: left goes back and right goes on in every language, because it is time and
 * not reading order. In focus it is thicker and carries a knob in the focus colour. [marks] draws what lies on
 * the bar, between its [top] and [height].
 */
@Composable
private fun Timeline(
    fraction: () -> Float,
    onStep: (forward: Boolean) -> Unit,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    /** Where Up goes: the skip button stands above the right end, out of the way of the focus search. */
    upFocus: FocusRequester? = null,
    downFocus: FocusRequester? = null,
    under: DrawScope.(inks: TimelineInks, top: Float, height: Float) -> Unit = { _, _, _ -> },
    marks: DrawScope.(inks: TimelineInks, top: Float, height: Float) -> Unit = { _, _, _ -> },
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val thickness by animateFloatAsState(
        if (focused) 16f else 8f, tween(pageMotionMs(145)), label = "scrubThickness",
    )
    val ink = StageColors.Ink
    val inks = TimelineInks(
        fill = stageAccent.accent, track = ink.copy(alpha = 0.16f), ahead = ink.copy(alpha = 0.22f),
        text = StageColors.Text, page = StageColors.Page, focus = stageAccent.focus,
    )
    Box(
        modifier
            .height(40.mpx)
            .focusRequester(focusRequester)
            .focusProperties {
                if (upFocus != null) up = upFocus
                if (downFocus != null) down = downFocus
            }
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { onStep(false); true }
                    Key.DirectionRight -> { onStep(true); true }
                    else -> false
                }
            }
            .focusable(interactionSource = interaction)
            .drawBehind {
                val height = thickness.mpx.toPx()
                val top = (size.height - height) / 2f
                val round = CornerRadius(height / 2f)
                drawRoundRect(inks.track, Offset(0f, top), Size(size.width, height), round)
                under(inks, top, height)
                val filled = size.width * fraction()
                if (filled > 0f) drawRoundRect(inks.fill, Offset(0f, top), Size(filled, height), round)
                marks(inks, top, height)
                if (focused) {
                    val radius = 17.mpx.toPx()
                    val centre = Offset(filled.coerceIn(radius, size.width - radius), size.height / 2f)
                    // A ring in the page colour keeps the knob apart from the bar it lies on.
                    drawCircle(inks.page, radius + 4.mpx.toPx(), centre)
                    drawCircle(inks.focus, radius, centre)
                }
            },
    )
}

/** The timeline of a film, an episode or a catch-up programme. */
@Composable
internal fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    stepMs: Long,
    onSeek: (Long) -> Unit,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    upFocus: FocusRequester? = null,
    downFocus: FocusRequester? = null,
) {
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    // How far ahead the engine has data. Never behind the position, so a stale value draws nothing.
    val buffered = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(fraction, 1f) else fraction
    Timeline(
        { fraction }, onStep = { forward -> onSeek(if (forward) stepMs else -stepMs) },
        focusRequester, onFocused, modifier.fillMaxWidth(), upFocus, downFocus,
        under = { inks, top, height ->
            drawRoundRect(inks.ahead, Offset(0f, top), Size(size.width * buffered, height), CornerRadius(height / 2f))
        },
    )
}

/** One press of Left or Right on the live timeline. The buttons in the More panel step 30 s. */
internal const val LIVE_SCRUB_STEP_SEC = 60

/**
 * The timeline of a live channel that can rewind: the last [LIVE_WINDOW_SEC] up to the live edge at its right
 * end. The archive loads once the scrubbing settles; going back further than the bar shows still works with
 * the Rewind button, the bar just stays at its left end.
 */
@Composable
internal fun LiveTimelineBar(
    offsetSec: Int,
    programmes: List<LiveProgramme>,
    liveEdgeMs: Long,
    onScrub: (Int) -> Unit,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    downFocus: FocusRequester? = null,
    /** Wall-clock holes in a saved copy, which a rewind jumps over. */
    gaps: () -> List<LongRange> = { emptyList() },
) {
    // Keyed on the minute: the live edge advances every second, and on a two-hour bar that moves nothing.
    val ticks = remember(programmes, liveEdgeMs / 60_000L) { liveTicks(programmes, liveEdgeMs) }
    val here = remember(programmes, liveEdgeMs / 60_000L, offsetSec) { programmeAt(programmes, liveEdgeMs, offsetSec) }
    // Matched on the moment and not on the title: a channel can show the same programme twice in two hours.
    val hereStart = here?.let { offsetFrac(((liveEdgeMs - it.startMs) / 1000L).toInt()) }
    val holes = liveGapSpans(gaps(), liveEdgeMs)
    Timeline(
        liveFill(offsetSec), onStep = { forward -> onScrub(if (forward) -LIVE_SCRUB_STEP_SEC else LIVE_SCRUB_STEP_SEC) },
        focusRequester, onFocused, modifier.fillMaxWidth(), downFocus = downFocus,
        marks = { inks, top, height ->
            holes.forEach { drawRect(inks.page, Offset(size.width * it.startFrac, top), Size(size.width * (it.endFrac - it.startFrac), height)) }
            // Where a programme begins, so the two hours read as programmes. The one being watched stands out:
            // that is the mark to go back to for its beginning.
            ticks.forEach { tick ->
                if (tick.startFrac <= 0f || tick.startFrac >= 1f) return@forEach
                val current = tick.startFrac == hereStart
                val width = (if (current) 4 else 2).mpx.toPx()
                val tall = 24.mpx.toPx()
                drawRect(
                    if (current) inks.text else inks.text.copy(alpha = 0.45f),
                    Offset(size.width * tick.startFrac - width / 2f, (size.height - tall) / 2f), Size(width, tall),
                )
            }
        },
    )
}
