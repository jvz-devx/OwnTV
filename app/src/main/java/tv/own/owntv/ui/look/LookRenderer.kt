package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import tv.own.owntv.BuildConfig
import tv.own.owntv.R

/**
 * Draws a look on a surface behind the interface, on a thread of its own. The interface never waits for it.
 *
 * At rest that is a [LookScene]. Between two screens it is the [LookKit]: one shape on its way from the one to the other.
 * The textures outlive the surface, so with a still background everything is ready and only the surface has to come.
 *
 * What a pixel costs at rest: two reads in the pattern and the colors plus one more (the color without chroma, or the
 * grain), and a little arithmetic in half precision. On the way there is one more read, of the other pattern. Where the
 * pattern reads is worked out per corner of a cell, not per pixel, and only cells with something in them are drawn: see
 * README.md in tools/look for the numbers. A picture makes nothing in memory: what it needs is kept.
 *
 * After a failure the still picture stays. All functions are for the main thread.
 */
internal class LookRenderer(
    context: Context,
    private val preferences: LookPreferences,
    private val onShown: (LookShow) -> Unit,
    private val onGlided: (LookSpot) -> Unit,
    onFailed: () -> Unit,
    private val onLiveStopped: () -> Unit = {},
) : LookThread("look", hasMask = false, onFailed) {
    private val app = context.applicationContext

    /** How long one picture of the movement takes until the graphics chip has it done, in ms; 0 when it is not known. */
    @Volatile
    var pictureMs = 0f
        private set

    /** The live pattern that is warm and ready on the chip, or null until warm-up finishes (or if STILL). */
    @Volatile
    private var liveReadyPattern: LookPattern? = null

    fun isLiveReady(pattern: LookPattern): Boolean = liveReadyPattern == pattern

    /** Between which pictures it can go: only once everything for that is on the graphics chip, so no change waits for it. */
    private var glides: Pair<LookStyle, List<LookSpot>>? = null

    /** What there is a scene for on the graphics chip, or on its way there. */
    private val kept = ArrayList<Kept>()

    private class Kept(val request: LookRequest, val fit: LookFit) {
        val style = styleOf(request, fit)
    }

    // From here on only used by the thread.
    private val chip by lazy { LookChip(app) }
    private var kit: DrawnKit? = null

    /** The one that is on its way to the chip. */
    private var coming: DrawnKit? = null
    private val scenes = ArrayList<DrawnScene>()
    private var show: LookShow? = null
    private val shares = LookShares()
    private var spot: LookSpot? = null
    private var style: LookStyle? = null
    private var isRtl = false
    private var isShown = false
    private var tempo = LookTempo()
    private var go = false
    private var lastMs = 0L

    private var live: LookLive? = null
    private var comingLive: LookLive? = null
    private var comingLiveDone: ((Boolean) -> Unit)? = null
    private var livePage: LookPage? = null
    private var liveHasColumn = false
    private var liveWasChanging = false
    private var lastLiveNanos = 0L

    /** The last one, kept: at rest and in a change nothing is made for a picture. */
    private var frame: LookFrame? = null
    private var stride = LookStride()

    /** What [stride] is about, for [LookPreferences.speedOf]. */
    private var device = ""
    private val next = Choreographer.FrameCallback { nanos -> guarded { move(nanos / 1_000_000) } }
    private var isSkipped = false
    private val nextOfScreen = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            isSkipped = stride.isHalf && !isSkipped
            if (isSkipped) screen.postFrameCallback(this) else guarded { move(nanos / 1_000_000) }
        }
    }
    private val nextLive = object : Choreographer.FrameCallback {
        override fun doFrame(nanos: Long) {
            val active = live
            if (!isShown || active == null) return
            val skip = active.wantsHalfRate && (active.isChanging || active.restIntervalMs == 0L)
            isSkipped = skip && !isSkipped
            if (isSkipped) {
                screen.postFrameCallback(this)
                return
            }
            guarded { stepLive(nanos) }
        }
    }

    /**
     * Warms up a live background ([LookPattern.usesLive]) in small posted pieces on this thread so nothing blocks
     * the main thread or prevents surface detach. Until [onReady] fires true, the app uses today's still change.
     */
    fun warmLive(
        style: LookStyle,
        page: LookPage,
        hasColumn: Boolean,
        isSmall: Boolean,
        onReady: (Boolean) -> Unit,
    ) {
        val pattern = style.choice.pattern
        if (liveReadyPattern != pattern) liveReadyPattern = null
        post {
            egl.open()
            liveHasColumn = hasColumn
            livePage = page
            val current = live
            if (current != null && current.pattern == pattern && current.isWarm && current.level != LookLevel.STILL) {
                current.updateStyle(style)
                liveReadyPattern = pattern
                main.post { onReady(true) }
                return@post
            }
            comingLive?.release()
            comingLive = null
            comingLiveDone?.let { oldDone -> main.post { oldDone(false) } }
            comingLiveDone = null
            live?.release()
            live = null
            val created = createLive(style)
            if (created == null) {
                main.post { onReady(false) }
                return@post
            }
            comingLive = created
            comingLiveDone = onReady
            val steps = created.warmSteps
            for (step in 0 until steps) {
                post {
                    if (comingLive !== created) return@post
                    try {
                        created.warmStep(step)
                    } catch (e: Exception) {
                        refuseLive(created, e, onReady)
                    } catch (e: OutOfMemoryError) {
                        refuseLive(created, e, onReady)
                    }
                }
            }
            post {
                if (comingLive !== created) return@post
                try {
                    val ok = created.finishWarm(preferences, isSmall)
                    comingLive = null
                    comingLiveDone = null
                    if (ok) {
                        live = created
                        liveReadyPattern = pattern
                        main.post { onReady(true) }
                    } else {
                        created.release()
                        liveReadyPattern = null
                        main.post { onReady(false) }
                    }
                } catch (e: Exception) {
                    refuseLive(created, e, onReady)
                } catch (e: OutOfMemoryError) {
                    refuseLive(created, e, onReady)
                }
            }
        }
    }

    private fun createLive(style: LookStyle): LookLive? = when (style.choice.pattern) {
        LookPattern.GLOW -> GlowLive(app, chip, preferences, style)
        LookPattern.FLOW -> FlowLive(app, chip, preferences, style)
        LookPattern.RINGS -> RingsLive(app, chip, preferences, style)
        LookPattern.SILK -> SilkLive(app, chip, preferences, style)
        LookPattern.RIBBED -> RibbedLive(app, chip, preferences, style)
        else -> null
    }

    private fun refuseLive(created: LookLive, e: Throwable, onReady: (Boolean) -> Unit) {
        Log.w(LOOK_TAG, "live look unavailable", e)
        if (comingLive === created) {
            comingLive = null
            comingLiveDone = null
        }
        created.release()
        chip.forgetErrors()
        liveReadyPattern = null
        main.post { onReady(false) }
    }

    /** Starts an interruptible directional transition on the active live background. */
    fun liveGo(style: LookStyle, spot: LookSpot, from: LookPage?, to: LookPage, hasColumn: Boolean) = post {
        val active = live ?: run {
            main.post { onGlided(spot) }
            return@post
        }
        if (active.pattern != style.choice.pattern) {
            main.post { onGlided(spot) }
            return@post
        }
        this.style = style
        this.spot = spot
        liveHasColumn = hasColumn
        active.updateStyle(style)
        val prev = from ?: livePage
        val changed = prev == null || prev.id != to.id || prev.screen != to.screen
        livePage = to
        if (changed) {
            active.go(prev, to, hasColumn)
            liveWasChanging = true
        } else {
            active.setColumn(hasColumn)
            if (!active.isChanging) main.post { onGlided(spot) }
        }
        if (isShown) startLiveLoop()
    }

    /** Updates whether the active screen has a column beside the menu. */
    fun liveColumn(hasColumn: Boolean) = post {
        liveHasColumn = hasColumn
        val active = live ?: return@post
        active.setColumn(hasColumn)
        if (isShown && show?.claim?.style?.choice?.pattern?.usesLive == true && active.isChanging) {
            startLiveLoop()
        }
    }

    /** Applies or clears film/show hue tint on the active live background. */
    fun liveTint(hue: LookHue?) = post {
        val active = live ?: return@post
        active.setTint(hue)
        if (isShown && show?.claim?.style?.choice?.pattern?.usesLive == true) {
            startLiveLoop()
        }
    }

    /**
     * Everything to go from any screen in this style to any other. It may come before there is a surface, or after.
     * When the graphics chip does not take it, only the change is missing: [onLoaded] hears that, and the rest goes on.
     */
    fun load(kit: LookKit, onLoaded: (Boolean) -> Unit) {
        glides = null
        post {
            egl.open()
            this.kit?.release()
            this.kit = null
            coming?.release()
            val new = DrawnKit(chip, kit)
            coming = new
            // One part at a time: what the screen needs in between, such as letting go of a surface, does not wait for all of it.
            repeat(new.parts) { part -> post { if (coming === new) put(new, kit, part, onLoaded) } }
        }
    }

    private fun put(new: DrawnKit, kit: LookKit, part: Int, onLoaded: (Boolean) -> Unit) {
        try {
            new.put(kit, part)
        } catch (e: Exception) {
            refused(e)
        } catch (e: OutOfMemoryError) {
            refused(e)
        }
        if (coming != null && part < new.parts - 1) return
        val drawn = coming
        coming = null
        this.kit = drawn
        stride = drawn?.let(::measure) ?: LookStride()
        // What is on the screen stays; from now on it can go somewhere.
        if (kit.style == style) drawn?.indexOf(spot)?.takeIf { it >= 0 }?.let { shares.stand(it, kit.places[it].spot.columnShare) }
        val ways = drawn?.let { kit.style to kit.places.map(LookPlace::spot) }
        main.post {
            glides = ways
            onLoaded(ways != null)
        }
    }

    /** How fast this device is with it has to be known before the first change, not halfway. Only a good result is kept. */
    private fun measure(kit: DrawnKit): LookStride? = try {
        val pattern = kit.style.choice.pattern
        val isSmall = isSmallDevice(app)
        val width = pattern.bufferWidth(isSmall)
        val height = pattern.bufferHeight(isSmall)
        device = chip.deviceOf(width, height)
        val known = preferences.speedOf(pattern.name, device)
        // Also when it is known: a driver does some of its work only when it draws a thing for the first time.
        val ms = if (known > 0f) known.also { kit.time(width / 8, height / 8, times = 1) } else kit.time(width, height, times = 4)
        Log.i(LOOK_TAG, "a change: $ms ms a picture")
        LookStride(ms).also { if (known == 0f && !it.isHalf) preferences.keepSpeed(pattern.name, device, ms) }
    } catch (e: LookGraphicsException) {
        Log.w(LOOK_TAG, "no measurement", e)
        chip.forgetErrors()
        null
    }

    private fun refused(e: Throwable) {
        Log.w(LOOK_TAG, "no change with the screen", e)
        coming?.release()
        coming = null
        chip.forgetErrors()
    }

    fun canGlide(style: LookStyle, from: LookSpot, to: LookSpot) = glides?.let { it.first == style && from in it.second && to in it.second } == true

    fun hasScene(claim: LookClaim): Boolean = kept.any { it.request == claim.request && it.fit == claim.fit }

    /**
     * Puts [scene] on the graphics chip. It stays there as long as this look does, so who comes back to a screen has it at
     * once. There is one for each picture of a look, four at most. It needs no surface.
     */
    fun keep(scene: LookScene, fit: LookFit) {
        val new = Kept(scene.request, fit)
        kept.removeAll { it.style != new.style || it.fit.spot === fit.spot }
        kept += new
        post {
            egl.open()
            drop { it.style != new.style || it.spot === fit.spot }
            scenes += DrawnScene(chip, scene, fit)
            LookChip.check("scene")
        }
    }

    /**
     * Only what is needed for the picture at [spot] stays; the ways to other screens as well, those are for every screen. And
     * what is on the surface: that can still be the screen before it, which goes on until the surface has gone.
     */
    fun trim(spot: LookSpot?) {
        kept.removeAll { it.fit.spot !== spot }
        post {
            val shown = this.spot.takeIf { show != null }
            drop { it.spot !== spot && it.spot !== shown }
            if (show == null) live?.releaseTargets()
            chip.trim()
        }
    }

    private inline fun drop(which: (DrawnScene) -> Boolean) {
        for (i in scenes.indices.reversed()) if (which(scenes[i])) scenes.removeAt(i).release()
    }

    /**
     * Shows [show]. A new picture begins at its start, which is the still one, and [onShown] hears when it is on the
     * screen. With [goesOn] the shape is there already and this only brings its scene: nobody sees that.
     */
    fun show(show: LookShow, isRtl: Boolean, goesOn: Boolean) {
        onSurface {
            egl.open()
            this.isRtl = isRtl
            if (show.claim.style.choice.pattern.usesLive) {
                this.style = show.claim.style
                live?.updateStyle(show.claim.style)
                if (goesOn && isShown) return@onSurface
                this.show = show
                this.spot = show.claim.fit.spot
                this.livePage = show.claim.page
                begin()
                return@onSurface
            }
            live?.releaseTargets()
            if (goesOn && isShown) {
                // It may be on its way somewhere else by now. Then the scene waits until that is its place.
                if (!shares.isGliding && spot === show.claim.fit.spot && !tempo.isMoving(go)) draw()
                return@onSurface
            }
            this.show = show
            style = show.claim.style
            spot = show.from ?: show.claim.fit.spot
            val at = kit?.takeIf { it.style == style }?.indexOf(spot) ?: -1
            // What was on its way to something else ends here, also when that was in another look.
            if (at >= 0) shares.stand(at, panelOver(show.panel, spot!!.columnShare)) else shares.stand(shares.target, shares.column)
            begin()
        }
    }

    /**
     * From what is on the screen now, also halfway to something else, to the picture at [to]. [panel]: how much of the
     * panel color the last screen had over the column. That is gone at once, so from here on the surface shows it.
     */
    fun glide(to: LookSpot, panel: Float) = post {
        val at = kit?.takeIf { it.style == style }?.indexOf(to) ?: -1
        if (at < 0 || !isShown) {
            main.post { onGlided(to) }
            return@post
        }
        spot = to
        val wasGliding = shares.isGliding
        shares.go(at, to.columnShare, panelOver(panel, shares.column))
        if (!shares.isGliding) {
            main.post { onGlided(to) }
            return@post
        }
        kit?.choose(shares)
        // Already on its way to something else: the next picture of the screen goes the new way.
        if (wasGliding) return@post
        screen.removeFrameCallback(next)
        lastMs = SystemClock.uptimeMillis()
        isSkipped = false
        screen.postFrameCallback(nextOfScreen)
    }

    /** Whether it moves by itself. It gets going and comes to rest slowly, and at rest nothing is drawn. */
    fun move(go: Boolean) = post {
        if (this.go == go) return@post
        this.go = go
        if (show?.claim?.style?.choice?.pattern?.usesLive == true) {
            if (isShown && (go || live?.isChanging == true)) startLiveLoop()
            else if (!go && live?.isChanging == false) screen.removeFrameCallback(nextLive)
            return@post
        }
        if (!shares.isGliding) plan()
    }

    /**
     * Goes slowly to [colors], which are those of [style] in another hue, or back to the ones in its [paint]. This needs no
     * movement and waits for no key: a table is mixed a few times, and after that everything costs what it did.
     */
    fun tint(style: LookStyle, paint: LookPaint, colors: IntArray?) = post {
        egl.open()
        // The surface still has the look before this one, and goes on with the colors of that until it goes.
        if (isShown && style != this.style) return@post chip.tintLater(style, colors)
        chip.tint(style, paint, colors)
        // A new surface begins in the hue the still picture has by then.
        if (!isShown) chip.tint.stand() else if (!shares.isGliding) plan()
    }

    override fun begin() {
        val show = show ?: return
        val pattern = show.claim.style.choice.pattern
        isShown = false
        if (!egl.hasSurface || width != pattern.surfaceWidth(show.isSmall) || height != pattern.surfaceHeight(show.isSmall)) return
        rest()
        tempo = LookTempo()
        go = false
        pictureMs = 0f
        if (pattern.usesLive) {
            val active = live?.takeIf { it.pattern == pattern && it.isWarm && it.level != LookLevel.STILL } ?: return
            active.updateStyle(show.claim.style)
            active.stand(show.claim.page, liveHasColumn)
            first { present { active.draw(0f, width, height, isRtl, moving = false) } }
            LookChip.check("first")
            isShown = true
            lastLiveNanos = System.nanoTime()
            handler.postDelayed({ if (!isEnded && isShown && this.show === show) main.post { onShown(show) } }, SHOWN_MS)
            return
        }
        chip.tint.stand()
        first { draw() }
        LookChip.check("first")
        isShown = true
        handler.postDelayed({ if (!isEnded && isShown && this.show === show) main.post { onShown(show) } }, SHOWN_MS)
    }

    private fun startLiveLoop() {
        screen.removeFrameCallback(nextLive)
        if (!isShown || live == null) return
        lastLiveNanos = System.nanoTime()
        isSkipped = false
        screen.postFrameCallback(nextLive)
    }

    private fun stepLive(nanos: Long) {
        val active = live ?: return
        if (!isShown) return
        val dtSec = if (lastLiveNanos == 0L) 1f / 60f else ((nanos - lastLiveNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastLiveNanos = nanos
        val wasChanging = liveWasChanging || active.isChanging
        val ms = present { active.draw(dtSec, width, height, isRtl, go) }
        if (!ms.isNaN()) {
            if (wasChanging) active.tookFrame(ms)
            else pictureMs = if (pictureMs == 0f) ms else pictureMs + (ms - pictureMs) * 0.1f
        }
        val stillChanging = active.isChanging
        liveWasChanging = stillChanging
        if (wasChanging && !stillChanging) {
            LookChip.check("live")
            spot?.let { main.post { onGlided(it) } }
            if (active.endChange(preferences) && active.level == LookLevel.STILL) {
                liveReadyPattern = null
                rest()
                main.post(onLiveStopped)
                return
            }
        }
        if (stillChanging) {
            screen.postFrameCallback(nextLive)
        } else if (go) {
            val waitMs = active.restIntervalMs
            if (waitMs > 0L) screen.postFrameCallbackDelayed(nextLive, waitMs)
            else screen.postFrameCallback(nextLive)
        }
    }

    private fun plan() {
        screen.removeFrameCallback(next)
        if (!isShown || !tempo.isMoving(go) && !chip.tint.isMoving) return
        lastMs = SystemClock.uptimeMillis()
        slowly(next, lastMs)
    }

    private fun move(now: Long) {
        if (!isShown) return
        val passed = (now - lastMs).coerceAtLeast(0)
        lastMs = now
        // The waves run on during a change: they are the same for every picture of a look.
        if (tempo.isMoving(go)) tempo.step(passed.coerceAtMost(2 * PICTURE_MS) / 1000f, go)
        val wasGliding = shares.isGliding
        // A change comes first, and the hue after it.
        if (!wasGliding) chip.tint.step(passed.coerceAtMost(2 * PICTURE_MS).toFloat())
        shares.step(passed.toFloat())
        draw()
        if (shares.isGliding) {
            screen.postFrameCallback(nextOfScreen)
            return
        }
        if (wasGliding) {
            LookChip.check("change")
            spot?.let { main.post { onGlided(it) } }
            // A poor one is not kept: then it is measured again at the next start.
            if (stride.decide()) kit?.let { preferences.keepSpeed(it.style.choice.pattern.name, device, if (stride.isHalf) 0f else stride.ms) }
        }
        if (tempo.isMoving(go) || chip.tint.isMoving) slowly(next, now)
    }

    private fun draw() {
        val glides = shares.isGliding
        val kit = kit?.takeIf { it.style == style }
        val still = if (glides) null else stillAt(spot)
        chip.wear(style)
        val frame = frameOf(show!!.claim.style)
        val ms = present {
            when {
                still != null -> still.draw(frame)
                kit != null && kit.indexOf(spot) >= 0 -> kit.draw(frame, shares)
                else -> throw LookGraphicsException("nothing to draw", 0)
            }
        }
        if (ms.isNaN()) return
        if (glides) stride.took(ms) else pictureMs = if (pictureMs == 0f) ms else pictureMs + (ms - pictureMs) * 0.1f
    }

    private fun stillAt(spot: LookSpot?): DrawnScene? {
        for (i in scenes.indices) scenes[i].let { if (it.spot === spot && it.style == style) return it }
        return null
    }

    private fun frameOf(style: LookStyle): LookFrame {
        val side = if (isRtl) -1f else 1f
        frame?.let { if (it.style === style && it.tempo === tempo && it.side == side && it.width == width && it.height == height) return it }
        return LookFrame(style, tempo, side, width, height).also { frame = it }
    }

    override fun left() {
        show = null
        shares.stand(shares.target, shares.column)
        live?.releaseTargets()
    }

    override fun rest() {
        screen.removeFrameCallback(next)
        screen.removeFrameCallback(nextOfScreen)
        screen.removeFrameCallback(nextLive)
        liveWasChanging = false
        isShown = false
    }

    override fun closed() {
        comingLive?.release()
        comingLive = null
        comingLiveDone?.let { oldDone -> main.post { oldDone(false) } }
        comingLiveDone = null
        live?.release()
        live = null
        liveReadyPattern = null
    }
}

/**
 * The size of the surface in pixels. It always covers the whole screen, also under a small picture: with another size for
 * another screen every change would begin and end with a flash. The empty part is only wiped.
 */
internal fun LookPattern.bufferWidth(isSmall: Boolean) = SCREEN_WIDTH / steps(isSmall).first
internal fun LookPattern.bufferHeight(isSmall: Boolean) = SCREEN_HEIGHT / steps(isSmall).second

/** Surface size used by [LookSurfaceView]: live looks draw crisp edges and grain at full 1920x1080. */
internal fun LookPattern.surfaceWidth(isSmall: Boolean) = if (usesLive && !isSmall) SCREEN_WIDTH else bufferWidth(isSmall)
internal fun LookPattern.surfaceHeight(isSmall: Boolean) = if (usesLive && !isSmall) SCREEN_HEIGHT else bufferHeight(isSmall)

internal const val SCREEN_WIDTH = 1920
internal const val SCREEN_HEIGHT = 1080

/** What the pictures on one surface have in common: in which look, how far the waves are, and on what. It is kept. */
internal class LookFrame(val style: LookStyle, val tempo: LookTempo, val side: Float, val width: Int, val height: Int) {
    val pattern = style.choice.pattern
    val skip = if (pattern == LookPattern.GLOW) (SCREEN_WIDTH / width - 1) / 2f else 0f

    /** The column on the surface. */
    val columnFrom = style.columnFrom * width / SCREEN_WIDTH
    val columnTo = style.columnTo * width / SCREEN_WIDTH

    /** Three numbers per wave, and two: see look_place.vert. What a wave is stays the same, where it is does not. */
    val waveValues = FloatArray(LookChip.WAVES * 3)
    val reachValues = FloatArray(LookChip.WAVES * 2)
    private val waves = pattern.waves

    init {
        for (i in waves.indices) {
            waveValues[i * 3] = angle(waves[i].across, SCREEN_WIDTH)
            waveValues[i * 3 + 1] = angle(waves[i].down, SCREEN_HEIGHT)
        }
    }

    /** The waves where they are at this moment. */
    fun step() {
        for (i in waves.indices) {
            waveValues[i * 3 + 2] = tempo.angle(waves[i])
            reachValues[i * 2] = waves[i].reachX * tempo.share
            reachValues[i * 2 + 1] = waves[i].reachY * tempo.share
        }
    }

    /** Calls [draw] for the column and for what lies beside it, each time with only that part open. */
    inline fun parts(share: Float, draw: (share: Float) -> Unit) {
        if (share > 0f) GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        for (part in 0..if (share > 0f) 2 else 0) {
            if (share > 0f && !open(if (part == 0) 0 else if (part == 1) columnFrom else columnTo, if (part == 0) columnFrom else if (part == 1) columnTo else width)) continue
            draw(if (part == 1) share else 0f)
        }
        if (share > 0f) GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    /** Only what lies between these two can be drawn on. False when that is nothing. */
    fun open(left: Int, right: Int): Boolean {
        if (right <= left) return false
        GLES30.glScissor(if (side > 0) left else width - right, 0, right - left, height)
        return true
    }
}

/** So many waves on the whole screen, as an angle per pixel. */
private fun angle(waves: Float, pixels: Int) = (waves * 2 * PI / pixels).toFloat()

private val GLEAM_ACROSS = angle(GLEAM.across, SCREEN_WIDTH)
private val GLEAM_DOWN = angle(GLEAM.down, SCREEN_HEIGHT)

/** What the scene and the kit share on the graphics chip: programs, the colors, the noise and the waves. */
internal class LookChip(private val context: Context) {
    private val programs = HashMap<List<Any>, LookProgram>()
    private var mixer: LookProgram? = null

    /** Whose colors there are now. */
    private var style: LookStyle? = null
    private var rows = 0

    /** The colors of [style], and the tables of [tint] for as many as it needed so far. */
    private val tables = IntArray(LookTintMix.TABLES)
    private val noise = IntArray(1)
    private val frame = IntArray(1)
    val tint = LookTintMix()

    /** The hue that was asked for last, and for which look. Kept beside the tables, because another look can have those for a while. */
    private var hueStyle: LookStyle? = null
    private var hue: IntArray? = null

    /** [hasFront]: one for a look that comes in or goes, see look_front.frag. */
    fun program(vertex: Int, fragment: Int, hasFront: Boolean = false) =
        programs.getOrPut(listOf(vertex, fragment, hasFront)) { LookProgram(context, vertex, fragment, hasFront) }

    /** From now on [style] is drawn, in the hue it has at this moment. */
    fun wear(style: LookStyle?) {
        if (tint.hasToMix && tint.style == style) mix()
    }

    /** See [LookRenderer.tint]. */
    fun tint(style: LookStyle, paint: LookPaint, colors: IntArray?) {
        own(style, paint)
        tintLater(style, colors)
        dye(style, paint)
    }

    /** The same for a look that is not drawn yet: it has the hue from its first picture on. */
    fun tintLater(style: LookStyle, colors: IntArray?) {
        hueStyle = style
        hue = colors
    }

    /** Hands [hue] over, when that is not there yet. */
    private fun dye(style: LookStyle, paint: LookPaint) {
        val colors = hue?.takeIf { it.size == paint.colors.size }
        if (!tint.go(style, colors)) return
        table(tint.to)
        fill(colors!!, LookScene.COLOR_WIDTH, rows)
        LookChip.check("hue")
    }

    /** One step to the other hue, all of it on the graphics chip. It comes before the picture, so that is still drawn in one go. */
    private fun mix() {
        table(tint.mix)
        if (frame[0] == 0) GLES30.glGenFramebuffers(1, frame, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tables[tint.mix], 0)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            val program = mixer ?: program(R.raw.look_flat_whole, R.raw.look_mix).also { mixer = it }
            program.use()
            select(tables[tint.from], 0)
            select(tables[tint.to], 1)
            GLES30.glUniform1f(program.share, tint.share)
            GLES30.glUniform1f(program.side, 1f)
            GLES30.glViewport(0, 0, LookScene.COLOR_WIDTH, rows)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            tint.mixed()
        } else {
            // The hue is there at once then.
            tint.stand()
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /**
     * Selects table [i] of [tint], and makes room for it the first time. Asks at once whether there was room: a picture is not
     * checked, and without a table it would be black.
     */
    private fun table(i: Int) {
        if (tables[i] != 0) return select(tables[i], 0)
        GLES30.glGenTextures(1, tables, i)
        select(tables[i], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        tenBits(LookScene.COLOR_WIDTH, rows)
        LookChip.check("colors")
    }

    /** Lets go of the tables that are not drawn with. They are made again for the next hue. */
    fun trim() {
        if (tint.isMoving) return
        for (i in 1 until tables.size) if (i != tint.now) {
            GLES30.glDeleteTextures(1, tables, i)
            tables[i] = 0
        }
    }

    private fun own(style: LookStyle, paint: LookPaint) {
        if (this.style == style) return
        // Nobody's until all of it is there: what fails halfway is made again.
        this.style = null
        rows = 256 * paint.tables
        // Those of another look can have another size.
        GLES30.glDeleteTextures(tables.size, tables, 0)
        tables.fill(0)
        tint.forget()
        table(0)
        fill(paint.colors, LookScene.COLOR_WIDTH, rows)
        if (hueStyle == style) {
            dye(style, paint)
            tint.stand()
        }
        // The grain is the same in every color.
        if (paint.noise != null && noise[0] == 0) {
            GLES30.glGenTextures(1, noise, 0)
            noise(noise[0], 0, paint.noise)
        }
        this.style = style
    }

    /** Selects the colors of [style], which are those of [paint], and the noise. */
    fun colors(style: LookStyle, paint: LookPaint) {
        own(style, paint)
        select(tables[if (tint.style == style) tint.now else 0], COLORS)
        if (paint.noise != null) select(noise[0], NOISE)
    }

    fun waves(program: LookProgram, frame: LookFrame) {
        frame.step()
        GLES30.glUniform3fv(program.waves, WAVES, frame.waveValues, 0)
        GLES30.glUniform2fv(program.reaches, WAVES, frame.reachValues, 0)
        GLES30.glUniform4f(program.gleam, GLEAM_ACROSS, GLEAM_DOWN, frame.tempo.angle(GLEAM), DIM * frame.tempo.share)
    }

    /** What a program has to know of [frame] once. */
    fun surface(program: LookProgram, frame: LookFrame) {
        GLES30.glUniform1f(program.skip, frame.skip)
        GLES30.glUniform1f(program.side, frame.side)
        dither(program, frame.width, frame.height)
    }

    /**
     * The dither goes on by so much per pixel of the surface. The vertex shader works it out for the corners and the chip
     * draws the line between them, so that part of it costs a pixel nothing: see README.md in tools/look.
     */
    fun dither(program: LookProgram, width: Int, height: Int) =
        GLES30.glUniform2f(program.dither, width * 0.06711056f, height * 0.00583715f)

    /** The empty page, and the column in as much of its color as it has. */
    fun ground(frame: LookFrame, columnPage: Int, column: Float) {
        GLES30.glViewport(0, 0, frame.width, frame.height)
        val page = frame.style.tokens.page
        clear(page)
        if (column <= 0f || !frame.open(frame.columnFrom, frame.columnTo)) return
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        clear(between(page, columnPage, column))
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
    }

    private fun clear(argb: Int) {
        GLES30.glClearColor((argb shr 16 and 255) / 255f, (argb shr 8 and 255) / 255f, (argb and 255) / 255f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    // Everything goes to the graphics chip through this one buffer, for as long as there is a chip. GL has taken what is in it
    // when a call comes back, so nobody reads it any more when the next strip is written over it.
    private val strip = ByteBuffer.allocateDirect(STRIP).order(ByteOrder.nativeOrder())
    private val ints = strip.asIntBuffer()
    private val floats = strip.asFloatBuffer()
    private val shorts = strip.asShortBuffer()

    /** Room for [height] rows of three numbers of ten bits, in the texture that is selected. */
    fun tenBits(width: Int, height: Int) = GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, width, height)

    /** Puts [values] in that room. */
    fun fill(values: IntArray, width: Int, height: Int) {
        val most = STRIP / 4 / width
        var row = 0
        while (row < height) {
            val rows = minOf(most, height - row)
            ints.clear()
            ints.put(values, row * width, rows * width)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, width, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, strip)
            row += rows
        }
    }

    fun noise(texture: Int, unit: Int, values: ByteArray) {
        select(texture, unit, GLES30.GL_NEAREST, GLES30.GL_REPEAT)
        strip.clear()
        strip.put(values)
        strip.clear()
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RG8, 256, 256)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, strip)
    }

    fun corners(buffer: Int, values: FloatArray) {
        floats.clear()
        floats.put(values)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, values.size * 4, strip, GLES30.GL_STATIC_DRAW)
    }

    fun triangles(buffer: Int, values: ShortArray) {
        shorts.clear()
        shorts.put(values)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffer)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, values.size * 2, strip, GLES30.GL_STATIC_DRAW)
    }

    /** The chip, this version and a size: with these three together a picture always takes as long. */
    fun deviceOf(width: Int, height: Int) = "${GLES30.glGetString(GLES30.GL_RENDERER)} ${BuildConfig.VERSION_CODE} ${width}x$height"

    /** How long [draw] takes on a surface of this size, in ms: the best of a few, because a chip has to get going. */
    inline fun time(width: Int, height: Int, times: Int, hasMask: Boolean = false, draw: () -> Unit): Float = unseen(width, height, hasMask) {
        GLES30.glFinish()
        var best = Float.MAX_VALUE
        repeat(times) {
            val start = System.nanoTime()
            draw()
            GLES30.glFinish()
            best = minOf(best, (System.nanoTime() - start) / 1_000_000f)
        }
        best
    }

    /** Does [work] where nobody sees what it draws. */
    inline fun <T> unseen(width: Int, height: Int, hasMask: Boolean, work: () -> T): T {
        val frame = IntArray(1)
        val parts = IntArray(2)
        GLES30.glGenFramebuffers(1, frame, 0)
        GLES30.glGenRenderbuffers(2, parts, 0)
        try {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0])
            for (i in 0..if (hasMask) 1 else 0) {
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, parts[i])
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, if (i == 0) GLES30.GL_RGBA8 else GLES30.GL_DEPTH24_STENCIL8, width, height)
                val part = if (i == 0) GLES30.GL_COLOR_ATTACHMENT0 else GLES30.GL_DEPTH_STENCIL_ATTACHMENT
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, part, GLES30.GL_RENDERBUFFER, parts[i])
            }
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw LookGraphicsException("frame", 0)
            return work()
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, frame, 0)
            GLES30.glDeleteRenderbuffers(2, parts, 0)
            check("time")
        }
    }

    fun forgetErrors() {
        repeat(8) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return }
    }

    companion object {
        const val WAVES = 3

        // Every texture has a place of its own. The patterns have the first four.
        const val COLORS = LookShares.MOST
        const val NOISE = COLORS + 1 + LookLight.MOST_COATS

        /** What has gone wrong since the last time. */
        fun check(what: String) {
            val error = GLES30.glGetError()
            if (error != GLES30.GL_NO_ERROR) throw LookGraphicsException(what, error)
        }

        /** So many bytes go to the graphics chip at a time. The longest row of a pattern is 16 KB. */
        const val STRIP = 256 * 1024

        fun select(texture: Int, unit: Int) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        }

        fun select(texture: Int, unit: Int, filter: Int, edge: Int) {
            select(texture, unit)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, edge)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, edge)
        }

        // In a table of 256 or 512 rows the first color is in the middle of the first row: a place times the one, plus the other.
        fun timesOf(tables: Int, isGlow: Boolean) = (if (isGlow) 255f else 255.75f) / (256 * tables)
        fun plusOf(tables: Int, table: Int) = (0.5f + 256 * table) / (256 * tables)
    }
}

