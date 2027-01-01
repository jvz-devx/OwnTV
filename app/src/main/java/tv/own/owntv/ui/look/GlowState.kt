package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure physics, choreography, geometry and uniform packing for the moving Glow background.
 * Zero allocations in step() and fill(): every spring and output array is kept for the lifetime of this state.
 * Ported from the approved Glow demo (one small sun behind a dark planet, eclipsing into the horizon of each page).
 */

/**
 * In how many pieces a spring of stiffness [o] takes a frame of [dt] seconds. Two at 60 Hz, as in the demo. A stiff spring
 * that takes a slow frame in too few pieces does not come to rest but swings further out each time: from o * h = 0.83 on.
 */
private fun springSteps(dt: Float, o: Float): Int = max(2, (dt * o * 2f + 0.95f).toInt())

/** Critically damped double spring: starts softly and settles softly. [o] is stiffness in 1/s. */
internal class GlowHeavy(initial: Float, var o: Float) {
    var x = initial
    var m = initial
    var to = initial
    var v = 0f
    var mv = 0f

    fun set(value: Float) {
        x = value
        m = value
        to = value
        v = 0f
        mv = 0f
    }

    fun step(dt: Float) {
        val n = springSteps(dt, o)
        val h = dt / n
        val o2 = o * o
        val twoO = 2f * o
        for (i in 0 until n) {
            mv += (o2 * (to - m) - twoO * mv) * h
            m += mv * h
            v += (o2 * (m - x) - twoO * v) * h
            x += v * h
        }
    }
}

/** Critically damped single spring. [o] is stiffness in 1/s. */
internal class GlowSoft(initial: Float, var o: Float) {
    var x = initial
    var to = initial
    var v = 0f

    fun set(value: Float) {
        x = value
        to = value
        v = 0f
    }

    fun step(dt: Float) {
        val n = springSteps(dt, o)
        val h = dt / n
        val o2 = o * o
        val twoO = 2f * o
        for (i in 0 until n) {
            v += (o2 * (to - x) - twoO * v) * h
            x += v * h
        }
    }
}

/**
 * The dark planet with a lit edge: lit point (lx, ly), unit outward normal (c, s) and curvature k = 1 / R.
 * Continuous from a 9 px transition bead up to a nearly straight horizon (k -> 0).
 */
internal class GlowPlanet {
    val ax = GlowHeavy(0f, 14f)
    val ay = GlowHeavy(0f, 14f)
    val lnR = GlowHeavy(0f, 14f)
    val th = GlowHeavy(0f, 14f)
    val q = GlowHeavy(1f, 14f)
    val w = GlowHeavy(0.4f, 14f)
    val intensity = GlowSoft(0f, 18f)
    val hf = GlowSoft(0f, 9f)
    val bead = GlowSoft(0f, 30f)

    var fx = 0f
    var fy = 1f
    var radius = 1f
    var k = 1f
    var c = 1f
    var s = 0f
    var lx = 0f
    var ly = 0f
    var a = 0f

    /** Position at the last fluid smoke step. */
    var ox = 0f
    var oy = 0f
    var ok = 1f
    var oa = 0f

    /** Instantaneous edge velocities (used by level 0 fluid drag and crisp line width). */
    var lvx = 0f
    var lvy = 0f
    var lv = 0f
    var om = 0f

    var arcWidth = 0.4f
    var nx = 0f
    var ny = 0f
    var lg = 0f

    init {
        calc(0f)
    }

    fun speed(o: Float) {
        ax.o = o
        ay.o = o
        lnR.o = o
        th.o = o
        q.o = o
        w.o = o
    }

    fun put(px: Float, py: Float, r: Float, thDeg: Float, width: Float, anchor: Float = 1f) {
        ax.set(px)
        ay.set(py)
        lnR.set(ln(r))
        th.set(thDeg * RAD)
        w.set(width)
        q.set(anchor)
        calc(0f)
        mark()
        lvx = 0f
        lvy = 0f
        lv = 0f
        om = 0f
    }

    fun go(px: Float, py: Float, r: Float, thDeg: Float, width: Float, o: Float) {
        ax.to = px
        ay.to = py
        lnR.to = ln(r)
        th.to = thDeg * RAD
        w.to = width
        speed(o)
    }

    fun step(dt: Float) {
        ax.step(dt)
        ay.step(dt)
        lnR.step(dt)
        th.step(dt)
        q.step(dt)
        w.step(dt)
        intensity.step(dt)
        hf.step(dt)
        bead.step(dt)
        calc(dt)
    }

