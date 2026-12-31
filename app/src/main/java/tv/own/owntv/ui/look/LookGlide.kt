package tv.own.owntv.ui.look

import android.content.Context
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

/*
 * Coordinates the live background surface from the main thread: when it warms up, when it opens for a screen, when it
 * hands over across page changes, and when it parks or releases under memory pressure.
 */

/** A claim to show on the live background surface. */
internal class LookShow(val claim: LookClaim)

/** For the main thread. */
internal class LookGlides(private val motion: LookMotion) {
    /** Outlives the surface: shaders and static textures stay warm on the chip across visits to the player. */
    private var engine: LookRenderer? = null

    /** There is an engine and no screen that has it: somebody is watching a film. It is kept for when he comes back. */
    var isParked by mutableStateOf(false)
        private set

    /** Live looks that measured STILL or failed on this GPU: stay on today's still picture. */
    private val liveDamaged = HashSet<LookPattern>()

    /** Last page sent to the open live surface, so the next change knows direction and origin. */
    private var lastLivePage: LookPage? = null

    private var isTinted = false

    /** Animations are on, somebody is watching and no video fills the screen. */
    var isAllowed by mutableStateOf(false)

    /** The live background is transitioning toward the screen in front. */
    var isGliding by mutableStateOf(false)
        private set

    /** True while the picture is actively changing on the surface. */
    val isChanging: Boolean get() = isGliding

    fun engine(context: Context): LookRenderer {
        isParked = false
        return engine ?: LookRenderer(context, motion.preferences, motion::shown, ::arrived, motion::failed, ::liveStopped).also { engine = it }
    }

    private fun liveStopped() {
        val pattern = motion.claim?.style?.choice?.pattern
        pattern?.let(liveDamaged::add)
        motion.updateStillPatterns(motion.preferences.stillPatterns.value)
        // When a surface is open, MotionSurface observes stillPatterns, waits for the still picture via
        // motion.close(fadeMs), fades back, and then releases the engine. Otherwise release at once.
        if (motion.claim == null || motion.claim?.open == 0f || pattern?.let(motion.preferences::isStill) != true) {
            motion.shut()
            letGo()
        }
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

    /** Android needs memory. Parked engines or live backgrounds under critical pressure are released. */
    fun trim(critical: Boolean = false) {
        if (isParked) {
            letGo()
        } else if (critical) {
            motion.shut()
            letGo()
        } else {
            engine?.trim()
        }
    }

    fun letGo() {
        isParked = false
        engine?.release()
        engine = null
        isTinted = false
        isGliding = false
        lastLivePage = null
    }

    /** Gives the live background of [style] the [hue] of a title, or its own colors back. */
    fun tint(context: Context, style: LookStyle, hue: LookHue?) {
        if (hue == null && !isTinted) return
        isTinted = hue != null
        if (canLive(style.choice.pattern)) engine(context).liveTint(hue)
    }

    private fun canLive(pattern: LookPattern) = isAllowed && pattern !in liveDamaged && engine?.isLiveReady(pattern) == true

    /** Whether [new] finds the surface open and can continue directly on it. */
    fun takesOver(new: LookClaim): Boolean {
        // The light of the introduction goes on in the same way.
        motion.light?.let { return it.light.state == LookLightState.ON && it.light.canGoOn(new.style, new.fit.spot) }
        val old = motion.claim ?: return false
        if (old.open < 1f && (old.stays || old.open == 0f)) return false
        return old.style.choice.pattern == new.style.choice.pattern && canLive(new.style.choice.pattern)
    }

    /** Starts a transition on the open live surface (or the introduction light) to [claim]. */
    fun go(claim: LookClaim) {
        val spot = claim.fit.spot
        val light = motion.light
        if (light != null) {
            // Until the introduction has gone, that says where it goes.
            if (light.isLeft) isGliding = light.light.goOn(claim.style, spot)
            return
        }
        if (!canLive(claim.style.choice.pattern)) return
        val prev = lastLivePage
        lastLivePage = claim.page
        isGliding = true
        motion.renderer?.liveGo(claim.style, spot, prev, claim.page, motion.hasColumn) ?: stop()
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
     * What is left to do for a screen once its still picture has arrived: cover any fading introduction light,
     * warm up the live background on LookThread in small pieces, and open the surface when ready.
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
        settleLive(context, claim)
    }

    /** Warms up a live background on LookThread in small pieces, then opens the surface when ready. */
    private suspend fun settleLive(context: Context, claim: LookClaim) {
        val pattern = claim.style.choice.pattern
        val isSmall = motion.preferences.isSmall
        if (!claim.stays || !motion.mayOpenSurface(claim.style.choice) || pattern in liveDamaged) return
        if (!canLive(pattern)) {
            val done = CompletableDeferred<Boolean>()
            engine(context).warmLive(claim.style, claim.page, motion.hasColumn, isSmall) { ok ->
                done.complete(ok)
            }
            val ready = done.await()
            if (!ready) {
                val isStillVerdict = motion.preferences.isStill(pattern)
                if (isStillVerdict) motion.updateStillPatterns(motion.preferences.stillPatterns.value)
                if (motion.claim === claim || isStillVerdict) liveDamaged += pattern
                if (isStillVerdict || motion.show == null) letGo()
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
            motion.show = LookShow(claim)
            snapshotFlow { claim.open }.first { it == 1f }
        }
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
        const val SETTLE_MS = 1000L
    }
}