internal class LookProgram(context: Context, vertex: Int, fragment: Int, hasFront: Boolean) {
    private val id = GLES30.glCreateProgram()

    init {
        fun textOf(file: Int) = context.resources.openRawResource(file).use { it.readBytes().decodeToString() }
        for ((type, file) in listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES30.glCreateShader(type)
            val text = textOf(file)
            // The first line has to stay the first.
            val front = if (!hasFront) "" else if (type == GLES30.GL_VERTEX_SHADER) "#define FRONT\n" else textOf(R.raw.look_front)
            GLES30.glShaderSource(shader, text.replaceFirst("\n", "\n$front"))
            GLES30.glCompileShader(shader)
            GLES30.glAttachShader(id, shader)
            // It goes when the program goes.
            GLES30.glDeleteShader(shader)
        }
        GLES30.glLinkProgram(id)
        val linked = IntArray(1).also { GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, it, 0) }
        if (linked[0] == 0) {
            val why = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            throw LookGraphicsException("program $why", 0)
        }
    }

    // Where every number goes, asked once. A program that does not have it ignores what it gets.
    val side = at("side")
    val skip = at("skip")
    val area = at("area")
    val page = at("page")
    val rows = at("rows")
    val waves = at("waves")
    val reaches = at("reaches")
    val gleam = at("gleam")
    val dither = at("dither")
    val column = at("column")
    val panel = at("panel")

    /** Of a scene. */
    val picture = at("picture")
    val origin = at("origin")
    val toPattern = at("toPattern")

    /** Of a change. */
    val shares = at("shares")
    val share = at("share")
    val pictures = at("pictures")
    val toPatterns = at("toPatterns")
    val edge = at("edge")
    val across = at("across")

    /** Of the introduction. */
    val lift = at("lift")
    val fronts = at("fronts")
    val crests = at("crests")
    val coats = at("coats")
    val much = at("much")
    val dawn = at("dawn")

    init {
        use()
        for (i in 0 until LookShares.MOST) unit("pattern$i", i)
        unit("colors", LookChip.COLORS)
        for (i in 1..LookLight.MOST_COATS) unit("colors$i", LookChip.COLORS + i)
        unit("noise", LookChip.NOISE)
        unit("from", 0)
        unit("to", 1)
    }

    private fun at(name: String) = GLES30.glGetUniformLocation(id, name)
    private fun unit(name: String, unit: Int) = GLES30.glUniform1i(at(name), unit)

    private var owner: Any? = null
    private var frame: LookFrame? = null

    /** Whether the numbers that do not change from picture to picture are still those of [owner] on [frame]. From now on they are. */
    fun isFor(owner: Any, frame: LookFrame): Boolean {
        if (this.owner === owner && this.frame === frame) return true
        this.owner = owner
        this.frame = frame
        return false
    }

    fun use() = GLES30.glUseProgram(id)
}

