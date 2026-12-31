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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import tv.own.owntv.ui.look.LookMotionRest
import tv.own.owntv.ui.stage.PageMotion
import tv.own.owntv.ui.stage.PosterFlight
import tv.own.owntv.ui.stage.drawnAt
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.StageColors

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
    val scene = LocalPageScene.current
    val page = remember(layer) { OpenPage(layer, context, title, direction, locals, density, content, scene, isSoft = comesInMs > 0) }
    SideEffect {
        page.locals = locals
        page.density = density
        page.content = content
        page.onBack = onBack
        page.leavesSoftly = goesOutMs > 0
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
    /** Null for a page that is faded as a whole. */
    private val ownScene: PageScene?,
    private val isSoft: Boolean,
) {
    // What it was given where it was opened. On its way out it goes on with the last of it.
    var locals by mutableStateOf(locals)
    var density by mutableStateOf(density)
    var content by mutableStateOf(content)
    var onBack: () -> Unit = {}
    var leavesSoftly = false

    val frame = PageFrame(context, title, ::end).apply {
        layoutDirection = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }
    private var view: ComposeView? = null
    private var carrier: Composition? = null
    private var isMade by mutableStateOf(false)
    private val keys = PageKeys()

    /** How much of it there is. */
    private val scene = (ownScene ?: PageScene()).apply { if (isSoft) prepare() }
    private val flight = scene.poster?.let { PosterFlight(context, it) }
    private var isLeaving by mutableStateOf(false)

    // Not before that has been drawn. Without animations it has nowhere to come from, and is still not there at once.
    private var isSolid = false

    /** Nothing of the app can be seen through it. */
    val isCovering: Boolean get() = isSolid && !isLeaving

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
        flight?.let {
            it.prepare()
            frame.addView(it.view, 0, 0)
        }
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
            // The view comes into the window in the frame after the page was opened. A key before that has nothing to land
            // on yet, and Compose does not bear being asked for the focus then.
            UnwantedKey.FOCUS -> if (frame.isAttachedToWindow) frame.requestFocus()
            UnwantedKey.NOTHING -> Unit
            UnwantedKey.SYSTEM -> return false
        }
        return true
    }

    fun leave() {
        frame.isLeaving = true
        if (leavesSoftly && frame.isAttachedToWindow) isLeaving = true else layer.moved(this)
        // Closed again before it was there.
        if (!frame.isAttachedToWindow) end()
    }

    /** Another page opens while this one is still on its way out. */
    fun hurry() {
        flight?.drop()
    }

    private fun end() {
        flight?.drop()
        view?.disposeComposition()
        view = null
        carrier?.dispose()
        carrier = null
    }

    /**
     * The background first, then the text from a little below its place. The poster of the card starts in the first frame
     * after the page has been drawn: before that it would stand still in the air.
     */
    private suspend fun comeIn() {
        if (isSoft) {
            var up: PosterFlight? = null
            var isFirst = true
            var end = PageScene.TEXT_FROM + PageScene.TEXT
            steadily { ms ->
                if (isFirst && scene.fliesIn) {
                    up = flight?.takeIf { it.toPage(scene.place) }
                    end = maxOf(end, up?.ms ?: 0f)
                }
                isFirst = false
                scene.cover = partOf(ms, 0f, PageScene.COVER)
                if (scene.cover == 1f && !isSolid) nowSolid()
                scene.text = PageMotion.Ease.transform(partOf(ms, PageScene.TEXT_FROM, PageScene.TEXT))
                scene.rise = 1f - scene.text
                val flying = up
                flying?.leaveCard(ms)
                if (flying == null) {
                    scene.art = scene.text
                } else if (flying.isUp) {
                    flying.at(PageMotion.Ease.transform(partOf(ms, 0f, flying.ms)))
                    if (ms >= flying.ms) {
                        scene.art = 1f
                        flying.land()
                    }
                }
                ms < end
            }
        }
        scene.arrive()
        if (!isSolid) nowSolid()
    }

    private fun nowSolid() {
        isSolid = true
        // Not in the middle of this frame: it has to be drawn once.
        frame.post { if (!isLeaving) layer.moved(this) }
    }

    /** The text first, then the background. With Back the poster goes home, from wherever it is. */
    private suspend fun goOut() {
        val cover = scene.cover
        val text = scene.text
        val art = scene.art
        val home = flight?.takeIf { scene.goesBack && it.toCard(scene.place) }
        if (home == null) flight?.drop()
        val card = home?.card ?: 1f
        val out = PageScene.COVER_OUT_FROM + PageScene.COVER_OUT
        val end = maxOf(out, home?.let { it.ms + PageScene.LAND } ?: 0f)
        steadily { ms ->
            scene.text = text * (1f - partOf(ms, 0f, PageScene.TEXT_OUT))
            scene.cover = cover * (1f - partOf(ms, PageScene.COVER_OUT_FROM, PageScene.COVER_OUT))
            if (home == null) {
                scene.art = art * (1f - partOf(ms, 0f, PageScene.COVER_OUT))
            } else {
                scene.art = 0f
                home.meetCard(ms, card)
                if (home.isUp) {
                    home.at(PageMotion.Ease.transform(partOf(ms, 0f, home.ms)))
                    home.fade(1f - partOf(ms, home.ms, PageScene.LAND))
                }
            }
            ms < end
        }
        // Not in the middle of this frame: the page is taken away now.
        frame.post { layer.moved(this) }
    }

    @Composable
    private fun Moving() {
        LaunchedEffect(isLeaving) { if (isLeaving) goOut() else comeIn() }
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalNavigationEventDispatcherOwner provides backOwner,
            // For this page only, not for one it opens itself.
            LocalPageScene provides null,
        ) {
            val page = StageColors.Page
            // A page with a scene of its own fades its parts itself.
            val fades = if (ownScene != null) Modifier else {
                Modifier
                    .drawBehind { if (scene.text < 1f) drawRect(page, alpha = scene.cover) }
                    .drawnAt { Offset(0f, scene.rise * PageMotion.Shift.toPx()) }
                    .graphicsLayer {
                        alpha = scene.text
                        // Each part fades by itself, so no picture of the whole page has to be made first.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
            }
            Box(Modifier.fillMaxSize().then(fades).trapAllFocusExit().focusGroup()) { content() }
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