    private fun set(x: Float, y: Float, curvature: Float, angle: Float, width: Float, dt: Float) {
        if (dt > 0f) {
            lvx = (x - lx) / dt
            lvy = (y - ly) / dt
            om = (angle - a) / dt
            lv = ((k - curvature) / dt / max(abs(curvature), 1e-7f)).coerceIn(-9f, 9f)
        }
        lx = x
        ly = y
        k = curvature
        radius = 1f / max(abs(curvature), 1e-7f)
        a = angle
        c = cos(angle)
        s = sin(angle)
        arcWidth = width
    }

    fun calc(dt: Float) {
        val r = exp(lnR.x)
        val angle = th.x
        val offset = 1f - q.x
        set(ax.x + cos(angle) * r * offset, ay.x + sin(angle) * r * offset, 1f / r, angle, w.x, dt)
    }

    /** Switch anchor between center (0) and lit point (1) while preserving exact position and velocity. */
    fun by(anchor: Float) {
        val kStep = 2f / ax.o
        val z = if (anchor > 0.5f) 0f else radius
        val vR = lv * radius
        ax.x = lx - c * z
        ay.x = ly - s * z
        ax.v = lvx - if (anchor > 0.5f) 0f else (vR * c - om * radius * s)
        ay.v = lvy - if (anchor > 0.5f) 0f else (vR * s + om * radius * c)
        ax.m = ax.x + ax.v * kStep
        ay.m = ay.x + ay.v * kStep
        ax.mv = ax.v
        ay.mv = ay.v
        q.set(anchor)
    }

    fun mark() {
        ox = lx
        oy = ly
        ok = k
        oa = a
    }

    /** Signed distance from (x, y) to the planet edge (negative inside the dark disc, positive outside). */
    fun d(x: Float, y: Float): Float {
        val px = x - lx
        val py = y - ly
        val sq = (px * px + py * py) * k + 2f * (px * c + py * s)
        return sq / (sqrt(max(1f + sq * k, 0f)) + 1f)
    }

    companion object {
        const val RAD = (PI / 180.0).toFloat()
    }
}

/**
 * Full simulation state for Glow (both level 0 fluid and level 1 procedural cloud).
 * All uniform buffers are pre-allocated and overwritten in place by [fill].
 */
internal class GlowState {
    val lean = LookLean()

    val planetA = GlowPlanet()
    val planetZ = GlowPlanet()
    var cur: GlowPlanet = planetA
        private set
    var old: GlowPlanet = planetZ
        private set

    val fade = GlowSoft(1.9f, 9f)
    val bloom = GlowSoft(1f, 9f)
    val rest = GlowSoft(1f, 5f)
    val halo = GlowSoft(0f, 14f)
    val hx = GlowHeavy(747f, 26f)
    val hy = GlowHeavy(352f, 26f)
    val pan = GlowSoft(0f, 30f)
    val rail = GlowSoft(0.3f, 14f)
    val cloud = GlowSoft(1f, 8f)
    val lag = GlowHeavy(0f, 5f)
    val tlx = GlowSoft(143f, 11f)
    val tly = GlowSoft(540f, 11f)

    var mode: Int = MODE_REST
        private set
    var phase: Int = 0
        private set
    var since: Float = 9f
        private set

    /** Wrapped shader clock in [0, 1000) s: exact integer multiple of every shader noise scroll rate. */
    var t: Float = 0f
        private set

    /** Wrapped radian phases for resting breathing so t wrapping never causes a seam. */
    private var b1 = 0f
    private var b2 = 0f
    private var b3 = 0f
    private var b4 = 0f
    private var b5 = 0f

    var restOld = 1f
        private set
    var deepOld = 0.62f
        private set
    var give = 1f
        private set
    var outk = 3.5f
        private set
    var turn = 0
        private set

    /** True while film/tint hue (row 15 of LUT) should be shown on the planet. */
    var hasTint: Boolean = false
        private set

    private var pressCount = 0
    private var s1 = 0f
    private var s2 = 0f
    private var s3 = 0f
    private var restPose: FloatArray = RD
    private var currentScreen: LookScreen = LookScreen.HOME

    /** Remaining fluid smoke energy; falls below [SMOKE_LEFT] only when both planets are dark. */
    var smokeLeft = 1f