internal fun styleOf(request: LookRequest, fit: LookFit) = LookStyle(request.choice, request.tokens, fit.columnFrom, fit.columnTo)

/** A scene on the graphics chip: its pattern and its cells. The scene itself is not kept, that is one to four megabytes. */
private class DrawnScene(private val chip: LookChip, scene: LookScene, fit: LookFit) {
    val spot = fit.spot
    val style = styleOf(scene.request, fit)
    private val paint = scene.paint
    private val isGlow = scene.isGlow
    private val toPattern = scene.toPattern
    private val corners = scene.triangles.size
    private val plainCorners = scene.plainCorners
    private val program = chip.program(R.raw.look_place, if (isGlow) R.raw.look_glow else R.raw.look_shaded)
    private val texture = IntArray(1)
    private val buffers = IntArray(2)
    private val list = IntArray(1)

    init {
        GLES30.glGenTextures(1, texture, 0)
        LookChip.select(texture[0], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        chip.tenBits(scene.patternWidth, scene.patternHeight)
        chip.fill(scene.pattern, scene.patternWidth, scene.patternHeight)
        GLES30.glGenVertexArrays(1, list, 0)
        GLES30.glBindVertexArray(list[0])
        GLES30.glGenBuffers(buffers.size, buffers, 0)
        chip.corners(buffers[0], scene.points)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
        chip.triangles(buffers[1], scene.triangles)
        GLES30.glBindVertexArray(0)
    }

    private val picture = spot.picture
    private val times = LookChip.timesOf(paint.tables, isGlow)

    fun draw(frame: LookFrame) {
        chip.ground(frame, paint.columnPage, spot.columnShare)
        program.use()
        if (!program.isFor(this, frame)) {
            chip.surface(program, frame)
            GLES30.glUniform4f(program.area, -picture.left.toFloat(), -spot.top.toFloat(), SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
            GLES30.glUniform2f(program.picture, picture.width.toFloat(), picture.height.toFloat())
            GLES30.glUniform2f(program.origin, picture.left.toFloat(), spot.top.toFloat())
            GLES30.glUniform1f(program.page, LookTable.pageAt(style.tokens.isLight) * 4 / 1023f)
            GLES30.glUniform4fv(program.toPattern, 1, toPattern, 0)
        }
        // The colors first: when they have to be made, that uses the place of the pattern.
        chip.colors(style, paint)
        LookChip.select(texture[0], 0)
        chip.waves(program, frame)
        GLES30.glBindVertexArray(list[0])
        cells(table = 0, from = 0, count = plainCorners)
        cells(table = 1, from = plainCorners, count = corners - plainCorners)
        GLES30.glBindVertexArray(0)
    }

    private fun cells(table: Int, from: Int, count: Int) {
        if (count == 0) return
        GLES30.glUniform2f(program.rows, times, LookChip.plusOf(paint.tables, table))
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, count, GLES30.GL_UNSIGNED_SHORT, from * 2)
    }

    fun release() {
        GLES30.glDeleteTextures(1, texture, 0)
        GLES30.glDeleteBuffers(buffers.size, buffers, 0)
        GLES30.glDeleteVertexArrays(1, list, 0)
    }
}

/** All pictures of a look on the graphics chip, to draw one on its way to another. See LookNet.kt. */
private class DrawnKit(private val chip: LookChip, kit: LookKit) {
    val style = kit.style
    private val paint = kit.paint
    private val places = kit.places
    // Not the kit itself: that also has the patterns, and once they are on the chip nobody reads those here.
    private val net = kit.net
    private val pattern = style.choice.pattern
    private val isRibbed = pattern == LookPattern.RIBBED
    private val isGlow = pattern == LookPattern.GLOW
    private lateinit var program: LookProgram
    private val textures = IntArray(kit.textures.size)

