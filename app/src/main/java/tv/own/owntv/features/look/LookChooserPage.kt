package tv.own.owntv.features.look

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.player.HUD_SHEET_HEIGHT
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookNotMeasured
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookStillness
import tv.own.owntv.ui.look.lookStillness
import tv.own.owntv.ui.look.showsSecond
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.mpx
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The page that chooses the look: an example of the app with the strip over it, or the example alone.
 *
 * It belongs in the main window and not in a popup, over [lookExampleBackdrop] for the example of [chooser]: only there
 * the picture can move. The focus stays on the page itself the whole time, so no key goes anywhere else.
 *
 * It comes in as other pages do, and the strip after it. When [art] has the drawings of the first example already, that
 * begins with the first frame.
 */
@Composable
fun LookChooserPage(chooser: LookChooser, onClose: () -> Unit, modifier: Modifier = Modifier, art: LookExampleArt = rememberLookExampleArt()) {
    val focus = remember { FocusRequester() }
    val direction = LocalLayoutDirection.current
    // Back counts when it comes up, and only when it went down here: a page before this one may have taken its start.
    var isBackDown by remember { mutableStateOf(false) }

    fun press(key: LookKey, isHeld: Boolean = false) {
        if (chooser.isClosed) return
        chooser.press(key, isHeld)
        if (chooser.isClosed) onClose()
    }

    fun take(event: KeyEvent): Boolean {
        val isDown = event.type == KeyEventType.KeyDown
        if (event.key == Key.Back) {
            if (isDown) {
                isBackDown = true
            } else if (isBackDown) {
                isBackDown = false
                if (!event.nativeKeyEvent.isCanceled) press(LookKey.BACK)
            }
            return true
        }
        val key = when (event.key) {
            Key.DirectionUp -> LookKey.UP
            Key.DirectionDown -> LookKey.DOWN
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> LookKey.OK
            else -> when (event.key.horizontalDirection(direction)) {
                HorizontalDirection.START -> LookKey.START
                HorizontalDirection.END -> LookKey.END
                null -> return false
            }
        }
        if (isDown) press(key, isHeld = event.nativeKeyEvent.repeatCount > 0)
        return true
    }

    // For a Back that does not come as a key.
    BackHandler { press(LookKey.BACK) }
    LookNotMeasured()
    LaunchedEffect(focus) {
        repeat(FOCUS_FRAMES) {
            withFrameNanos { }
            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    val density = LocalDensity.current
    val comesInMs = pageMotionMs(COME_IN_MS)
    var come by remember { mutableFloatStateOf(if (comesInMs == 0) 1f else 0f) }
    LaunchedEffect(art) {
        if (come < 1f) {
            withTimeoutOrNull(DRAWINGS_MS) { art.prepare(chooser.example, density) }
            glide(comesInMs, LinearEasing) { come = it }
        }
        // The other examples then have theirs when they come.
        LookExample.entries.forEach { art.prepare(it, density) }
    }
    val covered by animateFloatAsState(if (chooser.isFull) 0f else 1f, tween(pageMotionMs(PageMotion.PAGE_MS)), label = "strip")
    val cover = remember { LookCover((STRIP_BOTTOM + stripHeight(LookOption.entries.size)).mpx) { covered } }
    LaunchedEffect(chooser, chooser.presses) {
        delay(LookChooser.REST_MS)
        chooser.settle()
        delay(LookChooser.BAR_MS - LookChooser.REST_MS)
        chooser.hideBar()
    }
    DisposableEffect(chooser) { onDispose { chooser.settle() } }

    val still = lookStillLine(chooser.look, chooser.example)
    val second = lookSecondLine(chooser.look, chooser.example)
    val note = when (chooser.option) {
        LookOption.SECOND -> second
        LookOption.MOVEMENT -> still
        else -> null
    }
    val name = if (chooser.isFull) lookExamplePlace(chooser.example) else lookOptionName(chooser.option)
    val value = if (chooser.isFull) "" else listOfNotNull(lookOptionValue(chooser.option, chooser.look), note).joinToString(". ")
    Box(
        modifier.fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent(::take)
            .semantics {
                contentDescription = name
                stateDescription = value
                liveRegion = LiveRegionMode.Polite
            }
            .focusable(),
    ) {
        LookExampleScreen(
            chooser.example, focus = chooser.isFull, keys = chooser.isFull && !chooser.hasBar, art = art,
            arrive = remember { { lerp(COMES_FROM, 1f, come) } }, cover = cover,
        )
        // For a screen reader the page is one item: the row, or the example.
        val place = Modifier.graphicsLayer {
            alpha = PageMotion.Ease.transform(((come - STRIP_FROM) / (1f - STRIP_FROM)).coerceIn(0f, 1f))
            translationY = (1f - alpha) * PageMotion.Shift.toPx()
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.overLookExample(lookStripBottom(chooser.example)).clearAndSetSemantics {}
        when {
            !chooser.isFull -> LookStrip(
                chooser.look, chooser.option, still = still, second = second, modifier = place,
                hints = listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.settings_look_full),
                    stringResource(R.string.common_back) to stringResource(R.string.settings_look_close),
                ),
            )
            chooser.hasBar -> LookBar(lookExamplePlace(chooser.example), lookBarHints(chooser.example), place)
        }
    }
}

/** Why the picture of [example] stands still although [look] moves; null when it does move, or was not asked to. */
@Composable
fun lookStillLine(look: LookChoice, example: LookExample): String? {
    val stillness = lookStillness()
    return when {
        !look.moves -> null
        stillness == LookStillness.ANIMATIONS -> stringResource(R.string.settings_look_animations_off)
        example == LookExample.PLAYER -> stringResource(R.string.settings_look_still_player)
        example == LookExample.DETAILS -> stringResource(R.string.settings_look_still_details)
        !example.screen.canMove || stillness != null -> stringResource(R.string.settings_look_still_now)
        else -> null
    }
}

/** Where the second color of [look] can be seen, when it is not on the screen of [example]; else null. */
@Composable
fun lookSecondLine(look: LookChoice, example: LookExample): String? =
    if (look.pattern == LookPattern.NONE || look.pattern.showsSecond(example.screen)) null else stringResource(R.string.settings_look_second_elsewhere)

/** What stays free under the strip: in the player the picture is in the panel at the bottom, so it goes over that. */
fun lookStripBottom(example: LookExample): Dp = STRIP_BOTTOM.mpx + if (example == LookExample.PLAYER) HUD_SHEET_HEIGHT else 0.dp

/**
 * The place of the strip or the bar on a whole screen: [bottom] from the bottom, with the content of the example. When
 * the interface is so large that it does not fit, it is made smaller as one layer.
 */
fun Modifier.overLookExample(bottom: Dp): Modifier = layout { measurable, constraints ->
    val strip = measurable.measure(Constraints())
    val edge = 24.mpx.roundToPx()
    val scale = min(1f, constraints.maxWidth.toFloat() / (strip.width + 2 * edge))
    val width = (strip.width * scale).roundToInt()
    val start = min(160.mpx.roundToPx(), (constraints.maxWidth - width) / 2)
    val x = if (layoutDirection == LayoutDirection.Rtl) constraints.maxWidth - start - width else start
    val y = constraints.maxHeight - bottom.roundToPx() - (strip.height * scale).roundToInt()
    layout(constraints.maxWidth, constraints.maxHeight) {
        if (scale == 1f) strip.place(x, y) else strip.placeWithLayer(x, y) {
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0f, 0f)
        }
    }
}

private const val FOCUS_FRAMES = 10

/** How long the page takes to come in, and from where on the strip does. */
private const val COME_IN_MS = 340
private const val STRIP_FROM = 0.5f

/** The example begins here on its way: the menu was on the screen before it, so that is there at once. */
private const val COMES_FROM = 0.45f

/** At most so long it waits for its drawings. */
private const val DRAWINGS_MS = 500L