    // Pre-allocated uniform arrays written in place by fill() — zero allocation per frame.
    val u = FloatArray(40)
    val eA = FloatArray(8)
    val eB = FloatArray(8)
    val eO = FloatArray(8)
    val eBO = FloatArray(8)
    val kR = FloatArray(8)
    val z1 = FloatArray(4)
    val z2 = FloatArray(4)
    val far = FloatArray(8)
    val haloPos = FloatArray(4)
    val haloRot = FloatArray(4)

    /** True while a page transition or old-planet fade is still visibly active. */
    val isChanging: Boolean
        get() = since < 1.45f || old.intensity.x >= 0.003f || cur.bead.x >= 0.004f ||
            abs(pan.x - pan.to) > 0.003f || abs(cur.hf.x - cur.hf.to) > 0.003f

    /** True when the soft/fluid layer can drop from 60 Hz to 30 Hz. */
    val atRest: Boolean
        get() = since > 1.4f && old.intensity.x < 0.003f && cur.bead.x < 0.004f

    init {
        reset(LookScreen.HOME, hasColumn = false)
    }

    /** Places the planet cleanly at the resting pose of [screen], with no motion in flight. */
    fun reset(screen: LookScreen, hasColumn: Boolean) {
        currentScreen = screen
        restPose = poseOf(screen)
        mode = MODE_REST
        phase = 0
        since = 9f
        t = 0f
        b1 = 0f
        b2 = 0f
        b3 = 1f
        b4 = 2f
        b5 = 0f
        pressCount = 0
        smokeLeft = 1f
        turn = 0
        give = 1f
        outk = 3.5f
        cur = planetA
        old = planetZ
        cur.put(restPose[0], restPose[1], restPose[2], restPose[3], restPose[4], 1f)
        cur.intensity.set(restPose[5])
        cur.hf.set(if (hasTint || screen == LookScreen.DETAILS) 1f else 0f)
        cur.bead.set(0f)
        old.put(-3000f, -3000f, 10f, 0f, 0.4f, 1f)
        old.intensity.set(0f)
        old.hf.set(0f)
        old.bead.set(0f)
        fade.set(1.9f)
        bloom.set(1f)
        rest.set(1f)
        halo.set(0f)
        hx.set(747f)
        hy.set(352f)
        pan.set(if (hasColumn) 1f else 0f)
        rail.set(railFor(screen))
        cloud.set(1f)
        lag.set(cur.a)
        cur.lg = cur.a
        tlx.set(143f)
        tly.set(540f)
        restOld = 1f
        deepOld = restPose[6]
    }

    /** Updates whether the column beside the menu is currently shown by this screen. */
    fun setColumn(hasColumn: Boolean) {
        pan.o = 30f
        pan.to = if (hasColumn) 1f else 0f
    }

    /** Turns film/show tint on or off, sweeping the fire-front shader smoothly around the planet. */
    fun setTint(active: Boolean) {
        if (hasTint == active) return
        hasTint = active
        cur.fx = -0.78f
        cur.fy = -0.62f
        cur.hf.o = 9f
        cur.hf.to = if (active || currentScreen == LookScreen.DETAILS) 1f else 0f
    }