    /** The corners of every place. */
    private val corners = IntArray(maxOf(places.size, 1))

    /** What is drawn for some of the places: one bit of the index for each. Made once, so a change begins without any work. */
    private val meshes = arrayOfNulls<Mesh>(1 shl places.size)
    private var mesh: Mesh? = null
    private var chosen = 0

    /** Which place each of the four parts of the shader is, the ones that are not needed last. */
    private val slots = IntArray(LookShares.MOST)

    /** Four numbers for each of those: where its picture is, and how a pixel becomes a place in its pattern. */
    private val pictures = FloatArray(LookShares.MOST * 4)
    private val toPatterns = FloatArray(LookShares.MOST * 4)

    private class Mesh(val list: Int, val triangles: Int, val count: Int)

    /** The place with ribs in the menu and in the corner; the other one has them everywhere. */
    private val ribbedPage = places.indexOfFirst { it.spot.picture.pieces.size > 1 }
    private val panelRed = (paint.columnPage shr 16 and 255) / 255f
    private val panelGreen = (paint.columnPage shr 8 and 255) / 255f
    private val panelBlue = (paint.columnPage and 255) / 255f
    private val page = (if (isGlow) 0 else LookTable.pageAt(style.tokens.isLight) * 4) / 1023f

    /** So many times [put]: once for the program, once for each pattern and once for the rest. */
    val parts = textures.size + 2

