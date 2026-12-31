package tv.own.owntv.ui.look

import android.content.Context
import android.util.Log
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The way from the picture of one screen to that of the next, seen from the interface. It decides three things: when
 * the surface goes on for a new screen, when it has to come for a change, and when everything for that is prepared.
 * LookNet.kt knows the shapes and LookRenderer.kt draws them; nothing here runs while a change is on its way.
 */

/**
 * Something that has to come on the surface for a screen: the picture of [claim], or the one at [from], where the way to
 * this screen begins.
 */
internal class LookShow(val claim: LookClaim, val isSmall: Boolean, val from: LookSpot? = null) {
    /** The panel color that lies over the picture at [from] until the surface is there. */
    val panel: Float get() = if (from != null) claim.panel else 0f
}

/** For the main thread. */
internal class LookGlides(private val motion: LookMotion) {
    /** Outlives the surface: the pictures of a look stay on the graphics chip as long as something may move. */
    private var engine: LookRenderer? = null

    /** There is an engine and no screen that has it: somebody is watching a film. It is kept for when he comes back. */
    var isParked by mutableStateOf(false)
        private set
    private var paint: Pair<LookStyle, LookPaint>? = null
    private var loaded: LookStyle? = null

    /** What cannot be loaded is not tried again on every page. */
    private var damaged: LookStyle? = null

    /** A live look that measured STILL or failed on this GPU: stays on today's still picture. */
    private val liveDamaged = HashSet<LookPattern>()

    /** Last page sent to the open live surface, so the next change knows direction and origin. */
    private var lastLivePage: LookPage? = null

    /** The colors for the hue of a title, the last ones that were made: somebody may look into the same film twice. */
    private var tinted: Pair<LookStyle, IntArray>? = null
    private var isTinted = false

    /** Animations are on, somebody is watching and no video fills the screen. */
    var isAllowed by mutableStateOf(false)

    /** The picture is on its way to the screen in front. */
    var isGliding by mutableStateOf(false)
        private set

    /** The picture changes with the screen: it is on its way, or the surface has yet to come for that. */
    val isChanging: Boolean get() = isGliding || motion.claim?.let { it.start != null && it.open == 0f && !it.isReady } == true

    fun engine(context: Context): LookRenderer {
        isParked = false
        return engine ?: LookRenderer(context, motion.preferences, motion::shown, ::arrived, motion::failed, ::liveStopped).also { engine = it }
    }

    private fun liveStopped() {
        motion.claim?.style?.choice?.pattern?.let(liveDamaged::add)
        motion.shut()
    }

    /** There is a screen for it again, also one where nothing moves yet: from here on it is not let go for being idle. */
    fun unpark() {
        isParked = false
    }

    /** No screen has a moving picture any more. */
    fun park() {
        isGliding = false
        isParked = engine != null
    }

    /** Android needs memory. What the screen in front uses stays, except under critical pressure for live looks. */
    fun trim(critical: Boolean = false) {
        if (isParked) {
            letGo()
        } else if (critical && motion.claim?.style?.choice?.pattern?.usesLive == true) {
            motion.shut()
            letGo()
        } else {
            engine?.trim(motion.claim?.fit?.spot)
        }
    }

    fun letGo() {
        isParked = false
        engine?.release()
        engine = null
        paint = null
        loaded = null
        tinted = null
        isTinted = false
        isGliding = false
        lastLivePage = null
    }

    /** Gives the moving picture of [style] the [hue] of a title, or its own colors back. */
    suspend fun tint(context: Context, style: LookStyle, hue: LookHue?) {
        if (style.choice.pattern.usesLive) {
            if (hue == null && !isTinted) return
            isTinted = hue != null
            if (canLive(style.choice.pattern)) engine(context).liveTint(hue)
            return
        }
        // Nothing to do on nearly every page.
        if (hue == null && !isTinted) return
        val other = hue?.let { style.choice.tinted(it, style.tokens) }?.let { style.copy(choice = it) }
        val own = prepared { paintOf(context, style) } ?: return
        val colors = other?.let { wanted -> tinted?.takeIf { it.first == wanted }?.second ?: prepared { LookPaint.colorsOf(wanted.choice, wanted.tokens) } ?: return }
        if (other != null && colors != null) tinted = other to colors
        isTinted = colors != null
        engine(context).tint(style, own, colors)
    }

