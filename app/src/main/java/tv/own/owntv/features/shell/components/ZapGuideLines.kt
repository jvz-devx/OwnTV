package tv.own.owntv.features.shell.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.live.EpgNowNext
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.StageProgress
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.hudInk
import tv.own.owntv.ui.theme.stageText

/**
 * The guide lines under the channel-change banner: what is on now, how far through it is, and what
 * comes next. Packed to fit the
 * banner's width. Draws nothing for a channel without a guide, so the banner stays name and number.
 */
@Composable
fun ZapGuideLines(epg: EpgNowNext?, modifier: Modifier = Modifier) {
    // A tune clears the old guide before the new rows arrive. Reserve the measured space
    // briefly, without retaining any text from the previous channel.
    val previous = remember { mutableStateOf(IntSize.Zero) }
    if (epg == null || (epg.now == null && epg.next == null)) {
        val size = previous.value
        if (size != IntSize.Zero) {
            LaunchedEffect(Unit) {
                delay(700)
                previous.value = IntSize.Zero
            }
            with(LocalDensity.current) { Spacer(modifier.size(size.width.toDp(), size.height.toDp())) }
        }
        return
    }
    val formatTime = rememberSystemTimeFormatter()
    // The banner is up for a few seconds, so the moment it opened is precise enough.
    val nowMs = remember(epg) { System.currentTimeMillis() }
    val ms = pageMotionMs(160)
    val arrival = remember(epg, ms) { Animatable(if (ms == 0) 1f else PageMotion.START) }
    LaunchedEffect(arrival) {
        if (ms > 0) arrival.animateTo(1f, tween(ms, easing = PageMotion.Ease))
    }
    Column(
        modifier.onSizeChanged { previous.value = it }
            .graphicsLayer {
                alpha = arrival.value
                translationY = (1f - alpha) * 8.dp.toPx()
            }
            .padding(top = 8.dp),
    ) {
        epg.now?.let { entry ->
            SlotLabel(stringResource(R.string.content_live_now))
            Text(entry.title, style = stageText(25, 400), color = hudInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val remaining = ((entry.stopMs - nowMs) / 60_000L).toInt()
            Text(
                if (remaining in 1..600) stringResource(R.string.content_live_time_remaining, stringResource(R.string.content_live_time_range, formatTime(entry.startMs), formatTime(entry.stopMs)), remaining)
                else stringResource(R.string.content_live_time_range, formatTime(entry.startMs), formatTime(entry.stopMs)),
                style = stageText(20, 500),
                color = hudInk.copy(alpha = QUIET),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val span = (entry.stopMs - entry.startMs).toFloat()
            if (span > 0f) {
                val progress = ((nowMs - entry.startMs) / span).coerceIn(0f, 1f)
                Spacer(Modifier.height(5.dp))
                StageProgress(progress, Modifier.fillMaxWidth())
            }
        }
        epg.next?.let { entry ->
            Spacer(Modifier.height(8.dp))
            SlotLabel(stringResource(R.string.content_live_next))
            Text(entry.title, style = stageText(22, 700), color = hudInk.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.content_live_time_range, formatTime(entry.startMs), formatTime(entry.stopMs)),
                style = stageText(20, 500),
                color = hudInk.copy(alpha = QUIET),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The second colour of the text on the picture. Anything fainter does not read over a moving image. */
private const val QUIET = 0.72f

@Composable
private fun SlotLabel(text: String) {
    Text(
        text,
        style = stageText(20, 600),
        color = hudInk.copy(alpha = QUIET),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(bottom = 1.dp),
    )
}
