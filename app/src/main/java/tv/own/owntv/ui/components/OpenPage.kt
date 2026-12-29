package tv.own.owntv.ui.components

import android.content.Context
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import tv.own.owntv.ui.look.LookMotionRest
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.drawnAt
import tv.own.owntv.ui.stage.glide
import tv.own.owntv.ui.stage.pageMotionMs

/** [content] as a page on the [layer], for as long as this is composed. [title] is for a screen reader. */
@Composable
internal fun PageOnLayer(layer: PageLayer, title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val locals = currentCompositionLocalContext
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val comesInMs = pageMotionMs(PageMotion.OVER_MS)
    val goesOutMs = pageMotionMs(PageMotion.OVER_OUT_MS)
    // The picture behind the page would go on moving under it.
    LookMotionRest(true)
    val page = remember(layer) { OpenPage(layer, context, title, direction, locals, density, content, comesInMs) }
    SideEffect {
        page.locals = locals
        page.density = density
        page.content = content
        page.onBack = onBack
        page.goesOutMs = goesOutMs
    }
    DisposableEffect(page) {
        layer.open(page)
        onDispose { layer.close(page) }
    }
}

/** A page over the app, from the moment it is asked for until it has faded away. */
internal class OpenPage(
    private val layer: PageLayer,
    context: Context,
    title: String,
    direction: LayoutDirection,
    locals: CompositionLocalContext,
    density: Density,
    content: @Composable () -> Unit,
    private val comesInMs: Int,
) {
    // What it was given where it was opened. On its way out it goes on with the last of it.
    var locals by mutableStateOf(locals)
    var density by mutableStateOf(density)
    var content by mutableStateOf(content)
    var onBack: () -> Unit = {}
    var goesOutMs = 0

    val frame = PageFrame(context, title, ::end).apply {
        layoutDirection = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }
    private var view: ComposeView? = null
    private var carrier: Composition? = null
    private var isMade by mutableStateOf(false)
    private val keys = PageKeys()

    /** How much of it there is: 1 in its place. */
    private var shown by mutableFloatStateOf(if (comesInMs > 0) PageMotion.START else 1f)
    private var isLeaving by mutableStateOf(false)

    // Not before it has been drawn there. Without animations it has nowhere to come from, and is still not there at once.
    private var hasArrived = false
    val isInPlace: Boolean get() = hasArrived && !isLeaving

    // A BackHandler on the page is asked before the page itself. Those of the app are not on this list.
    private val back = DirectNavigationEventInput()
    private val backOwner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher { onBack() }.apply { addInput(back) }
    }

    /**
     * Makes the view, with nothing on it yet: that comes in the next frame. The [carrier] has no nodes: it hands on
     * everything that was provided where the page was opened, and stays when that place is gone.
     */
    fun make(parent: CompositionContext, owner: ComponentActivity) {
        // The view is not in the window of the activity yet, where it would find these by itself.
        frame.setViewTreeLifecycleOwner(owner)
        frame.setViewTreeViewModelStoreOwner(owner)
        frame.setViewTreeSavedStateRegistryOwner(owner)
        val view = ComposeView(frame.context).also { view = it }
        frame.addView(view)
        carrier = Composition(NoNodes(), parent).apply {
            setContent {
                CompositionLocalProvider(locals) {
                    val here = rememberCompositionContext()
                    SideEffect { view.setParentCompositionContext(here) }
                }
            }
        }
        view.setContent { if (isMade) Moving() }
        view.createComposition()
        isMade = true
    }

    fun take(event: KeyEvent): Boolean {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isOwn = keys.isOwn(event.keyCode, isDown, event.repeatCount)
        val hadFocus = frame.hasFocus()
        if (hadFocus && frame.dispatchKeyEvent(event)) return true
        when (keys.unwanted(event.keyCode, isDown, event.repeatCount, isOwn && !event.isCanceled, hadFocus)) {
            UnwantedKey.BACK -> back.backCompleted()
            UnwantedKey.FOCUS -> frame.requestFocus()
            UnwantedKey.NOTHING -> Unit
            UnwantedKey.SYSTEM -> return false
        }
        return true
    }

    fun leave() {
        frame.isLeaving = true
        if (goesOutMs > 0 && frame.isAttachedToWindow) isLeaving = true else layer.moved(this)
        // Closed again before it was there.
        if (!frame.isAttachedToWindow) end()
    }

    private fun end() {
        view?.disposeComposition()
        view = null
        carrier?.dispose()
        carrier = null
    }

    /** It comes from a little below its place and goes back there, over the app: see [PageMotion]. */
    @Composable
    private fun Moving() {
        LaunchedEffect(isLeaving) {
            val from = shown
            val to = if (isLeaving) 0f else 1f
            glide(if (isLeaving) goesOutMs else comesInMs) { shown = lerp(from, to, it) }
            // Not in the middle of this frame: the page may be taken away now.
            frame.post {
                hasArrived = true
                layer.moved(this@OpenPage)
            }
        }
        CompositionLocalProvider(LocalDensity provides density, LocalNavigationEventDispatcherOwner provides backOwner) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawnAt { Offset(0f, (1f - shown) * PageMotion.Shift.toPx()) }
                    .graphicsLayer {
                        alpha = shown
                        // Each part fades by itself, so no picture of the whole page has to be made first.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .trapAllFocusExit()
                    .focusGroup(),
            ) { content() }
        }
    }
}

private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}