    /**
     * Triggers a directional transition to [to] from [from]. Can be called at any moment mid-transition without
     * jumping: the active planet fades softly into [old] while the new one grows from the pressed menu item.
     */
    fun transition(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        val prevScreen = from?.screen ?: currentScreen
        currentScreen = to.screen
        pressCount++
        s1 = hash(pressCount * 3.17f) * 2f - 1f
        s2 = hash(pressCount * 7.31f + 2f) * 2f - 1f
        s3 = hash(pressCount * 5.77f + 5f) * 2f - 1f
        phase = 0
        since = 0f

        // Keep the advected dye alive while the new rim starts to stir it.
        fade.o = 10f
        fade.to = 3f
        rest.o = 22f
        rest.to = 0f
        give = 1f
        outk = 3.5f
        turn = 0
        halo.o = 60f
        halo.to = 0f
        bloom.o = 9f
        bloom.to = 1f
        cloud.o = 9f
        cloud.to = 1f
        pan.o = 30f
        pan.to = if (hasColumn) 1f else 0f
        rail.o = 16f
        rail.to = railFor(to.screen)

        val originY = to.originY.coerceIn(120f, 960f)
        when {
            to.screen == LookScreen.DETAILS && prevScreen != LookScreen.DETAILS -> {
                swap()
                mode = MODE_FILM
                restPose = RF
                cur.put(1032f, 300f, 112f, -38f, 0.55f, 0f)
                cur.intensity.set(0f)
                cur.intensity.o = 40f
                cur.intensity.to = 1.05f
                cur.hf.set(0f)
                cur.hf.o = 13f
                cur.hf.to = 1f
                cur.fx = -0.78f
                cur.fy = -0.62f
                cur.bead.set(0f)
                cur.bead.o = 44f
                cur.bead.to = 0.8f
            }
            prevScreen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS -> {
                mode = MODE_FILM_BACK
                restPose = RD
                turn = 1
                cur.fx = -0.7f
                cur.fy = -0.7f
                cur.intensity.o = 26f
                cur.intensity.to = 1.1f
                cur.by(0f)
                cur.go(997f, 352f, 290f, 60f + 15f * s1, 3.2f, 33f)
                cur.hf.o = 11f
                cur.hf.to = if (hasTint) 1f else 0f
            }
            else -> {
                val dir = if (from == null) 1 else to.place.compareTo(from.place)
                val down = dir >= 0
                // Adjacent grids and the Guide share a horizon. Bend it in place so the
                // smoke, noise coordinates and spring velocities survive a reversal.
                val betweenGrids = prevScreen == LookScreen.LISTS && to.screen == LookScreen.LISTS
                val guideChange = (from?.isGuide == true || to.isGuide) &&
                    (prevScreen == LookScreen.LIVE || prevScreen == LookScreen.LISTS) &&
                    (to.screen == LookScreen.LIVE || to.screen == LookScreen.LISTS)
                if ((betweenGrids || guideChange) &&
                    cur.radius > 400f && cur.intensity.x > 0.4f && cur.q.x == 1f
                ) {
                    val upper = restPose[3] < 0f
                    restPose = browsePose(to, upper)
                    mode = MODE_BROWSE
                    phase = 1
                    val direction = if (down) 1f else -1f
                    val r = restPose
                    cur.go(
                        r[0] - 210f + 115f * s1, r[1] - 94f - 76f * direction + 36f * s2,
                        r[2] * (0.82f + 0.16f * s3), r[3] + direction * 16f, r[4] + 0.12f, 16f,
                    )
                    cur.ay.o = 21f
                    cur.th.o = 12f
                    cur.bead.to = 0f
                    cur.intensity.to = r[5]
                    rest.to = 0.52f
                    fade.to = 2.45f
                    return
                }
                swap()
                mode = if (down) MODE_DOWN else MODE_UP
                restPose = browsePose(to, upper = !down)
                cur.put(143f, originY, 9f, if (down) -176f else -150f, 0.9f, 1f)
                cur.q.to = 1f
                cur.intensity.set(0f)
                cur.hf.set(if (hasTint) 1f else 0f)
                cur.hf.to = if (hasTint) 1f else 0f
                cur.bead.set(0f)
                cur.lnR.o = 60f
                cur.lnR.to = ln(60f)
                cur.intensity.o = 32f
                cur.intensity.to = 1f
                cur.bead.o = 60f
                cur.bead.to = 1f
                tlx.set(143f)
                tly.set(originY)
            }
        }
    }

    private fun swap(oldSpeed: Float = 21f) {
        // On ultra-rapid double taps before the newly born planet grows bright, keep the visible old planet
        // fading smoothly in place instead of snapping it off mid-fade.
        if (old.intensity.x > cur.intensity.x && old.intensity.x > 0.02f) {
            old.intensity.o = oldSpeed
            old.intensity.to = 0f
            fresh()
            return
        }
        restOld = clamp01(rest.x)
        deepOld = u[18] // UC[2]
        val prev = old
        old = cur
        cur = prev
        old.intensity.o = oldSpeed
        old.intensity.to = 0f
        old.speed(9f)
        old.ay.to = old.ay.x + if (old.s > 0f) 90f else 120f
        old.bead.set(0f)
        fresh()
    }

    private fun fresh() {
        cur.nx = s1 * 0.5f
        cur.ny = s2 * 0.4f
        lag.set(0f)
    }

    /** Advances all springs and choreography by [dt] seconds (clamped to avoid simulation spikes). */
    fun step(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0f, 0.05f)
        if (dt <= 0f) return
        t = (t + dt) % TIME_WRAP
        since = min(since + dt, 100f)

        later(since)

        planetA.step(dt)
        planetZ.step(dt)
        fade.step(dt)
        bloom.step(dt)
        rest.step(dt)
        halo.step(dt)
        hx.step(dt)
        hy.step(dt)
        pan.step(dt)
        rail.step(dt)
        cloud.step(dt)
        lag.step(dt)
        tlx.step(dt)
        tly.step(dt)

