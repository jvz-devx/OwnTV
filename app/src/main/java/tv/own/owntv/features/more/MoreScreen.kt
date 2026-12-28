package tv.own.owntv.features.more

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tv.own.owntv.core.nav.MainSection

/**
 * The Library as the shell calls it today: only for its own section, so without Downloads and Files in the
 * column. The shell should call [LibraryScreen] for all three sections; this can go then.
 */
@Composable
fun MoreScreen(
    @Suppress("UNUSED_PARAMETER") profileName: String,
    @Suppress("UNUSED_PARAMETER") playlistLabel: String,
    @Suppress("UNUSED_PARAMETER") avatarId: Int,
    @Suppress("UNUSED_PARAMETER") avatarPath: String,
    @Suppress("UNUSED_PARAMETER") onSwitchProfile: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onPickAvatar: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenSettings: (group: Int?, search: Boolean) -> Unit,
    onPlayChannel: (Long) -> Unit,
    onPlayMovie: (Long, Long) -> Unit,
    onPlayEpisode: (seriesId: Long, episodeId: Long, positionMs: Long) -> Unit,
    onOpenSeries: (Long) -> Unit,
    onChildFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onEntryHook: (((() -> Boolean)?) -> Unit)? = null,
    restoreFocus: Boolean = false,
    onRestored: () -> Unit = {},
) {
    LibraryScreen(
        section = MainSection.MORE, onSection = {}, visibleSections = emptySet(),
        onPlayChannel = onPlayChannel, onPlayMovie = onPlayMovie, onPlayEpisode = onPlayEpisode, onOpenSeries = onOpenSeries,
        onChildFocused = onChildFocused, modifier = modifier, onEntryHook = onEntryHook,
        restoreFocus = restoreFocus, onRestored = onRestored,
    )
}