    fun put(kit: LookKit, part: Int) {
        when (part) {
            0 -> program = when {
                isRibbed -> chip.program(R.raw.look_glide_ribs, R.raw.look_glide_ribbed)
                else -> chip.program(R.raw.look_glide, if (isGlow) R.raw.look_glide_glow else R.raw.look_glide_silk)
            }
            parts - 1 -> meshes()
            else -> texture(part - 1, kit.textures[part - 1])
        }
        LookChip.check("kit")
    }

    private fun texture(i: Int, texture: LookTexture) {
        GLES30.glGenTextures(1, textures, i)
        LookChip.select(textures[i], 0, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        chip.tenBits(texture.width, texture.height)
        chip.fill(texture.values, texture.width, texture.height)
    }

    private fun meshes() {
        GLES30.glGenBuffers(corners.size, corners, 0)
        if (isRibbed) {
            val (points, triangles) = wholeScreen(style.columnFrom, places[ribbedPage].spot.picture)
            chip.corners(corners[0], points)
            slots[0] = ribbedPage
            slots[1] = places.indices.first { it != ribbedPage }
            fillPlaces()
            mesh = meshOf(0, triangles) { GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0) }
        } else {
            places.forEachIndexed { i, place -> chip.corners(corners[i], place.corners) }
            // Every screen, and every way from one to another. Three at once is for whoever turns back halfway.
            for (set in 1 until meshes.size) if (set.countOneBits() <= 2) meshOf(set)
        }
        // Uploads the colors now, not in the first picture of a change.
        chip.colors(style, paint)
    }

