package tv.own.owntv.features.look

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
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
import kotlinx.coroutines.delay
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.player.HUD_SHEET_HEIGHT
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookNotMeasured
import tv.own.owntv.ui.look.LookStillness
import tv.own.owntv.ui.look.lookStillness
import tv.own.owntv.ui.theme.mpx
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The page that chooses the look: an example of the app with the strip over it, or the example alone.
 *
 * It belongs in the main window and not in a popup, over [lookExampleBackdrop] for the example of [chooser]: only there
 * the picture can move. The focus stays on the page itself the whole time, so no key goes anywhere else.
 */
@Composable
fun LookChooserPage(chooser: LookChooser, onClose: () -> Unit, modifier: Modifier = Modifier) {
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
    LaunchedEffect(chooser, chooser.presses) {
        delay(LookChooser.REST_MS)
        chooser.settle()
        delay(LookChooser.BAR_MS - LookChooser.REST_MS)
        chooser.hideBar()
    }
    DisposableEffect(chooser) { onDispose { chooser.settle() } }

    val name = if (chooser.isFull) stringResource(chooser.example.nameRes) else lookOptionName(chooser.option)
    val value = if (chooser.isFull) "" else lookOptionValue(chooser.option, chooser.look)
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
        LookExampleScreen(chooser.example, focus = chooser.isFull, keys = chooser.isFull && !chooser.hasBar)
        // For a screen reader the page is one item: the row, or the example.
        val place = Modifier.overLookExample(lookStripBottom(chooser.example)).clearAndSetSemantics {}
        when {
            !chooser.isFull -> LookStrip(
                chooser.look, chooser.option, still = lookStillLine(chooser.look, chooser.example), modifier = place,
                hints = listOf(
                    stringResource(R.string.common_ok) to stringResource(R.string.settings_look_full),
                    stringResource(R.string.common_back) to stringResource(R.string.settings_look_close),
                ),
            )
            chooser.hasBar -> LookBar(lookBarHints(), place)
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
        !example.screen.canMove || stillness != null -> stringResource(R.string.settings_look_still_now)
        else -> null
    }
}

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
