package tv.own.owntv.features.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.own.owntv.R
import tv.own.owntv.ui.stage.stageStillBack
import tv.own.owntv.ui.theme.mpx
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A drawing of the examples and the size it is made at, in pixels of the design: the largest it is shown at. It is known
 * from the start, because a drawing only tells its shape after it has been read as a whole.
 */
internal class ExampleDrawing(@get:DrawableRes val id: Int, private val width: Float, private val height: Float) {
    fun sizeOn(density: Density): IntSize = with(density) { IntSize(ceil(width.mpx.toPx()).toInt(), ceil(height.mpx.toPx()).toInt()) }

    val shape: Float get() = width / height
}

private fun logo(@DrawableRes id: Int) = ExampleDrawing(id, 118.4f, 74f)
private fun scene(@DrawableRes id: Int) = ExampleDrawing(id, 272f, 153f)

internal object ExampleDrawings {
    val kanaal1 = logo(R.drawable.look_logo_kanaal_1)
    val kanaal2 = logo(R.drawable.look_logo_kanaal_2)
    val kanaal3 = logo(R.drawable.look_logo_kanaal_3)
    val polder4 = logo(R.drawable.look_logo_polder_4)
    val polder5 = logo(R.drawable.look_logo_polder_5)
    val noordzee6 = logo(R.drawable.look_logo_noordzee_6)
    val dijk7 = logo(R.drawable.look_logo_dijk_7)
    val molen8 = logo(R.drawable.look_logo_molen_8)
    val tulpTv = logo(R.drawable.look_logo_tulp_tv)
    val grachtTv = logo(R.drawable.look_logo_gracht_tv)
    val duinTv = logo(R.drawable.look_logo_duin_tv)
    private val logos = listOf(kanaal1, kanaal2, kanaal3, polder4, polder5, noordzee6, dijk7, molen8, tulpTv, grachtTv)

    val haven = scene(R.drawable.look_scene_haven)
    val polder = scene(R.drawable.look_scene_polder)
    val koken = scene(R.drawable.look_scene_koken)
    val natuur = scene(R.drawable.look_scene_natuur)
    val quiz = scene(R.drawable.look_scene_quiz)

    /** Beside the channels. */
    val friesland = ExampleDrawing(R.drawable.look_scene_friesland, 364f, 204.75f)
    val poster = ExampleDrawing(R.drawable.look_poster_polder, 392f, 588f)

    /** The film over the whole screen, half as sharp as that: it is a drawing of a few flat shapes. */
    val film = ExampleDrawing(R.drawable.look_scene_polder, 960f, 540f)

    /** What is on the screen of [example]. */
    fun of(example: LookExample): List<ExampleDrawing> = when (example) {
        LookExample.HOME -> logos + duinTv + listOf(haven, polder, koken, natuur, quiz)
        LookExample.LIVE -> logos + friesland
        LookExample.DETAILS -> listOf(poster)
        LookExample.PLAYER -> listOf(film)
        LookExample.PROFILES -> emptyList()
    }
}

/**
 * The drawn pictures of the examples, made at the size they are shown at and kept for as long as this is: a page holds
 * one for all its examples. Making them takes a moment on a slow television, so that is done beside the main thread;
 * [prepare] does it before an example is shown. For the main thread.
 */
class LookExampleArt internal constructor(private val context: Context) {
    private val made = HashMap<Pair<ExampleDrawing, IntSize>, ImageBitmap>()

    /** One at a time, so what two ask for is made once. */
    private val turn = Mutex()

    /** Makes everything on the screen of [example] that is not there yet, for a screen with this [density]. */
    suspend fun prepare(example: LookExample, density: Density) = ExampleDrawings.of(example).forEach { make(it, it.sizeOn(density)) }

    internal fun ready(drawing: ExampleDrawing, size: IntSize): ImageBitmap? = made[drawing to size]

    /** Null when it cannot be made. */
    internal suspend fun make(drawing: ExampleDrawing, size: IntSize): ImageBitmap? = turn.withLock {
        ready(drawing, size) ?: withContext(Dispatchers.Default) {
            runCatching {
                val source = checkNotNull(context.getDrawable(drawing.id))
                Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).also {
                    source.setBounds(0, 0, size.width, size.height)
                    source.draw(Canvas(it))
                }.asImageBitmap()
            }.getOrNull()
        }?.also { made[drawing to size] = it }
    }
}

@Composable
fun rememberLookExampleArt(): LookExampleArt {
    val context = LocalContext.current.applicationContext
    return remember(context) { LookExampleArt(context) }
}

/** The [drawing] over the whole of its place; what does not fit is cut off on both sides. */
@Composable
internal fun ExamplePicture(art: LookExampleArt, drawing: ExampleDrawing, modifier: Modifier = Modifier) {
    val made = drawing.sizeOn(LocalDensity.current)
    var picture by remember(art, drawing, made) { mutableStateOf(art.ready(drawing, made)) }
    LaunchedEffect(art, drawing, made) { if (picture == null) picture = art.make(drawing, made) }
    val back = stageStillBack
    Box(
        modifier.drawBehind {
            val now = picture ?: return@drawBehind drawRect(back)
            val scale = max(size.width / now.width, size.height / now.height)
            val shown = IntSize((size.width / scale).roundToInt().coerceAtMost(now.width), (size.height / scale).roundToInt().coerceAtMost(now.height))
            drawImage(
                now, IntOffset((now.width - shown.width) / 2, (now.height - shown.height) / 2), shown,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Low,
            )
        },
    )
}
