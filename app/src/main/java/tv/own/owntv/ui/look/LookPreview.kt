package tv.own.owntv.ui.look

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import org.koin.compose.koinInject
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.LocalStagePalette

/**
 * Home with [choice] behind it, as small as this is: the still picture of the real page, by the same painters, in the
 * colors of the palette and the accent around it. It lies as on the screen, with its foot at the bottom of this.
 *
 * It is drawn from one small bitmap that is made once, so going from one look to another only draws another bitmap. Until
 * that is there it is the bare page. Nothing moves in it: that is for the full example.
 */
@Composable
internal fun Modifier.lookPreview(choice: LookChoice): Modifier {
    val pictures = koinInject<LookPictures>()
    DisposableEffect(pictures) {
        pictures.openPreviews()
        onDispose { pictures.closePreviews() }
    }
    val palette = LocalStagePalette.current
    val still = lookStillOf(LookScreen.HOME, choice)
    val request = still?.request
    val ready = remember(request) { request?.let(pictures::preview) }
    var image by remember(request) { mutableStateOf(ready) }
    var shown by remember(request) { mutableFloatStateOf(if (ready != null) 1f else 0f) }
    val fadeMs = pageMotionMs(LOOK_FADE_MS)
    LaunchedEffect(request) {
        if (request == null || image != null) return@LaunchedEffect
        image = pictures.makePreview(request)
        if (fadeMs > 0) animate(0f, 1f, animationSpec = tween(fadeMs)) { value, _ -> shown = value } else shown = 1f
    }
    val density = LocalDensity.current
    val menu = with(density) { StageFrame.Nav.toPx() }
    val column = with(density) { StageFrame.Column.toPx() }
    val screenWidth = LocalWindowInfo.current.containerSize.width
    // Where it is not in the picture the column has its own fill, as on the page.
    val hasPanel = !choice.pattern.coversColumn(LookScreen.HOME)
    return drawBehind {
        val scale = if (screenWidth > 0) size.width / screenWidth else 1f
        mirrored {
            if (still == null) {
                drawRect(palette.page)
            } else {
                val picture = image?.let { ShownPicture(it, still.spot, still.ground) }
                if (picture == null || shown < 1f) page(null, still.ground, null, menu * scale)
                if (picture != null) page(picture, still.ground, null, menu * scale, alpha = shown)
            }
            if (hasPanel) drawRect(palette.panel, Offset(menu * scale, 0f), Size(column * scale, size.height))
        }
    }
}
