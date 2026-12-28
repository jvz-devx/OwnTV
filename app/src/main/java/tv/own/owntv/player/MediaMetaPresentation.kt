package tv.own.owntv.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import tv.own.owntv.R
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.player.mediaTypeOfPinKey
import tv.own.owntv.ui.components.ShownTitles
import tv.own.owntv.ui.format.formatSystemTime

/** The name of a channel as the lists show it: "NL: Kanaal 1" is "Kanaal 1". */
internal fun shownChannelName(name: String): String = ProviderTags.parse(name).name

/**
 * What plays, by the name the lists have for it. [isChannel] when the caller knows that it is one. The key says
 * so as well, which the archive of a channel needs, because it plays like a film. The title of a film or an episode
 * is shown as [titles] has it. A file keeps its own.
 */
internal fun MediaMeta.shownTitle(isChannel: Boolean = false, titles: ShownTitles = ShownTitles(emptyList())): String? {
    val channel = isChannel || contentKey?.let(::mediaTypeOfPinKey) in CHANNEL_KEYS
    return if (channel) title?.let(::shownChannelName) else title?.let(titles::of)
}

/** A channel live, and its archive. */
private val CHANNEL_KEYS = setOf("LIVE", "CATCHUP")

/** Formats semantic metadata at the current Compose/resource boundary. */
@Composable
internal fun MediaMeta.localizedSubtitle(): String? {
    val rewind = rewindStartMs
    return if (rewind != null) {
        stringResource(R.string.content_rewind_at, formatSystemTime(LocalContext.current, rewind))
    } else {
        subtitle
    }
}