    private fun canLive(pattern: LookPattern) = isAllowed && pattern !in liveDamaged && engine?.isLiveReady(pattern) == true

    private fun can(style: LookStyle, from: LookSpot, to: LookSpot) = isAllowed && engine?.canGlide(style, from, to) == true

    /**
     * Whether [new] finds the surface open and can have it as it is: the picture is the same, or it can change into the
     * new one. A picture that stands still and is about to cover the surface is the same as what is on it.
     */
    fun takesOver(new: LookClaim): Boolean {
        // The light of the introduction goes on in the same way.
        motion.light?.let { return it.light.state == LookLightState.ON && it.light.canGoOn(new.style, new.fit.spot) }
        val old = motion.claim ?: return false
        if (old.open < 1f && (old.stays || old.open == 0f)) return false
        if (new.style.choice.pattern.usesLive) {
            return old.style.choice.pattern == new.style.choice.pattern && canLive(new.style.choice.pattern)
        }
        return old.isLike(new) || old.style == new.style && can(new.style, old.fit.spot, new.fit.spot)
    }

    /** The still picture on the screen now, when the surface can come for the way from there to [new]. */
    fun startOf(new: LookClaim): ShownPicture? {
        if (new.style.choice.pattern.usesLive) return null
        val old = motion.claim?.takeIf { it.open == 0f && it.style == new.style } ?: return null
        return old.shown?.now?.takeIf { it.spot !== new.fit.spot && can(new.style, it.spot, new.fit.spot) }
    }

    /** From what is on the surface, with [panel] of the panel color over its column, to the picture of [claim]. */
    fun go(claim: LookClaim, panel: Float) {
        val spot = claim.fit.spot
        val light = motion.light
        if (light != null) {
            // Until the introduction has gone, that says where it goes.
            if (light.isLeft) isGliding = light.light.goOn(claim.style, spot)
            return
        }
        if (claim.style.choice.pattern.usesLive) {
            if (!canLive(claim.style.choice.pattern)) return
            val prev = lastLivePage
            lastLivePage = claim.page
            isGliding = true
            motion.renderer?.liveGo(claim.style, spot, prev, claim.page, motion.hasColumn) ?: stop()
            return
        }
        if (!can(claim.style, spot, spot)) return
        isGliding = true
        motion.renderer?.glide(spot, panel) ?: stop()
    }

    fun stop() {
        isGliding = false
    }

    /** Waits until the picture on the surface has come to [claim], or until the surface goes. */
    suspend fun awaitChanged(claim: LookClaim) {
        if (motion.light == null) snapshotFlow { !isGliding || !isAllowed || claim.open < 1f }.first { it }
    }

    /** The light is where it had to go. */
    fun lightArrived() {
        if (motion.light?.isLeft == true) isGliding = false
    }

    private fun arrived(at: LookSpot) {
        if (motion.claim?.fit?.spot === at) isGliding = false
    }

    /**
     * Opens the surface for the way to [claim]. Until it is there the screen draws [from], which is then also the first
     * thing on the surface. False when there is no way or the surface takes too long: the still picture fades in then.
     */
    suspend fun begin(context: Context, claim: LookClaim, from: LookSpot?): Boolean {
        if (claim.open == 1f) return true
        if (claim.style.choice.pattern.usesLive) return false
        if (from == null || from === claim.fit.spot || !can(claim.style, from, claim.fit.spot)) return false
        val show = LookShow(claim, isSmallDevice(context), from)
        motion.show = show
        try {
            withTimeoutOrNull(OPEN_MS) { snapshotFlow { claim.open }.first { it == 1f } }
        } finally {
            if (claim.open < 1f && motion.show === show) motion.show = null
        }
        return claim.open == 1f
    }