        // At rest, gentle slow breathing around restPose with wrapped radian phases (never jumps at TIME_WRAP).
        b1 = wrapPhase(b1 + dt * 1.05f)
        b2 = wrapPhase(b2 + dt * 0.8f)
        b3 = wrapPhase(b3 + dt * 1.7f)
        b4 = wrapPhase(b4 + dt * 0.53f)
        b5 = wrapPhase(b5 + dt * 0.61f)
        if ((mode == MODE_REST || phase >= 2) && since > 1f) {
            val r = restPose
            val breath = 0.5f + 0.5f * sin(b1)
            cur.ay.to = r[1] + 18f * lean.y + 5f * sin(b2) + 3f * sin(b3)
            cur.ax.to = r[0] + 24f * lean.x + 14f * sin(b4)
            cur.intensity.to = r[5] * (0.93f + 0.12f * breath)
            cur.w.to = r[4] * (1f + 0.08f * sin(b5))
        }
        lag.to = cur.a
        cur.lg = lag.x
    }

    /** Steps only the resting clock during level 0 smoke warm-up (matches look-glow.js reset()). */
    fun warmStep(dt: Float, warmT: Float) {
        t = ((warmT % TIME_WRAP) + TIME_WRAP) % TIME_WRAP
        planetA.step(dt)
    }

    /** Marks both planets after a level 0 fluid step so edge displacement stays bounded. */
    fun markFluid() {
        planetA.mark()
        planetZ.mark()
    }

    private fun later(q: Float) {
        when (mode) {
            MODE_BROWSE -> {
                if (phase == 1 && q >= 0.29f + 0.04f * s2) {
                    phase = 2
                    val r = restPose
                    cur.go(r[0], r[1], r[2], r[3], r[4], 13f + s1)
                    cur.lnR.o = 10f
                }
            }
            MODE_DOWN -> {
                if (phase == 0 && q >= 0.027f) {
                    phase = 1
                    cur.go(
                        1300f + 205f * s1, 290f + 116f * s2, 780f + 180f * s3,
                        -38f + 17f * s3, 0.68f, 18f,
                    )
                    cur.lnR.o = 23f
                    cur.bead.o = 20f
                    cur.bead.to = 0.35f
                    halo.set(0f)
                    halo.o = 30f
                    halo.to = 0.36f
                } else if (phase == 1 && q >= 0.31f + 0.04f * s2) {
                    phase = 2
                    val r = restPose
                    cur.go(r[0], r[1], r[2], r[3], r[4], 14f + s1)
                    cur.th.o = 11.5f
                    cur.bead.o = 9f
                    cur.bead.to = 0f
                    lag.o = 4f
                }
                tail(q)
            }
            MODE_UP -> {
                if (phase == 0 && q >= 0.027f) {
                    phase = 1
                    cur.go(
                        1090f + 165f * s1, 390f + 120f * s2, 2020f + 340f * s3,
                        -91f + 13f * s3, 0.32f, 19f,
                    )
                    cur.lnR.o = 22f
                    cur.w.o = 25f
                    cur.bead.o = 20f
                    cur.bead.to = 0.35f
                    halo.set(0f)
                    halo.o = 30f
                    halo.to = 0.36f
                } else if (phase == 1 && q >= 0.28f + 0.035f * s1) {
                    phase = 2
                    val r = restPose
                    cur.go(r[0], r[1] + 30f, r[2], r[3], r[4], 12f + s1)
                    cur.ay.o = 16.5f
                    cur.bead.o = 22f
                    cur.bead.to = 0f
                } else if (phase == 2 && q >= 0.62f) {
                    phase = 3
                    cur.ay.to = restPose[1]
                    cur.ay.o = 7f
                }
                tail(q)
            }
            MODE_FILM -> {
                if (phase == 0 && q >= 0.03f) {
                    phase = 1
                    cur.go(1105f + 20f * s1, 330f + 20f * s2, 190f, -20f + 20f * s3, 3f, 34f)
                } else if (phase == 1 && q >= 0.125f) {
                    phase = 2
                    cur.go(1090f, 390f, 1000f, 6f, 2.4f, 31f)
                    cur.bead.o = 20f
                    cur.bead.to = 0f
                } else if (phase == 2 && q >= 0.30f) {
                    phase = 3
                    cur.by(1f)
                    cur.go(RF[0], RF[1], RF[2], RF[3], RF[4], 8.5f)
                    cur.intensity.to = RF[5]
                }
            }
            MODE_FILM_BACK -> {
                if (phase == 0 && q >= 0.19f) {
                    phase = 1
                    cur.intensity.o = 12f
                    cur.intensity.to = 0.95f
                    val aRad = RD[3] * GlowPlanet.RAD
                    cur.go(RD[0] - cos(aRad) * RD[2], RD[1] - sin(aRad) * RD[2], RD[2], RD[3], RD[4], 25f + s1)
                    cur.q.to = 0f
                    cur.w.o = 9f
                    halo.o = 12f
                    halo.v += 9f
                    halo.to = 0.21f
                    hx.set(997f)
                    hy.set(352f)
                } else if (phase == 1 && q >= 0.36f) {
                    phase = 2
                } else if (phase == 2 && q >= 0.60f) {
                    phase = 3
                    cur.by(1f)
                    cur.go(RD[0], RD[1], RD[2], RD[3], RD[4], 9f + s2)
                }
            }
        }
        if (mode != MODE_REST && q >= 0.62f && rest.to < 1f) {
            fade.to = 1.9f
            rest.o = 4f
            rest.to = 1f
        }
    }

    private fun tail(q: Float) {
        if (q >= 0.125f && halo.to != 0f) {
            halo.o = 16f
            halo.to = 0f
        }
        tlx.to = cur.lx
        tly.to = cur.ly
    }

    /** Level 1 cloud shaping constants for the active mode. */
    fun lowCloudParams(): FloatArray = when (mode) {
        MODE_FILM -> LF
        MODE_DOWN -> LD
        MODE_UP -> LT
        MODE_BROWSE -> LB
        else -> LO
    }

    /** Packs all uniform arrays in place for the current frame. Zero allocations. */
    fun fill(isLightLevel: Boolean) {
        val ll = lowCloudParams()
        val re = clamp01(rest.x)
        for (i in 0 until 2) {
            val q = if (i == 0) cur else old
            val j = i * 4
            val inten = max(0f, q.intensity.x)
            val w = max(0.05f, q.arcWidth)
            val r = q.radius
            val vn = abs(q.lvx * q.c + q.lvy * q.s)
            val lw = 1.45f + min(5f, vn * 0.0010f)

            // U[0..1] = bA, eA
            u[j] = q.lx
            u[j + 1] = q.ly
            u[j + 2] = q.k
            u[j + 3] = inten
            eA[j] = q.lx
            eA[j + 1] = q.ly
            eA[j + 2] = q.k
            eA[j + 3] = if (inten > (if (isLightLevel && i == 1) 0.012f else 0.003f)) 1f else 0f

            // U[2..3] = bB
            u[8 + j] = q.c
            u[8 + j + 1] = q.s
            u[8 + j + 2] = 1f / (w * w)
            u[8 + j + 3] = clamp01(q.hf.x)

            // U[4..5] = bC
            u[16 + j] = q.fx
            u[16 + j + 1] = q.fy
            val deep = if (i == 1) deepOld else restPose[6] * (if (isLightLevel) mix(ll[0], 1f, re) else 1f)
            u[16 + j + 2] = deep
            u[16 + j + 3] = min(260f, hypot(q.lx - q.ox, q.ly - q.oy) + abs(q.a - q.oa) * min(r, 900f))

            // U[6..7] = bV
            if (isLightLevel) {
                u[24 + j] = q.nx
                u[24 + j + 1] = q.ny
                u[24 + j + 2] = 1f / (1720f * ((r / 1400f).pow(0.4f)).coerceIn(0.4f, 1f))
                u[24 + j + 3] = q.lg
            } else {
                u[24 + j] = q.lvx
                u[24 + j + 1] = q.lvy
                u[24 + j + 2] = q.lv
                u[24 + j + 3] = q.om
            }

            // U[8..9] = bO
            u[32 + j] = q.ox
            u[32 + j + 1] = q.oy
            u[32 + j + 2] = q.ok
            u[32 + j + 3] = if (i == 1 || mode != MODE_FILM_BACK) 2.4f else 0.2f

            // kR
            val rad = 1f / max(abs(q.k), 1e-6f)
            kR[j] = smooth(160f, 900f, rad)
            kR[j + 1] = (rad * 0.25f).coerceIn(5f, 135f) * deep * 1.7f
            kR[j + 2] = if (isLightLevel) {
                0.95f * mix(0.5f, 1f, smooth(90f, 380f, rad)) * (if (i == 1) 0.9f else cloud.x * mix(ll[1], 1f, re))
            } else {
                0.32f * (if (i == 1) restOld else re)
            }
            kR[j + 3] = if (isLightLevel) {
                (if (i == 1) 0.95f else ll[4]) * (1f - if (i == 1) restOld else rest.x)
            } else {
                smooth(0f, 0.35f, inten) * (if (i == 1) 1f else cloud.x) *
                    (if (i == 1 || (mode != MODE_DOWN && mode != MODE_UP)) 1f else 1f + 0.7f * (1f - smooth(0.17f, 0.31f, since)))
            }

            // eB
            eB[j] = 1f / (r * 0.06f).coerceIn(2.5f, 22f)
            eB[j + 1] = 1f / (r * 0.075f).coerceIn(3f, 30f)
            eB[j + 2] = 1f / lw
            eB[j + 3] = (0.46f + 0.2f * rest.x) * (1.45f / lw).pow(0.6f)
        }

        fillZ(cur, z1)
        fillZ(old, z2)

        for (j in 0 until 8 step 4) {
            far[j] = 1.18f * u[8 + j + 2]
            far[j + 1] = far[j]
            far[j + 2] = 0.30f * mix(0.55f, 1f, bloom.x) * u[j + 3]
            far[j + 3] = 0.13f * bloom.x * u[j + 3]
        }
        // Young crescent gets a wide faint corona all around so the middle of the page is never empty.
        if (mode == MODE_DOWN || mode == MODE_UP) {
            val c = smooth(0f, 0.05f, since) * (1f - smooth(0.13f, 0.24f, since))
            far[1] = mix(far[1], 0.35f, c)
            far[3] = mix(far[3], 0.17f * u[3], c)
            z1[1] = mix(z1[1], 1f / 1400f, c)
        }

        if (isLightLevel) {
            for (j in 0 until 8) {
                eO[j] = eA[j xor 4]
                eBO[j] = eB[j xor 4]
            }
        }

        // Halo between the pressed button and the growing crescent (or behind a card).
        val ha = halo.x.coerceIn(0f, 1.3f) * 0.62f
        val f = 0.96f
        if ((mode == MODE_DOWN || mode == MODE_UP) && phase > 0) {
            val dx = cur.lx - tlx.x
            val dy = cur.ly - tly.x
            val len = hypot(dx, dy)
            val inv = 1f / max(len, 1f)
            val b = f / (cur.radius * 0.36f + 24f + 130f * halo.x).coerceIn(24f, 130f)
            val sc = f / (len * 0.36f + f / b)
            haloPos[0] = tlx.x + dx * 0.56f
            haloPos[1] = tly.x + dy * 0.56f
            haloPos[2] = ha
            haloPos[3] = 0f
            if (len > 1f) {
                haloRot[0] = dx * inv * sc
                haloRot[1] = dy * inv * sc
                haloRot[2] = -dy * inv * b
                haloRot[3] = dx * inv * b
            } else {
                haloRot[0] = sc
                haloRot[1] = 0f
                haloRot[2] = 0f
                haloRot[3] = b
            }
        } else {
            haloPos[0] = hx.x
            haloPos[1] = hy.x
            haloPos[2] = ha
            haloPos[3] = 0f
            haloRot[0] = f / (164f + (abs(hx.v) * 0.03f).coerceIn(0f, 60f))
            haloRot[1] = 0f
            haloRot[2] = 0f
            haloRot[3] = f / 262f
        }
    }

    private fun fillZ(p: GlowPlanet, out: FloatArray) {
        val r = p.radius
        out[0] = 1f / (r * 0.3f).coerceIn(16f, 120f)
        out[1] = 1f / (r * 0.8f).coerceIn(40f, 330f)
        out[2] = 1f / ((r * 0.24f).coerceIn(6f, 120f) * (0.4f + 0.6f * min(p.intensity.x, 1f)))
        out[3] = 1f / (r * 0.3f)
    }

    companion object {
        const val MODE_REST = 0
        const val MODE_DOWN = 1
        const val MODE_UP = 2
        const val MODE_FILM = 3
        const val MODE_FILM_BACK = 4
        private const val MODE_BROWSE = 5

        const val TIME_WRAP = 1000f
        const val SMOKE_LEFT = 0.0015f
        private const val TWO_PI = (2.0 * PI).toFloat()

        // Rest poses: [ax, ay, R, thDeg, w, I, deep]
        val RD = floatArrayOf(1772f, 1048f, 1400f, 73.5f, 0.36f, 0.9f, 0.62f)
        val RF = floatArrayOf(1775f, 1030f, 1400f, 73.5f, 0.36f, 0.9f, 0.62f)
        val RL = floatArrayOf(1800f, 972f, 1500f, -104f, 0.36f, 0.86f, 0.7f)

        // Spread the smoke above the footer. Keep the brightest point near the right margin.
        private val GRID = floatArrayOf(1772f, 1032f, 1540f, 62f, 0.49f, 0.79f, 0.94f)
        private val GRID_UP = floatArrayOf(1790f, 910f, 1620f, -112f, 0.46f, 0.74f, 0.91f)
        private val GUIDE = floatArrayOf(1870f, 882f, 1650f, 42f, 0.44f, 0.54f, 1.02f)
        private val GUIDE_UP = floatArrayOf(1870f, 814f, 1650f, -132f, 0.44f, 0.54f, 1.02f)

        private fun browsePose(page: LookPage, upper: Boolean): FloatArray = when {
            page.isGuide -> if (upper) GUIDE_UP else GUIDE
            page.screen == LookScreen.LISTS -> if (upper) GRID_UP else GRID
            upper -> RL
            else -> RD
        }

        // Level 1 cloud shaping per mode: [depth, brightness, edgeOpen, edgeFull, haze]
        private val LD = floatArrayOf(2.6f, 0.85f, 0.03f, 1.26f, 0.8f)
        private val LT = floatArrayOf(1.05f, 0.72f, 0.34f, 1.18f, 0.95f)
        private val LF = floatArrayOf(2.4f, 0.34f, 0.5f, 1.5f, 0.08f)
        private val LB = floatArrayOf(1.05f, 0.92f, 0.48f, 1.22f, 0.22f)
        private val LO = floatArrayOf(0.62f, 0.42f, 0.52f, 1.22f, 0.95f)

        fun poseOf(screen: LookScreen): FloatArray = when (screen) {
            LookScreen.DETAILS -> RF
            LookScreen.LIVE -> RL
            LookScreen.LISTS -> GRID
            else -> RD
        }

        private fun railFor(screen: LookScreen): Float = when (screen) {
            LookScreen.PROFILES, LookScreen.DETAILS, LookScreen.PROGRAMMES -> 1f
            else -> 0.3f
        }

        /**
         * Static text-safe veil cushions (x, y, w, h, alpha, padX, padY) for [screen], in 1920x1080 pixels.
         * Keeps the header line, bottom key hints, and right-hand text zones readable without per-frame work.
         */
        fun veilBoxesFor(screen: LookScreen): FloatArray = when (screen) {
            LookScreen.PROFILES -> VEIL_PROFILES
            LookScreen.DETAILS -> VEIL_DETAILS
            LookScreen.HOME -> VEIL_HOME
            LookScreen.LIVE -> VEIL_LIVE
            else -> VEIL_LISTS
        }

        // Bottom hint line & top-right clock / header zones matching OwnTV's StageFrame.
        private val VEIL_HOME = floatArrayOf(
            // Header + clock line
            188f, 44f, 1668f, 60f, 0.65f, 74f, 44f,
            // Bottom key hints
            188f, 990f, 1240f, 44f, 0.66f, 190f, 44f,
        )
        private val VEIL_LISTS = floatArrayOf(
            // Main header + clock
            636f, 44f, 1220f, 60f, 0.70f, 74f, 44f,
            // Bottom key hints
            636f, 990f, 1220f, 44f, 0.66f, 190f, 44f,
        )
        // Keep the crest soft under channel names and programme times as it crosses Live TV.
        private val VEIL_LIVE = VEIL_LISTS + floatArrayOf(
            636f, 136f, 800f, 824f, 0.68f, 160f, 94f,
        )
        private val VEIL_DETAILS = floatArrayOf(
            // Title, actions and plot column
            636f, 44f, 980f, 660f, 0.65f, 80f, 60f,
            // Bottom key hints
            636f, 990f, 1220f, 44f, 0.66f, 190f, 44f,
        )
        private val VEIL_PROFILES = floatArrayOf(
            // Bottom key hints
            188f, 990f, 1544f, 44f, 0.66f, 190f, 44f,
        )

        private fun hash(seed: Float): Float {
            val s = sin(seed * 12.9898f) * 43758.5453f
            return s - kotlin.math.floor(s)
        }

        private fun clamp01(v: Float): Float = if (v < 0f) 0f else if (v > 1f) 1f else v
        private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        private fun wrapPhase(p: Float): Float = if (p >= TWO_PI) p - TWO_PI else p
    }
}