    fun indexOf(spot: LookSpot?): Int {
        for (i in places.indices) if (places[i].spot === spot) return i
        return -1
    }

    /** Which pictures take part from now on. Called when a change begins; [draw] does it for a picture at rest. */
    fun choose(shares: LookShares) {
        if (isRibbed) return
        var set = 1 shl shares.target
        for (i in places.indices) if (shares.now[i] > 0f) set = set or (1 shl i)
        if (set == chosen) return
        chosen = set
        mesh = meshes[set] ?: meshOf(set)
        place(set)
    }

    /** Gives the places of [set] their part of the shader. */
    private fun place(set: Int) {
        slots.fill(set.countTrailingZeroBits())
        var slot = 0
        for (i in places.indices) if (set and (1 shl i) != 0) slots[slot++] = i
        fillPlaces()
    }

    private fun fillPlaces() {
        for (i in slots.indices) places[slots[i]].put(i, pictures, toPatterns)
    }

    private fun meshOf(set: Int): Mesh {
        place(set)
        return meshOf(set, net.triangles(places.filterIndexed { i, _ -> set and (1 shl i) != 0 })) {
            for (i in slots.indices) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, corners[slots[i]])
                GLES30.glEnableVertexAttribArray(i)
                GLES30.glVertexAttribPointer(i, 4, GLES30.GL_FLOAT, false, 0, 0)
            }
        }
    }

    private inline fun meshOf(set: Int, triangles: ShortArray, corners: () -> Unit): Mesh {
        val names = IntArray(2)
        GLES30.glGenVertexArrays(1, names, 0)
        GLES30.glGenBuffers(1, names, 1)
        GLES30.glBindVertexArray(names[0])
        if (isRibbed) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, this.corners[0])
            GLES30.glEnableVertexAttribArray(0)
        }
        corners()
        chip.triangles(names[1], triangles)
        GLES30.glBindVertexArray(0)
        return Mesh(names[0], names[1], triangles.size).also { meshes[set] = it }
    }

    fun draw(frame: LookFrame, shares: LookShares) {
        if (chosen == 0 || !shares.isGliding) choose(shares)
        val mesh = mesh ?: return
        chip.ground(frame, paint.columnPage, shares.column)
        program.use()
        if (!program.isFor(mesh, frame)) still(frame)
        chip.colors(style, paint)
        for (i in slots.indices) if (i < 2 || !isRibbed) LookChip.select(textures[places[slots[i]].texture], i)
        chip.waves(program, frame)
        if (isRibbed) {
            GLES30.glUniform1f(program.share, shares.now[slots[1]])
        } else {
            val used = chosen.countOneBits()
            GLES30.glUniform4f(
                program.shares, shares.now[slots[0]], if (used > 1) shares.now[slots[1]] else 0f,
                if (used > 2) shares.now[slots[2]] else 0f, if (used > 3) shares.now[slots[3]] else 0f,
            )
        }
        GLES30.glBindVertexArray(mesh.list)
        frame.parts(shares.column) { column ->
            if (isRibbed) GLES30.glUniform4f(program.panel, panelRed, panelGreen, panelBlue, column) else GLES30.glUniform1f(program.column, column)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.count, GLES30.GL_UNSIGNED_SHORT, 0)
        }
        GLES30.glBindVertexArray(0)
    }

    /** What stays the same for as long as these places take part. */
    private fun still(frame: LookFrame) {
        chip.surface(program, frame)
        GLES30.glUniform4f(program.area, 0f, 0f, SCREEN_WIDTH.toFloat(), SCREEN_HEIGHT.toFloat())
        GLES30.glUniform1f(program.page, page)
        val times = LookChip.timesOf(paint.tables, isGlow)
        GLES30.glUniform4f(program.rows, times, LookChip.plusOf(paint.tables, 0), times, LookChip.plusOf(paint.tables, paint.tables - 1))
        val count = if (isRibbed) 2 else LookShares.MOST
        GLES30.glUniform4fv(program.pictures, count, pictures, 0)
        GLES30.glUniform4fv(program.toPatterns, count, toPatterns, 0)
        // The ribs of the menu are as wide in the pattern as they are on the screen.
        GLES30.glUniform1f(program.across, 1f)
        // Silk hangs in from the side of the screen; the glow goes all the way across.
        if (isGlow) GLES30.glUniform2f(program.edge, -9000f, -8000f) else GLES30.glUniform2f(program.edge, 750f, 1450f)
    }

    /**
     * How long the heaviest picture of a change takes, see [LookChip.time]: halfway between the two that fill the most, with
     * a column in it.
     */
    fun time(width: Int, height: Int, times: Int): Float {
        val shares = LookShares()
        var from = 0
        var to = places.lastIndex
        if (!isRibbed) {
            var most = 0
            for (one in places.indices) for (two in one + 1 until places.size) {
                val count = meshes[(1 shl one) or (1 shl two)]?.count ?: 0
                if (count <= most) continue
                most = count
                from = one
                to = two
            }
        }
        shares.stand(from, 0f)
        shares.go(to, 1f)
        repeat(3) { shares.step(LookShares.LONGEST_STEP_MS) }
        choose(shares)
        val frame = LookFrame(style, LookTempo(), 1f, width, height)
        chip.wear(style)
        return chip.time(width, height, times) { draw(frame, shares) }
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        GLES30.glDeleteBuffers(corners.size, corners, 0)
        for (mesh in meshes) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(mesh?.list ?: continue), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(mesh.triangles), 0)
        }
    }
}

