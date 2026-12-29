package tv.own.owntv.features.episodes

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.ui.stage.PosterLabel

/** "New" for one new episode, "3 new" for more, and nothing without any. */
@Composable
internal fun newEpisodesLabel(count: Int?): PosterLabel? {
    if (count == null || count <= 0) return null
    return PosterLabel(
        text = if (count == 1) stringResource(R.string.episodes_new) else pluralStringResource(R.plurals.episodes_new_count, count, count),
        spoken = pluralStringResource(R.plurals.episodes_new_spoken, count, count),
    )
}
