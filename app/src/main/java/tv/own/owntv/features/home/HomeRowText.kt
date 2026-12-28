package tv.own.owntv.features.home

import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.core.model.HomeLiveRowMode
import tv.own.owntv.core.model.HomeRow

@Composable
fun HomeRow.displayTitle(): String = stringResource(
    when (this) {
        HomeRow.TRENDING -> R.string.home_row_now_trending
        HomeRow.HERO -> R.string.home_row_keep_watching
        HomeRow.LIVE_SPORTS -> R.string.sports_home_row
        HomeRow.RECENT_CHANNELS -> R.string.home_row_recent_channels
        HomeRow.FAVORITE_CHANNELS -> R.string.home_row_favorite_channels
        HomeRow.FAVORITE_MOVIES -> R.string.home_row_favorite_movies
        HomeRow.FAVORITE_SERIES -> R.string.home_row_favorite_series
        HomeRow.CONTINUE_MOVIES -> R.string.home_row_continue_movies
        HomeRow.CONTINUE_SERIES -> R.string.home_row_continue_series
        HomeRow.TMDB_POPULAR -> R.string.home_row_popular
        HomeRow.TMDB_TOP_RATED -> R.string.home_row_top_rated
        HomeRow.TMDB_NEW -> R.string.home_row_new
    },
)

@Composable
fun HomeRow.settingsDescription(): String = stringResource(
    when (this) {
        HomeRow.TRENDING -> R.string.home_row_trending_description
        HomeRow.HERO -> R.string.home_row_hero_description
        HomeRow.LIVE_SPORTS -> R.string.sports_home_row_description
        HomeRow.RECENT_CHANNELS -> R.string.home_row_recent_description
        HomeRow.FAVORITE_CHANNELS -> R.string.home_row_favorite_description
        HomeRow.FAVORITE_MOVIES -> R.string.home_row_favorite_movies_description
        HomeRow.FAVORITE_SERIES -> R.string.home_row_favorite_series_description
        HomeRow.CONTINUE_MOVIES -> R.string.home_row_continue_movies_description
        HomeRow.CONTINUE_SERIES -> R.string.home_row_continue_series_description
        HomeRow.TMDB_POPULAR -> R.string.home_row_popular_description
        HomeRow.TMDB_TOP_RATED -> R.string.home_row_top_rated_description
        HomeRow.TMDB_NEW -> R.string.home_row_new_description
    },
)

/** "42 min", "1 h 05 min". */
@Composable
fun durationText(minutes: Long): String =
    if (minutes >= 60) {
        stringResource(R.string.home_duration_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
    } else {
        stringResource(R.string.player_duration_minutes, minutes.toInt())
    }

/** "31 min left", "1 h 05 min left". */
@Composable
fun timeLeftText(minutes: Long): String = stringResource(R.string.home_time_left, durationText(minutes))

@Composable
fun HomeLiveRowMode.displayLabel(): String = stringResource(
    when (this) {
        HomeLiveRowMode.CARDS -> R.string.home_row_cards
        HomeLiveRowMode.ON_NOW -> R.string.home_row_on_now
    },
)

/** "28 min. ago": when something was last watched. Where it stands says what the time is about. */
@Composable
internal fun relativeLastWatchedLabel(lastEngagementAt: Long, nowMs: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) {
        RelativeDateTimeFormatter.getInstance(
            ULocale.forLocale(locale), null, RelativeDateTimeFormatter.Style.SHORT, DisplayContext.CAPITALIZATION_FOR_STANDALONE,
        )
    }
    // Under a minute counts as one: "now" would say that it is still on.
    val minutes = ((nowMs - lastEngagementAt) / 60_000L).coerceAtLeast(1)
    val (count, unit) = when {
        minutes < 60 -> minutes to RelativeDateTimeFormatter.RelativeUnit.MINUTES
        minutes < 24 * 60 -> minutes / 60 to RelativeDateTimeFormatter.RelativeUnit.HOURS
        else -> minutes / (24 * 60) to RelativeDateTimeFormatter.RelativeUnit.DAYS
    }
    return formatter.format(count.toDouble(), RelativeDateTimeFormatter.Direction.LAST, unit)
}