    /**
     * What is left to do for a screen once its picture has arrived. One that stays still gives the surface back. One that
     * moves gets a scene of its own, which costs less to draw. And the way to other screens is prepared.
     */
    suspend fun settle(context: Context, claim: LookClaim, fadeMs: Int) {
        val isLight = motion.light != null
        if (!claim.stays && !isLight) cover(claim, if (motion.hasMoved) fadeMs else 0)
        // The screen goes first: it is opening at this very moment.
        delay(SETTLE_MS)
        motion.awaitQuiet()
        if (isLight) {
            cover(claim, if (motion.hasMoved) fadeMs else 0)
            delay(SETTLE_MS)
            motion.awaitQuiet()
        }
        if (claim.style.choice.pattern.usesLive) {
            settleLive(context, claim)
            return
        }
        val hasScene = engine?.hasScene(claim) == true
        if (claim.stays && (claim.open < 1f || !hasScene)) {
            if (!hasScene) {
                val scene = prepared { check ->
                    LookScene.make(claim.request, isSmallDevice(context), { lookFile(context, it) }, paintOf(context, claim.style), check)
                } ?: return
                motion.awaitQuiet()
                engine(context).keep(scene, claim.fit)
            }
            motion.show = LookShow(claim, isSmallDevice(context))
            snapshotFlow { claim.open }.first { it == 1f }
        }
        if (loaded == claim.style || damaged == claim.style) return
        delay(SETTLE_MS)
        val kit = prepared { check -> LookKit.make(claim.style, paintOf(context, claim.style), { lookFile(context, it) }, check = check) }
        if (kit == null) {
            damaged = claim.style
            return
        }
        motion.awaitQuiet()
        val engine = engine(context)
        val style = claim.style
        loaded = style
        engine.load(kit) { isLoaded ->
            if (isLoaded) Log.i(LOOK_TAG, "ready to change with the screen") else damaged = style
            if (!isLoaded && this.engine === engine && loaded == style) loaded = null
        }
    }

    /** Warms up a live background on LookThread in small pieces, then opens the surface when ready. */
    private suspend fun settleLive(context: Context, claim: LookClaim) {
        val pattern = claim.style.choice.pattern
        val isSmall = isSmallDevice(context)
        if (!claim.stays || isSmall || pattern in liveDamaged) return
        if (!canLive(pattern)) {
            val done = CompletableDeferred<Boolean>()
            engine(context).warmLive(claim.style, claim.page, motion.hasColumn, isSmall) { ok ->
                done.complete(ok)
            }
            val ready = done.await()
            if (!ready) {
                liveDamaged += pattern
                return
            }
            motion.tints.hue?.let { hue ->
                isTinted = true
                engine(context).liveTint(hue)
            }
        }
        if (claim.open < 1f) {
            motion.awaitQuiet()
            lastLivePage = claim.page
            motion.show = LookShow(claim, isSmall)
            snapshotFlow { claim.open }.first { it == 1f }
        }
    }

    /** The scene and the kit read the same colors, so they are only made and handed over once. */
    private fun paintOf(context: Context, style: LookStyle): LookPaint = synchronized(this) {
        paint?.takeIf { it.first == style }?.second
            ?: LookPaint.of(style.choice, style.tokens) { lookFile(context, it) }.also { paint = style to it }
    }

    /** The screen draws its picture again and then the surface goes. */
    private suspend fun cover(claim: LookClaim, fadeMs: Int) {
        if (motion.show == null && motion.light == null) return
        if (claim.open > 0f && fadeMs > 0) animate(claim.open, 0f, animationSpec = tween(fadeMs)) { value, _ -> claim.open = value }
        claim.open = 0f
        // The window has to be on the screen like that before there is nothing under it.
        repeat(COVER_FRAMES) { withFrameNanos {} }
        motion.shut()
    }

    private companion object {
        const val OPEN_MS = 500L
        const val SETTLE_MS = 1000L
    }
}
