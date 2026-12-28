package tv.own.owntv.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.ui.format.rememberBestDateFormatter
import tv.own.owntv.ui.format.rememberSystemTimeFormatter
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/** The wall clock for the sheet. Minutes are all it shows, so ten seconds is often enough. */
@Composable
internal fun rememberHudClock(): Long {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); nowMs = System.currentTimeMillis() } }
    return nowMs
}

/**
 * The clock at the end of the title line. While an archive plays, [watchingMs] is the moment on screen and
 * stands before it with its date: a lone 10:00 over a picture from yesterday afternoon would be worse than no
 * clock at all, so then both are named.
 */
@Composable
internal fun PlayerClock(watchingMs: Long?, modifier: Modifier = Modifier) {
    val formatTime = rememberSystemTimeFormatter()
    val formatDate = rememberBestDateFormatter("EEEdMMM")
    val nowMs = rememberHudClock()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.CenterVertically) {
        if (watchingMs != null) {
            ClockLabel(stringResource(R.string.content_clock_programme))
            Text(
                formatDate(watchingMs) + " " + formatTime(watchingMs),
                style = stageText(28, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            ClockLabel(stringResource(R.string.content_clock_current), Modifier.padding(start = 16.mpx))
        }
        Text(formatTime(nowMs), style = stageText(32, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ClockLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = stageText(22, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
