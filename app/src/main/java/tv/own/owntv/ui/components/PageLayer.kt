package tv.own.owntv.ui.components

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.view.ViewCompat

/**
 * The pages that lie over the whole app: the programmes of a channel, the details of a film, the languages. They are
 * in the window of the app, because a window of their own costs a slow television several frames to make.
 *
 * Each page is a view of its own over that of the app, and an island. Its focus does not take away that of the app
 * under it, just as the focus of another window would not: what was focused still is when the page closes, and nothing
 * under it notices anything. So the keys do not follow the focus here. The activity gives every key to [take] first,
 * and while a page is open no key gets to the app, not even to look at.
 */
class PageLayer(private val activity: ComponentActivity) {
    private val pages = mutableListOf<OpenPage>()

    /** Those on their way out. */
    private val leaving = mutableListOf<OpenPage>()
    private var view: LayerView? = null

    /** The keys that went down in the app and are not up yet. */
    private val held = LinkedHashMap<Int, KeyEvent>()

    /** What the compositions of the pages belong to. It outlives what opened them: a page goes away softly after that. */
    internal var parent: CompositionContext? = null

    private val app: View? get() = activity.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)

    /** In the small window of picture-in-picture there is only the video. The page is there again after it. */
    var isHidden = false
        set(value) {
            field = value
            update()
        }

    /** A page over the app is visible or still fading out over it. */
    internal val isOpen: Boolean get() = pages.isNotEmpty() || leaving.isNotEmpty()

    /** What came of [event]: null when no page is open and it is for the app. */
    fun take(event: KeyEvent): Boolean? {
        pages.lastOrNull()?.let { return it.take(event) }
        if (event.action == KeyEvent.ACTION_DOWN) held[event.keyCode] = event else held.remove(event.keyCode)
        return null
    }

    internal fun open(page: OpenPage) {
        val view = view ?: LayerView(activity).also {
            view = it
            activity.addContentView(it, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        releaseKeys()
        leaving.forEach(OpenPage::hurry)
        pages += page
        page.make(checkNotNull(parent), activity)
        update()
        // Making the view was the work of this frame. What is on the page comes in the next one.
        view.postOnAnimation { if (page in pages) view.addView(page.frame, MATCH_PARENT, MATCH_PARENT) }
    }

    internal fun close(page: OpenPage) {
        pages -= page
        leaving += page
        update()
        page.leave()
        giveKeyboardBack()
    }

    /** [page] covers the app now, or is gone. */
    internal fun moved(page: OpenPage) {
        if (page in pages) return update()
        leaving -= page
        view?.removeView(page.frame)
        giveKeyboardBack()
    }

    /**
     * Android's keyboard follows the view that last got the focus. That was the page, and the app under it kept its own
     * focus all the time, so nothing tells the keyboard that it is for the app again: it would come up and type nowhere.
     * This is what a view hears when its window is in front again. With another window in front that comes by itself.
     */
    private fun giveKeyboardBack() {
        if (pages.isEmpty()) app?.findFocus()?.takeIf { it.hasWindowFocus() }?.onWindowFocusChanged(true)
    }

    /**
     * The release of a key that opened a page goes to that page. As with a window that loses the focus, the app gets one
     * that says it was called off, so nothing there goes on waiting for it.
     */
    private fun releaseKeys() {
        val app = app ?: return
        val keys = held.values.map {
            KeyEvent(
                it.downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, it.keyCode, 0, it.metaState, it.deviceId, it.scanCode,
                it.flags or KeyEvent.FLAG_CANCELED, it.source,
            )
        }
        held.clear()
        if (keys.isNotEmpty()) app.post { keys.forEach(app::dispatchKeyEvent) }
    }

    private fun update() {
        val top = pages.lastOrNull()
        app?.apply {
            // Nobody sees it under a page that covers it, so it is not drawn either.
            alpha = if (top?.isCovering == true && !isHidden) 0f else 1f
            importantForAccessibility = readable(top == null)
        }
        pages.forEach { it.frame.importantForAccessibility = readable(it === top) }
        view?.alpha = if (isHidden) 0f else 1f
    }

    private fun readable(isReadable: Boolean) =
        if (isReadable) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
}

/** Where a page of a popup goes. Null in a popup with a window of its own: a page in here would lie under that. */
val LocalPageLayer = staticCompositionLocalOf<PageLayer?> { null }

/** Everything that may open a page over the app. */
@Composable
fun PagesOver(layer: PageLayer, content: @Composable () -> Unit) {
    layer.parent = rememberCompositionContext()
    CompositionLocalProvider(LocalPageLayer provides layer, content = content)
}

/** Keeps the focus of the pages to itself, in both directions: see [PageLayer]. */
private class LayerView(context: Context) : FrameLayout(context) {
    override fun requestChildFocus(child: View?, focused: View?) = Unit
    override fun clearChildFocus(child: View?) = Unit
    override fun addFocusables(views: ArrayList<View>?, direction: Int, focusableMode: Int) = Unit
}

/** The view of one page. A mouse cannot reach through it, unless the page [isLeaving]. */
internal class PageFrame(context: Context, title: String, private val onGone: () -> Unit) : FrameLayout(context) {
    var isLeaving = false

    init {
        // A screen reader says that this has opened, and closed.
        ViewCompat.setAccessibilityPaneTitle(this, title)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent) = !isLeaving && (super.dispatchTouchEvent(event) || true)

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent) = !isLeaving && (super.dispatchGenericMotionEvent(event) || true)

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        onGone()
    }
}
