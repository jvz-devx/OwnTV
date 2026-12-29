package tv.own.owntv.ui.stage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** A word or two on a poster ("3 new"), and [spoken] what a screen reader says for it. */
@Immutable
data class PosterLabel(val text: String, val spoken: String)

/** Filled with the accent, so it reads the same over a light and a dark picture. */
@Composable
fun StagePosterLabel(label: PosterLabel, modifier: Modifier = Modifier) {
    val accent = stageAccent
    Text(
        label.text,
        style = stageText(22, 700),
        color = accent.onFill,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(accent.accent, RoundedCornerShape(StageRadii.Plate))
            .padding(horizontal = 10.mpx, vertical = 4.mpx)
            .clearAndSetSemantics { contentDescription = label.spoken },
    )
}
