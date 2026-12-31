package tv.own.owntv.features.shell.components

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.settings.ClockColors
import tv.own.owntv.core.weather.WeatherInfo
import androidx.compose.runtime.staticCompositionLocalOf
import tv.own.owntv.ui.theme.parseAccentHex
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.format.formatSystemTime
import tv.own.owntv.ui.stage.LocalHeadLineTaken
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StagePill
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText
import java.util.Locale

/**
 * The top-right cluster, on the header line of every screen: the clock, and before it the audio bar while
 * Audio mode runs and the playlist pill when there is more than one playlist. Home ([home]) also has the
 * weather; elsewhere it would only compete with the list.
 *
 * [pillsFocusable] keeps the pills out of D-pad reach while focus is deep in a content list, so an
 * up-press at the top of a list never jumps here. [onPlaylistPillBounds] reports the playlist pill's
 * window bounds, where the playlist menu draws its copy of the pill above its scrim.
 */
@Composable
fun StageStatusCluster(
    audioBar: (@Composable () -> Unit)?,
    playlistLabel: String,
    playlistInteractive: Boolean,
    onPlaylistClick: () -> Unit,
    pillsFocusable: () -> Boolean,
    weatherInfo: WeatherInfo?,
    weatherFahrenheit: Boolean,
    clockColors: ClockColors,
    modifier: Modifier = Modifier,
    home: Boolean = false,
    playlistDownFocusRequester: FocusRequester? = null,
    onPlaylistPillBounds: (Rect) -> Unit = {},
) {
    Row(
        modifier.padding(end = StageFrame.End, top = StageFrame.HeadTop),
        horizontalArrangement = Arrangement.spacedBy(StageFrame.StatusGap),
        verticalAlignment = Alignment.Top,
    ) {
        // Top, not centred: a taller audio bar (focused / open) must not push the playlist pill down.
        Row(Modifier.padding(top = 3.mpx), horizontalArrangement = Arrangement.spacedBy(12.mpx), verticalAlignment = Alignment.Top) {
            audioBar?.invoke()
            if (playlistInteractive) StagePill(
                text = playlistLabel,
                icon = OwnTVIcon.LAYERS,
                trailingIcon = OwnTVIcon.CHEVRON_DOWN,
                onClick = onPlaylistClick,
                modifier = Modifier
                    .onGloballyPositioned { onPlaylistPillBounds(it.boundsInWindow()) }
                    .focusProperties {
                        canFocus = pillsFocusable()
                        if (playlistDownFocusRequester != null) down = playlistDownFocusRequester
                    },
            )
        }
        // The time alone: the weather is only on Home, which has no header.
        val taken = LocalHeadLineTaken.current
        StageClock(weatherInfo.takeIf { home }, weatherFahrenheit, clockColors, date = false, timeModifier = Modifier.onSizeChanged { taken.time = it.width })
    }
}

/** The shell's weather and °F choice, for the clock preview on Settings › Date, time & weather. */
val LocalClockWeather = staticCompositionLocalOf<Pair<WeatherInfo?, Boolean>> { null to false }

/** A stored clock colour: blank = [default], "accent" = the accent, else the hex code. */
@Composable
fun clockColor(stored: String, default: Color): Color = when (stored) {
    "" -> default
    ClockColors.ACCENT -> stageAccent.accent
    else -> parseAccentHex(stored) ?: default
}

/**
 * The clock on the header line, with "26° Düsseldorf · Tue 29 Sep" before it where [date] is on. Each part takes
 * its colour from [colors] (Settings › Appearance › Date, time & weather).
 */
@Composable
fun StageClock(weatherInfo: WeatherInfo?, fahrenheit: Boolean, colors: ClockColors, date: Boolean = true, timeModifier: Modifier = Modifier) {
    val timeColor = clockColor(colors.time, StageColors.Text)
    val dateColor = clockColor(colors.date, StageColors.Muted)
    val weatherColor = clockColor(colors.weather, StageColors.Muted)
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    // Written again every 15 seconds, for another time zone or hour cycle too. The same text draws nothing again.
    var written by remember(context, locale, date) { mutableStateOf(clockText(context, locale, date)) }
    LaunchedEffect(context, locale, date) { while (true) { delay(15_000); written = clockText(context, locale, date) } }
    val (time, day) = written
    val quiet: TextStyle = stageText(24, 500)
    Row(
        Modifier.height(StageFrame.HeadHeight),
        horizontalArrangement = Arrangement.spacedBy(12.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (weatherInfo != null) {
            WeatherConditionIcon(weatherInfo, Modifier.size(24.mpx))
            val degrees = if (fahrenheit) (weatherInfo.temperatureC * 9 / 5 + 32).toInt() else weatherInfo.temperatureC.toInt()
            Text(
                stringResource(R.string.common_weather_degrees_city, degrees, weatherInfo.city).trim(),
                style = quiet, color = weatherColor, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (day != null) {
            if (weatherInfo != null) Text("·", style = quiet, color = StageColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(day, style = quiet, color = dateColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            time, style = stageText(32, 600).copy(fontFeatureSettings = "tnum"), color = timeColor,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = timeModifier.padding(start = if (date) 12.mpx else 0.mpx),
        )
    }
}

/** The time now, and the day where [date] is on. */
private fun clockText(context: Context, locale: Locale, date: Boolean): Pair<String, String?> {
    val now = System.currentTimeMillis()
    val day = if (date) DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), now).toString() else null
    // In whole minutes: the format keeps what it wrote, so three of the four checks write nothing.
    return formatSystemTime(context, now - now % 60_000) to day
}
