package tv.own.owntv.features.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.ui.components.OwnTVAvatar
import tv.own.owntv.ui.components.ProfileIcon
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageText

/**
 * A profile's picture or drawn avatar, [size] design pixels square. A profile with neither gets the first
 * letter of its [name] on a disc, or a figure while it has no name yet. On a focused surface the disc turns
 * dark, so it does not disappear into the focus fill.
 */
@Composable
internal fun ProfilePicture(avatarId: Int, imagePath: String, name: String, size: Int, modifier: Modifier = Modifier) {
    if (avatarId != -1 || imagePath.isNotBlank()) {
        OwnTVAvatar(avatarId = avatarId, imagePath = imagePath, modifier = modifier.size(size.mpx))
        return
    }
    val palette = LocalStagePalette.current
    val disc = if (palette.focused) palette.focusInk else StageColors.LineStrong
    val ink = if (palette.focused) palette.focusFill else StageColors.Text
    Box(modifier.size(size.mpx).background(disc, CircleShape), contentAlignment = Alignment.Center) {
        val letter = profileInitial(name)
        if (letter == null) ProfileIcon(ink, Modifier.size((size * 0.8f).mpx))
        else Text(letter, style = stageText(size * 0.46f, 700), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The letter that stands for a profile, or null when the name has none to give. Whole characters only: an emoji is two halves. */
internal fun profileInitial(name: String): String? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return null
    return trimmed.substring(0, trimmed.offsetByCodePoints(0, 1)).uppercase()
}