/**
 * Cells over the whole screen. The menu and the part that the corner can reach stand apart, because only there
 * [picture], which has those two, is read. Three numbers per corner of a cell: see look_glide_ribs.vert.
 */
internal fun wholeScreen(menu: Int, picture: LookPicture): Pair<FloatArray, ShortArray> {
    val foot = picture.pieces.last()
    val cell = LookScene.CELL
    val points = ArrayList<Float>()
    val triangles = ArrayList<Short>()
    fun part(from: Int, to: Int, top: Int, bottom: Int, isFilled: Boolean) {
        val across = (from until to step cell).toList() + to
        val first = points.size / 3
        for (y in top..bottom step cell) for (x in across) {
            points += listOf(x.toFloat(), y.toFloat(), if (isFilled) 1 + picture.freedom(x.toFloat(), y.toFloat()) else 0f)
        }
        for (row in 0 until (bottom - top) / cell) for (column in 0 until across.size - 1) {
            val at = first + row * across.size + column
            for (corner in intArrayOf(at, at + across.size, at + 1, at + 1, at + across.size, at + across.size + 1)) triangles += corner.toShort()
        }
    }
    val top = (foot.top - LookPattern.RIBBED.reachY.toInt() - 2 * cell) / cell * cell
    part(0, menu, 0, SCREEN_HEIGHT, isFilled = true)
    part(menu, foot.left, 0, SCREEN_HEIGHT, isFilled = false)
    part(foot.left, SCREEN_WIDTH, 0, top, isFilled = false)
    part(foot.left, SCREEN_WIDTH, top, SCREEN_HEIGHT, isFilled = true)
    return points.toFloatArray() to triangles.toShortArray()
}
