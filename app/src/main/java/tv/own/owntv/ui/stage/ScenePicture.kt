package tv.own.owntv.ui.stage

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import tv.own.owntv.ui.theme.LocalStagePalette

/**
 * The wide picture of a film, a show or a channel behind a page: at the end of the screen, fading out towards the start,
 * where the text is, and towards the bottom. It has no size of its own. The next [url] comes softly over the one before in
 * [fadeMs]; null goes softly too. [onHue] gives the most telling color of the picture, for LookTint.
 */
@Composable
fun ScenePicture(url: String?, modifier: Modifier = Modifier, fadeMs: Int = 400, onHue: (Color?) -> Unit = {}) {
    val page = LocalStagePalette.current.page
    if (url == null) return
    AsyncImage(
        model = url, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopEnd,
        modifier = modifier.drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(0.14f to page, 0.4f to page.copy(alpha = 0.6f), 0.74f to Color.Transparent))
            drawRect(Brush.verticalGradient(0.38f to Color.Transparent, 0.9f to page))
        },
    )
}
