package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Pure physics, choreography, light-field geometry, and slat grid packing for the live Ribbed glass background.
 * Ported from the approved wave-e Ribbed glass round 4 demo:
 * - 25 glass rods with twist along 40 vertical rows (25x40) and 26 splitting edges.
 * - Two light discs (resting corner, menu-down rolling drop, riding off a front) and active light fronts
 *   (falling blade for menu up, opening curtain for film, closing frame for film back).
 * - Repairs the 7.43 s Live TV split-corner moment by fading the inner/left blade end first (bladeInnerStart/End)
 *   and timing the corner handoff smoothly so the sweep ends in one continuous bottom-right curve.
 *
 * Zero heap allocations inside step() and fillGrid().
 */

/** One light disc behind the ribbed glass wall. */
internal class RibbedDisc {
    var x = RibbedState.RX
    var y = RibbedState.RY
    var vx = 0f
    var vy = 0f
    var radius = -900f
    var vRadius = 0f
    var mode = 0 // 0 away, 1 rests, 2 sinks, 3 rolls, 4 rises, 6 rides off a front
    var t = 9f
    var halo = 80f
    var stretch = 1f

    fun set(mode: Int, x: Float, y: Float, vx: Float, vy: Float, radius: Float) {
        this.mode = mode
        this.t = 0f
        this.x = x
        this.y = y
        this.vx = vx
        this.vy = vy
        this.radius = radius
        this.vRadius = 0f
        this.halo = 60f
        this.stretch = if (mode == 3) 0.16f else 1f
    }
}

/** Active transition front (curtain, closing frame, or falling blade). */
internal class RibbedFront {
    var mode = 0 // 0 none, 1 curtain, 2 closing frame (film back -> field mode 6), 3 blade
    var amp = 0f
    var x = 0f
    var y = 0f
    var v = 0f
    var h = 0f
    var hx = 0f
    var hy = 0f
    var rad = 0f
    var dir = 1f
    var halo = 100f
    var bow = 0.3f
    var skew = 0f
    var tilt = 0f
    var tall = 200f
    var mx = 0f
    var fall = 0f
}

/**
 * Full simulation state for live Ribbed glass.
 * Every array is pre-allocated at construction; [step] and [fillGrid] allocate zero bytes.
 */
internal class RibbedState {
    val lean = LookLean()

    // 25x40 glass rod grid state.
    private val th = FloatArray(N)
    private val tv = FloatArray(N)
    private val lt = FloatArray(N)
    private val lit = FloatArray(N)
    private val gn = FloatArray(N)
    private val quiet = FloatArray(N)
    private val rev = FloatArray(N)
    private val kick = FloatArray(NS)

    // 26 splitting vertical edges.
    val rx = FloatArray(26)
    private val rv = FloatArray(26)
    val rb = FloatArray(26)
    val sd = FloatArray(26)
    val eb = FloatArray(26)
    val le = FloatArray(26)
    private val rnd = FloatArray(32)

    val discs = Array(2) { RibbedDisc() }
    var act = 0
        private set
    val front = RibbedFront()

    val line = FloatArray(4)
    private val lv = FloatArray(2)
    var src = 146f
        private set
    var tip = 0f
        private set
    var linesActive = false
        private set

    // Blade angle springs (4 control points along blade length).
    val ph = FloatArray(4)
    private val pv = FloatArray(4)

    // Up to 6 simultaneous glints: x0 y0 x1 y1 sx sy a delay length t.
    private val glints = FloatArray(6 * 10)
    private var glintIndex = 0
    private val gx = FloatArray(6 * NS)
    private val gy = FloatArray(6 * NJ)

    // Dark word-safe zone (SH = x0 y0 x1 y1; SK = strength, softX, softY, clockDark).
    val sh = FloatArray(4)
    val sk = FloatArray(4)

    // 4x14 column panel wave (revealed cell-by-cell where the light passed).
    val pan = FloatArray(56)
    val pap = FloatArray(56)
    private val pat = FloatArray(56)
    private var columnOld = 0f
    private var hasColumn = false
    var panelUniform = true
        private set

    // GPU upload buffer (40x25 RGBA32F) and tight culling spans.
    val gridData = FloatArray(N * 4)
    val span = FloatArray(NS * 2)
    private val rowMin = IntArray(NS)
    private val rowMax = IntArray(NS)
    var litK0 = 0
        private set
    var litK1 = -1
        private set
    var litY0 = 0f
        private set
    var litTwist = 0f
        private set

    // Clock, transition mode, color/fire state, and menu strip visibility.
    var time = 0f
        private set
    var since = 9f
        private set
    var type = TYPE_NONE
        private set
    var pressDir = 0
        private set
    var originX = 146f
        private set
    var originY = 540f
        private set

    var fire = 0f
        private set
    var fireMode = 0
        private set
    var fireX = 0f
        private set
    var fireY = 0f
        private set
    var stripAlpha = 1f
        private set
    var leftGlow = 0f
        private set
    var spread = 1f
        private set
    var rid = 1f
        private set
    var gate = 9999f
        private set
    var menuThere = 1f
        private set

    // Repaired Live TV (menu up) blade inner fade bounds (in px from blade origin): dims left end first.
    var bladeInnerStart = 0f
        private set
    var bladeInnerEnd = 90f
        private set

    // External film/show tint blend (0 = user hue, 1 = film tint).
    var hasTint = false
        private set
    private var tintMix = 0f

    var liveShade = 0f
        private set
    private var carrySplit = false
    private var pressCount = 0
    private var activeScreen: LookScreen = LookScreen.HOME
    private var prevScreen: LookScreen = LookScreen.HOME
    private var rideT = 0.16f
    private var ridT = 0.022f
    private var tip1 = 0f
    private var glintClock = 0f

    // Precomputed per-screen resting corner quiet masks (Home, Lists, Live, Film).
    private val quietHome = FloatArray(N)
    private val quietLists = FloatArray(N)
    private val quietLive = FloatArray(N)
    private val quietFilm = FloatArray(N)

    // Precomputed vertical wave tables.
    private val yj = FloatArray(NJ)
    private val sa = FloatArray(NJ)
    private val ca = FloatArray(NJ)
    private val sb = FloatArray(NJ)
    private val cb = FloatArray(NJ)
    private val tw = FloatArray(N)

    /** True while a transition, fade, or tint change is still actively settling. */
    val isChanging: Boolean
        get() = since < 1.38f || linesActive || front.mode != 0 ||
            discs[0].mode > 1 || discs[1].mode > 1 ||
            abs(tintMix - (if (hasTint) 1f else 0f)) > 0.003f

    /** True when the light field can drop from 60 Hz to 30 Hz at rest. */
    val atRest: Boolean
        get() = since > 1.35f && !linesActive && front.mode == 0 && discs[0].mode <= 1 && discs[1].mode <= 1

    init {
        for (j in 0 until NJ) {
            yj[j] = (j + 0.5f) / NJ * H
            sa[j] = sin(j * 0.09f)
            ca[j] = cos(j * 0.09f)
            sb[j] = sin(j * 0.16f)
            cb[j] = cos(j * 0.16f)
            for (k in 0 until NS) {
                tw[k * NJ + j] = 30f * sin(j * 0.30f + k * 0.9f)
            }
        }
        buildQuietMasks()
        reset(LookPage(LookScreen.HOME), hasColumn = false)
    }

    private fun buildQuietMasks() {
        for (k in 0 until NS) {
            val x = CX[k]
            for (j in 0 until NJ) {
                val y = yj[j]
                val corner = smooth(850f, 985f, y) * smooth(1330f, 1640f, x)
                val hintKeep = 1f - 0.88f * boxMask(x, y, 630f, 985f, 960f, 56f)
                val homeTileKeep = 1f - 0.88f * boxMask(x, y, 1300f, 865f, 620f, 110f)
                val listNameKeep = 1f - 0.88f * boxMask(x, y, 1380f, 905f, 500f, 75f)
                val liveHintKeep = 1f - 0.88f * boxMask(x, y, 630f, 985f, 960f, 56f)
                val filmBase = max(corner, smooth(800f, 1060f, y) * (1f - smooth(60f, 620f, x)))
                val filmCastKeep = 1f - 0.88f * boxMask(x, y, 604f, 870f, 1200f, 170f)

                val idx = k * NJ + j
                quietHome[idx] = corner * hintKeep * homeTileKeep
                quietLists[idx] = corner * hintKeep * listNameKeep
                quietLive[idx] = corner * liveHintKeep
                quietFilm[idx] = filmBase * filmCastKeep
            }
        }
    }

    private fun boxMask(x: Float, y: Float, bx: Float, by: Float, bw: Float, bh: Float): Float {
        val a = max(max(bx - x - 20f, x - bx - bw - 20f), 0f) / 40f
        val b = max(max(by - y, y - by - bh), 0f) / 20f
        val q = a * a + b * b
        return if (q > 11.5f) 0f else exp(-q)
    }

    private fun setQuietFor(screen: LookScreen) {
        val srcArr = when (screen) {
            LookScreen.HOME -> quietHome
            LookScreen.LIVE -> quietLive
            LookScreen.DETAILS -> quietFilm
            else -> quietLists
        }
        srcArr.copyInto(quiet)
    }

    private fun applyZoneFor(screen: LookScreen) {
        when (screen) {
            LookScreen.DETAILS -> {
                sh[0] = 590f; sh[1] = 200f; sh[2] = 1180f; sh[3] = 650f
                sk[1] = 80f; sk[2] = 70f
            }
            LookScreen.LIVE -> {
                sh[0] = 600f; sh[1] = 985f; sh[2] = 1536f; sh[3] = 1100f
                sk[1] = 72f; sk[2] = 60f
            }
            else -> {
                sh[0] = 600f; sh[1] = 985f; sh[2] = 1190f; sh[3] = 1100f
                sk[1] = 60f; sk[2] = 60f
            }
        }
    }

    private fun hasMenuFor(screen: LookScreen): Boolean =
        screen != LookScreen.DETAILS && screen != LookScreen.PROFILES &&
            screen != LookScreen.PROGRAMMES && screen != LookScreen.PLAYER

    private fun zoneStrengthFor(screen: LookScreen): Float = when (screen) {
        LookScreen.DETAILS -> 0.72f
        LookScreen.LIVE -> 1.0f
        else -> 0.9f
    }

    /** Places Ribbed glass cleanly at the resting pose of [page], with zero transition in flight. */
    fun reset(page: LookPage, hasColumn: Boolean) {
        liveShade = if (page.screen == LookScreen.LIVE) 1f else 0f
        carrySplit = false
        activeScreen = page.screen
        prevScreen = page.screen
        this.hasColumn = hasColumn && page.screen != LookScreen.DETAILS
        time = 0f
        since = 9f
        glintClock = 0f
        type = TYPE_NONE
        pressCount = 0
        pressDir = 0
        originX = 146f
        originY = page.originY.coerceIn(120f, 960f)

        th.fill(0f); tv.fill(0f); lt.fill(0f); gn.fill(0f)
        lit.fill(1f); rev.fill(1f)
        SIDE.copyInto(rx); SIDE.copyInto(sd)
        rv.fill(0f); rb.fill(0f); eb.fill(0f); le.fill(H)
        glints.fill(0f)
        glintIndex = 0

        for (d in discs) d.set(0, RX, RY, 0f, 0f, -900f)
        act = 0
        discs[0].set(1, RX, RY, 0f, 0f, RR)
        discs[0].halo = 80f
        discs[0].t = 9f

        front.mode = 0
        front.amp = 0f
        front.mx = 0f
        linesActive = false
        tip = 0f
        spread = 1f
        rid = 1f
        gate = 9999f
        leftGlow = if (page.screen == LookScreen.DETAILS) 1f else 0f
        val menuOn = hasMenuFor(page.screen)
        stripAlpha = if (menuOn) 1f else 0f
        menuThere = if (menuOn) 1f else 0f
        bladeInnerStart = 0f
        bladeInnerEnd = 90f

        tintMix = if (hasTint) 1f else 0f
        fireMode = 0
        fire = if (page.screen == LookScreen.DETAILS || hasTint) 1f else 0f

        setQuietFor(page.screen)
        applyZoneFor(page.screen)
        sk[0] = if (page.screen == LookScreen.DETAILS) 0f else zoneStrengthFor(page.screen)
        sk[3] = 0f

        val colVal = if (this.hasColumn) 1f else 0f
        pan.fill(colVal)
        pap.fill(colVal)
        pat.fill(if (this.hasColumn) 1f else -1f)
        columnOld = colVal
        panelUniform = true
    }

    fun setColumn(present: Boolean) {
        val next = present && activeScreen != LookScreen.DETAILS
        if (hasColumn == next) return
        hasColumn = next
        if (since > 1.2f) {
            val v = if (next) 1f else 0f
            pan.fill(v)
            pap.fill(v)
            pat.fill(if (next) 1f else -1f)
            columnOld = v
            panelUniform = true
        }
    }

    fun setTint(active: Boolean) {
        hasTint = active
    }

    internal fun jumpClockForTest(seconds: Float) {
        time = seconds.coerceIn(0f, TIME_WRAP - 0.001f)
    }

    /** Triggers an interruptible directional transition from [from] to [to]. */
    fun transition(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        carrySplit = linesActive && (type == TYPE_DOWN || type == TYPE_UP) &&
            to.screen != LookScreen.DETAILS
        if (carrySplit) {
            // Resume from the displayed positions, including the final blend to the resting grid.
            val blend = edgeBlend()
            for (i in rx.indices) {
                rx[i] = mix(rx[i], SIDE[i], blend)
                rv[i] *= 1f - blend
                if (type == TYPE_UP) rb[i] *= bladeEdgeMask(i)
            }
        }
        prevScreen = from?.screen ?: activeScreen
        activeScreen = to.screen
        this.hasColumn = hasColumn && to.screen != LookScreen.DETAILS
        pressCount++
        since = 0f
        originY = to.originY.coerceIn(120f, 960f)

        val seed = pressCount * 13f + to.id * 7f
        for (i in 0 until 32) rnd[i] = ribRand(seed + i * 3.7f)
        val r0 = rnd[0] - 0.5f
        val r1 = rnd[1] - 0.5f

        type = when {
            to.screen == LookScreen.DETAILS && prevScreen != LookScreen.DETAILS -> TYPE_FILM
            prevScreen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS -> TYPE_FILM_BACK
            else -> {
                val dir = if (from == null) 1 else to.place.compareTo(from.place)
                if (dir >= 0) TYPE_DOWN else TYPE_UP
            }
        }
        originX = if (type == TYPE_FILM || type == TYPE_FILM_BACK) 997f else 74f

        // Clear stale glints belonging to the previous split.
        var gIdx = 0
        while (gIdx < 60) {
            glints[gIdx + 6] = 0f
            gIdx += 10
        }
        setQuietFor(to.screen)
        for (k in 0 until NS) kick[k] = ribRand(seed + k * 1.9f) - 0.5f

        front.amp = 0f
        front.mode = 0
        front.mx = 0f
        linesActive = false
        var prevMax = 0f
        for (i in 0 until 56) if (pap[i] > prevMax) prevMax = pap[i]
        columnOld = prevMax
        pan.fill(0f)
        pat.fill(-1f)
        rid = 1f
        spread = if (type == TYPE_DOWN) 0f else 1f
        gate = if (type == TYPE_FILM_BACK) 0f else 9999f
        rev.fill(1f)
        bladeInnerStart = 0f
        bladeInnerEnd = 90f

        val d = discs[act]
        val other = act xor 1
        if (type == TYPE_FILM_BACK) {
            // Light stays on the same disc, ducks, and cools back to user hue.
            d.vy += 520f
        } else {
            if (d.mode != 0) {
                d.mode = 2
                d.t = 0f
            }
            act = other
            discs[other].set(0, RX, RY, 0f, 0f, -900f)
        }

        if (type != TYPE_FILM) {
            addGlint(1880f, 1010f, originX, originY, 120f, 210f, 1.05f, 0f, 0.17f)
        }

        when (type) {
            TYPE_DOWN -> {
                src = 146f
                bornLines(originY, 1)
                discs[act].set(3, 160f, originY - 14f, 300f + r0 * 160f, -380f + r1 * 260f, -240f)
            }
            TYPE_UP -> {
                src = 146f
                bornLines(originY, -1)
                front.mode = 3
                front.x = 150f
                front.y = (originY + 92f).coerceIn(240f, 760f)
                front.fall = 0f
                front.v = 0f
                front.h = 300f
                ph.fill(0.02f)
                pv.fill(0f)
                pv[0] = 5f + r0
            }
            TYPE_FILM -> {
                src = 1124f
                bornLines(330f, 0)
                front.mode = 1
                front.x = 1116f
                front.y = 340f
                front.h = -90f
                front.v = 0f
                front.halo = 85f
                front.bow = 0.34f + r0 * 0.12f
                front.skew = r1 * 120f
                front.tilt = 0.05f * r0
                front.tall = 190f
                fireMode = 1
                fireX = 1100f
                fireY = 330f
                fire = -120f
            }
            TYPE_FILM_BACK -> {
                front.mode = 2
                front.dir = -1f
                front.x = 997f
                front.y = 352f
                front.h = 1f
                front.v = 0f
                front.halo = 150f
                front.skew = r0
                fireMode = 2
                fireX = 997f
                fireY = 352f
                fire = 2600f
            }
        }
    }

    private fun bornLines(y: Float, dir: Int) {
        linesActive = true
        // An interrupted split keeps its spring velocities and finishes opening in place.
        if (carrySplit) {
            pressDir = dir
            return
        }
        le.fill(y + 12f)
        line[0] = y - 12f
        line[1] = y + 12f
        line[2] = y
        line[3] = 300f
        lv[0] = if (dir > 0) -1500f else if (dir < 0) -3000f else -2600f
        lv[1] = if (dir > 0) 3000f else if (dir < 0) 1500f else 2600f
        pressDir = dir
        tip = 1f
        for (i in 0 until 26) {
            rx[i] = src
            rv[i] = 0f
            rb[i] = 0f
        }
    }

    private fun addGlint(x0: Float, y0: Float, x1: Float, y1: Float, sx: Float, sy: Float, a: Float, delay: Float, len: Float) {
        val o = glintIndex * 10
        glintIndex = (glintIndex + 1) % 6
        glints[o] = x0; glints[o + 1] = y0
        glints[o + 2] = x1; glints[o + 3] = y1
        glints[o + 4] = sx; glints[o + 5] = sy
        glints[o + 6] = a; glints[o + 7] = delay
        glints[o + 8] = len; glints[o + 9] = 0f
    }

    /** Advances simulation by [dtRaw] seconds, substepped at <= 120 Hz for rod-spring stability. */
    fun step(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0f, 0.05f)
        if (dt <= 0f) return
        val steps = max(1, ceil(dt * 120f).toInt())
        val h = dt / steps
        for (i in 0 until steps) {
            stepOnce(h)
        }
    }

    private fun stepOnce(dt: Float) {
        time = (time + dt) % TIME_WRAP
        since = min(since + dt, 100f)
        val e = since
        val big = type != TYPE_NONE
        val live = activeScreen == LookScreen.LIVE
        liveShade += ((if (live) 1f else 0f) - liveShade) * min(1f, dt / (if (live) 0.035f else 0.15f))

        stepBody(discs[0], dt)
        stepBody(discs[1], dt)
        stepFront(dt, e)
        stepLines(dt, e)
        stepGlints(dt, e, big)
        stepGrid(dt, e, big)

        if (type == TYPE_FILM_BACK && e < 0.7f) {
            val q = if (e < 0.3f) 1f - smooth(0.03f, 0.12f, e) else smooth(0.40f, 0.50f, e)
            rev.fill(q)
        }

        // Update word-safe dark zone once the previous corner has cleared.
        if (e > 0.075f || !big) {
            applyZoneFor(activeScreen)
        }
        val zStrength = zoneStrengthFor(activeScreen)
        val dn = type == TYPE_DOWN && e < 0.8f
        var skTo = zStrength
        if (dn) skTo *= mix(0.82f, 1f, smooth(0.36f, 0.7f, e))
        if (big) {
            if (activeScreen == LookScreen.DETAILS) skTo *= smooth(0.23f, 0.29f, e) * (1f - smooth(0.55f, 0.8f, e))
            else if (type != TYPE_DOWN) skTo *= if (e > 1.1f) 1f else smooth(0.18f, 0.42f, e)
        }
        sk[0] = if (big) sk[0] + (skTo - sk[0]) * min(1f, dt / 0.012f) else skTo
        if (dn) {
            val q = smooth(0.36f, 0.7f, e)
            sk[1] = mix(190f, 60f, q)
            sk[2] = mix(210f, 60f, q)
        }
        sk[3] = if (big && activeScreen != LookScreen.DETAILS && e < 1.3f) 0.8f * smooth(0.16f, 0.34f, e) else 0f

        if (spread < 1f) {
            val a = discs[act]
            if (type == TYPE_DOWN) spread = max(spread, smooth(120f, 440f, a.radius))
            if (e > 1f) spread = 1f - (1f - spread) * 0.9f
            if (spread > 0.998f) spread = 1f
        }

        // Column panel reveals cell-by-cell where the light passed; old panel fades out cleanly.
        if (!hasColumn || activeScreen == LookScreen.DETAILS) {
            pan.fill(0f)
        } else if (big) {
            for (i in 0 until 56) {
                val x = 148f + 448f / 3f * (i and 3)
                val y = (i shr 2) * H / 13f
                if (pat[i] < 0f && e > 0.13f && (e > (if (type == TYPE_FILM_BACK) 0.215f else 0.42f) || wave(x, y, zFront(x, y)) >= 30f)) {
                    pat[i] = 0f
                }
                if (pat[i] >= 0f && pat[i] < 1f) pat[i] = min(1f, pat[i] + dt / 0.12f)
                val u = max(0f, pat[i])
                pan[i] = u * u * (3f - 2f * u)
            }
        } else {
            pan.fill(1f)
        }
        val was = if (!big) 0f else columnOld * (1f - smooth(0.01f, 0.067f, e))
        var same = true
        for (i in 0 until 56) {
            pap[i] = max(pan[i], was)
            if (pap[i] != pap[0]) same = false
        }
        panelUniform = same

        // Menu fine ribs fade out during transitions and return softly at rest on menu screens.
        val menuOn = hasMenuFor(activeScreen)
        val stripGoal = if ((big && e < 0.42f) || !menuOn) 0f else 1f
        val stripTau = if (big && e < 0.42f) 0.045f else 0.2f
        stripAlpha += (stripGoal - stripAlpha) * min(1f, dt / stripTau)
        if (stripAlpha < 0.003f) stripAlpha = 0f
        if (stripAlpha > 0.997f) stripAlpha = 1f

        menuThere = when {
            !menuOn -> 0f
            !hasMenuFor(prevScreen) -> smooth(0.18f, 0.32f, e)
            else -> 1f
        }

        // Smooth external film tint when no active film-sweep fire front owns the color.
        if (activeScreen != LookScreen.DETAILS && front.mode == 0 && leftGlow > 0f) {
            leftGlow = max(0f, leftGlow - dt * 10f)
        }
        val tintGoal = if (hasTint) 1f else 0f
        tintMix += (tintGoal - tintMix) * (1f - exp(-dt * 4.5f))
        if (abs(tintMix - tintGoal) < 0.002f) tintMix = tintGoal
        if (fireMode == 0 && activeScreen != LookScreen.DETAILS) {
            fire = tintMix
        }
    }

    private fun stepBody(d: RibbedDisc, dt: Float) {
        d.t += dt
        if (d.mode == 0) return
        if (d.t > 0.08f) d.stretch += (1f - d.stretch) * min(1f, dt / 0.085f)
        if (d.mode == 2) {
            // Let the departing rim coast instead of stopping horizontally on a reversal.
            d.vx *= 1f - 6f * dt
            d.x += d.vx * dt
            d.vy += 26000f * dt
            d.y += d.vy * dt
            d.radius -= (d.radius + 60f) * min(1f, dt / 0.09f)
            d.halo += (45f - d.halo) * min(1f, dt / 0.08f)
            if (d.t > 0.24f) {
                d.mode = 0
                d.radius = -900f
            }
            return
        }
        val bx = sin(time * 1.26f) * 52f + sin(time * 0.47f + 1f) * 26f
        val by = sin(time * 0.9f + 2f) * 26f + sin(time * 1.7f) * 9f
        val tx = RX + bx + 26f * lean.x
        val ty = RY + by + 26f * lean.y
        var rt = RR + 18f * sin(time * 1.05f + 0.6f)
        when (d.mode) {
            3 -> {
                if (d.t < 0.10f) {
                    d.radius = mix(-240f, -62f, smooth(0f, 0.10f, d.t))
                    d.halo = 60f
                    return
                }
                val go = smooth(0.06f, 0.26f, d.t)
                val dist = hypot(tx - d.x, ty - d.y)
                val q = smooth(180f, 1050f, dist)
                d.vx += ((tx - d.x) * (65f + rnd[2] * 14f) * go - d.vx * 13.2f) * dt
                d.vy += ((ty - d.y) * (39f + rnd[3] * 19f) - d.vy * 10.8f) * dt
                d.x += d.vx * dt
                d.y += d.vy * dt
                // Let the core trail the halo until the light clears the column.
                val open = smooth(220f, 1080f, d.x)
                rt = mix(rt, mix(240f, 500f + rnd[4] * 120f, open), q)
                d.vRadius += ((rt - d.radius) * 125f - d.vRadius * 18f) * dt
                d.radius += d.vRadius * dt
                d.halo += (mix(80f, 145f + 65f * open, q) - d.halo) * min(1f, dt / 0.06f)
                if (d.t > 2f) d.mode = 1
            }
            6 -> {
                d.vx += ((tx - d.x) / rideT - d.vx) * min(1f, dt / 0.035f)
                d.vy += ((ty - d.y) / rideT - d.vy) * min(1f, dt / 0.035f)
                rid += (1f - rid) * min(1f, dt / ridT)
                if (rid > 0.998f) rid = 1f
                d.x += d.vx * dt
                d.y += d.vy * dt
                d.vRadius += ((rt - d.radius) * 60f - d.vRadius * 15.5f) * dt
                d.radius += d.vRadius * dt
                d.halo += (80f - d.halo) * min(1f, dt / 0.12f)
                if (d.t > 1.4f) d.mode = 1
            }
            else -> {
                val k = if (d.mode == 4) 62f else 32f
                val c = if (d.mode == 4) 11.5f else 5.8f
                d.vx += ((tx - d.x) * k - d.vx * c) * dt
                d.vy += ((ty - d.y) * k - d.vy * c) * dt
                d.x += d.vx * dt
                d.y += d.vy * dt
                d.vRadius += ((rt - d.radius) * 70f - d.vRadius * 13f) * dt
                d.radius += d.vRadius * dt
                d.halo += (80f - d.halo) * min(1f, dt / 0.1f)
                if (d.mode == 4 && d.t > 2f) d.mode = 1
            }
        }
    }

    private fun ride(at: Float, sideFlag: Boolean, from: Float, dt: Float) {
        val d = discs[act]
        if (d.mode == 0 && at > from) {
            val v = ((at - tip1) / max(dt, 1e-4f)).coerceIn(1500f, 2900f)
            if (sideFlag) {
                d.set(6, at + 40f, 1190f, v, 0f, 110f)
                rideT = 0.15f
                rid = 0f
                ridT = 0.03f
            } else {
                // Smooth corner arrival from the outer tip of the falling blade (no sudden separate glow).
                d.set(6, 1965f, at + 330f, 0f, v, 310f)
                rideT = 0.105f
                rid = 0f
                ridT = 0.045f
            }
            d.halo = 70f
        }
        tip1 = at
    }

    private fun stepFront(dt: Float, e: Float) {
        if (front.mode == 0) return
        when (type) {
            TYPE_FILM -> {
                if (e > 0.05f) {
                    front.v += ((if (e < 0.08f) 6000f else 26000f) - front.v * 4.2f) * dt
                    front.h += front.v * dt
                }
                front.x += (985f - front.x) * min(1f, dt * 8f)
                front.halo = (85f + max(front.h, 0f) * 0.20f).coerceIn(85f, 190f)
                front.tall += ((if (e < 0.1f) 260f else 1500f) - front.tall) * min(1f, dt / 0.10f)
                front.amp = smooth(0f, 0.10f, e) * (1f - smooth(0.95f, 1.25f, e))
                fire = -160f + e * 5200f
                leftGlow += ((if (e > 0.5f) 1f else 0f) - leftGlow) * min(1f, dt / 0.35f)
                front.bow += (0.86f - front.bow) * min(1f, dt / 0.22f) * smooth(0.12f, 0.3f, e)
                if (e > 0.12f) ride(front.x + front.h * (1f - front.bow * 0.37f) + front.skew * 0.61f, true, 1480f, dt)
                if (e > 1.25f) {
                    front.mode = 0
                    front.amp = 0f
                    fireMode = 0
                    fire = 1f
                }
            }
            TYPE_FILM_BACK -> {
                val w = 13.6f
                val q = max(0f, e - 0.03f)
                val z = exp(-w * q) * (1f + w * q)
                front.h = z
                front.hx = mix(127f, 1000f, z)
                front.hy = mix(211f, 800f, z)
                front.y = mix(352f, 470f, z)
                front.rad = 14f + 190f * sin(PI.toFloat() * z.coerceIn(0f, 1f))
                val g = max(0f, e - 0.185f)
                val u = (g / 0.19f).coerceIn(0f, 1f)
                front.mx = u * u * (1.9f - 0.9f * u)
                front.x = mix(997f, 1560f, u * u)
                front.y = mix(front.y, 900f, u * u)
                front.hx += 90f * u
                front.hy += 40f * u
                gate = if (e < 0.185f) 0f else mix(420f, 1560f, ((e - 0.185f) / 0.15f).coerceIn(0f, 1f))
                front.halo = mix(26f, 125f, smooth(0f, 0.35f, z)) + 54f * u
                front.amp = smooth(0.02f, 0.10f, e) * (1f - smooth(0.40f, 0.50f, e))
                fire = mix(60f, 1500f, z) - 140f + 260f * (z - 0.4f)
                leftGlow += (0f - leftGlow) * min(1f, dt / 0.05f)
                if (e > 0.52f) {
                    front.mode = 0
                    front.amp = 0f
                    front.mx = 0f
                    fireMode = 0
                    fire = if (hasTint) 1f else 0f
                }
            }
            TYPE_UP -> {
                if (e > T1 - 0.03f) {
                    val hStep = dt * 0.5f
                    for (j in 0 until 2) {
                        val g = 36f + 12f * sin(ph[0].coerceIn(0f, 1.7f))
                        pv[0] += (g - pv[0] * (3.2f + 4f * smooth(1.3f, 2.1f, ph[0]))) * hStep
                        ph[0] += pv[0] * hStep
                        for (i in 1 until 4) {
                            pv[i] += ((ph[i - 1] - ph[i]) * (660f + 90f * rnd[i + 4]) - (pv[i] - pv[i - 1]) * 27f - pv[i] * 0.8f) * hStep
                            ph[i] += pv[i] * hStep
                        }
                    }
                }
                if (e > 0.24f) {
                    front.fall += 30000f * dt
                    front.y += front.fall * dt
                }
                front.h = mix(300f, 2300f, smooth(0.02f, 0.26f, e))
                front.amp = smooth(0.03f, 0.11f, e)
                // Repair for 7.43 s split-corner issue: dim the inner/left end of the falling blade first over
                // e = 0.23..0.37 s (frames 440..448) while carrying the bright outer tip smoothly into the corner.
                val innerFade = smooth(0.23f, 0.37f, e)
                bladeInnerStart = mix(0f, 1480f, innerFade)
                bladeInnerEnd = mix(90f, 1760f, innerFade)
                ride(crest(1840f), false, 640f, dt)
                if (ph[0] > 3.6f || front.y > 1420f || e > 1.2f) {
                    front.mode = 0
                    front.amp = 0f
                }
            }
        }
    }

    private fun stepLines(dt: Float, e: Float) {
        if (!linesActive) return
        val quick = if (type == TYPE_UP) 0.024f else 0.028f
        val level = if (carrySplit) 5 else (floor((e - T1) / quick).toInt() + 1).coerceIn(0, 5)
        val n = 1 shl (5 - level)
        val up = pressDir < 0
        val dn = pressDir > 0

        for (i in 0 until 26) {
            var mean = 0f
            var cnt = 0
            val g = i / n
            val right = SIDE[i] > src - 2f
            val endQ = min(26, (g + 1) * n)
            for (q in g * n until endQ) {
                if ((SIDE[q] > src - 2f) == right) {
                    mean += SIDE[q]
                    cnt++
                }
            }
            if (cnt > 0) mean /= cnt
            val to = when (level) {
                0 -> src
                5 -> SIDE[i]
                else -> src + (mean - src) * (0.22f + level * 0.17f)
            }
            val far = abs(SIDE[i] - src) / 1920f
            val w = if (type == TYPE_UP) 20f + 18f * far * smooth(0.13f, 0.20f, e) else 20f
            rv[i] += ((to - rx[i]) * w * w - rv[i] * 1.52f * w) * dt
            rx[i] += rv[i] * dt
            val tb = if (carrySplit) {
                0f
            } else if (level == 0) {
                1f
            } else {
                (0.95f - 0.5f * far) *
                    (0.45f + 0.55f * rnd[i]) *
                    exp(-max(0f, e - T1 - 0.10f) / (if (type == TYPE_UP) 0.065f else 0.13f)) *
                    (if (level < 5) 1f / sqrt(n.toFloat()) else 1f) *
                    (1f - if (type == TYPE_UP) smooth(0.26f, 0.33f, e) else smooth(0.6f, 1.0f, e))
            }
            rb[i] += (smooth(0f, 0.03f, e) * tb - rb[i]) * min(1f, dt / 0.018f)
        }

        lv[0] += ((-190f - line[0]) * (if (up) 190f else 120f) - lv[0] * (if (up) 22f else 18f)) * dt
        val loTarget = if (up && e < 0.2f) 540f else 1270f
        lv[1] += ((loTarget - line[1]) * (if (dn) 190f else 120f) - lv[1] * (if (dn) 22f else 18f)) * dt
        line[0] += lv[0] * dt
        line[1] += lv[1] * dt
        tip = if (carrySplit) tip * (1f - dt / 0.06f) else 1f - smooth(0.10f, 0.36f, e)
        line[3] += (680f - line[3]) * min(1f, dt / 0.1f)
        val farOff = if (type == TYPE_FILM) 560f * smooth(0.09f, 0.17f, e) else 0f
        for (i in 0 until 26) {
            if (up && e > 0.07f) {
                val to = min(1290f, max(500f, crest(max(rx[i], 170f)) + 90f) + 150f * rnd[31 - i])
                le[i] += (to - le[i]) * min(1f, dt / (0.03f + 0.03f * rnd[i]))
            } else {
                le[i] = line[2] + (line[1] - line[2]) * (1f - 0.24f * rnd[i]) + farOff
            }
        }
        if (e > (if (up) 0.35f else 1.0f)) {
            linesActive = false
            rb.fill(0f)
            SIDE.copyInto(rx)
        }
    }

    private fun stepGlints(dt: Float, e: Float, big: Boolean) {
        var i = 0
        while (i < 60) {
            if (glints[i + 6] != 0f) {
                glints[i + 9] += dt
                if (glints[i + 9] > glints[i + 7] + glints[i + 8] * 1.6f) glints[i + 6] = 0f
            }
            i += 10
        }
        glintClock += dt
        if (glintClock >= 3.7f) {
            glintClock -= 3.7f
            if (!big || e > 1.1f) {
                val k = 20 + floor(ribRand(time * 5f + 2f) * 4.99f).toInt().coerceIn(0, 4)
                addGlint(CX[k], 1110f, CX[k], 850f, 34f, 70f, 0.7f, 0f, 1.2f)
            }
        }
    }

    private fun stepGrid(dt: Float, e: Float, big: Boolean) {
        val d0 = discs[0]
        val d1 = discs[1]
        val on0 = d0.radius > -300f
        val on1 = d1.radius > -300f
        val activeDisc = discs[act]
        val push = (hypot(activeDisc.vx, activeDisc.vy) / 1600f).coerceIn(0f, 1f) * (if (activeDisc.vx < 0f) -1f else 1f)
        val hasFront = front.mode != 0 && front.amp > 0.02f
        val fs = if (front.mode == 2) front.dir * 0.6f else 1f
        val moves = big && e < 1.3f
        val reach = e * 27000f + 60f
        val dark = min(1f, dt / (if (type == TYPE_FILM_BACK) 0.029f else 0.024f))
        val late = if (type == TYPE_FILM) 0.72f else if (type == TYPE_FILM_BACK) 0.6f else 0.58f
        val above = activeDisc.y - max(activeDisc.radius, 0f) - 60f
        val uncover = type == TYPE_UP && e > 0.14f && e < 1.2f
        val back = min(1f, dt / (if (type == TYPE_FILM) 0.09f else 0.07f))
        val kL = min(1f, dt / 0.018f)
        val kG = min(1f, dt / 0.016f)

        var ng = 0
        var gi = 0
        while (gi < 60) {
            val q = glints[gi + 9] - glints[gi + 7]
            if (glints[gi + 6] != 0f && q > 0f) {
                val u = q / glints[gi + 8]
                val v = if (u < 1f) u * u * (3f - 2f * u) else 1f
                val a = glints[gi + 6] * min(1f, q / 0.05f) * (1f - smooth(0.75f, 1.15f, u))
                val x = mix(glints[gi], glints[gi + 2], v)
                val y = mix(glints[gi + 1], glints[gi + 3], v)
                for (k in 0 until NS) gx[ng * NS + k] = a * bell((CX[k] - x) / glints[gi + 4])
                for (j in 0 until NJ) gy[ng * NJ + j] = bell((yj[j] - y) / glints[gi + 5])
                ng++
            }
            gi += 10
        }

        for (k in 0 until NS) {
            val x = CX[k]
            val x0 = (x - d0.x) * (x - d0.x)
            val x1 = (x - d1.x) * (x - d1.x)
            val w0 = 52f * (1f + kick[k] * 0.7f)
            val a = time * 1.1f + k * 0.75f
            val b = time * 1.9f - k * 0.53f
            val saK = 3.6f * sin(a)
            val caK = 3.6f * cos(a)
            val sbK = 2.8f * sin(b)
            val cbK = 2.8f * cos(b)
            for (j in 0 until NJ) {
                val y = yj[j]
                val n = k * NJ + j
                var l = if (on0) nearDisc(d0, x0, y) else 0f
                var p = push
                if (on1) {
                    val q = nearDisc(d1, x1, y)
                    if (q > l) l = q
                }
                val z = if (hasFront || (moves && front.mode != 0)) zFront(x, y) else 999f
                if (hasFront) {
                    val denom = if (z > 0f) (if (front.mode == 3) 80f else front.halo * 0.6f) else 45f
                    var q = front.amp * bell(z / denom)
                    if (front.mode == 3 && bladeInnerStart > 0f) {
                        q *= smooth(bladeInnerStart, bladeInnerEnd, hypot(x - front.x, y - front.y))
                    }
                    if (q > l) {
                        l = q
                        p = if (front.mode == 3) 1f else (if (x > front.x) 1f else -1f) * fs
                    }
                }
                if (uncover && k > 12) {
                    if (e < 0.16f) rev[n] = 0f
                    else if (front.mode == 0 || z < -14f) rev[n] += (1f - rev[n]) * min(1f, dt / 0.022f)
                }
                lt[n] += (l - lt[n]) * kL
                var gSum = 0f
                for (gIdx in 0 until ng) gSum += gx[gIdx * NS + k] * gy[gIdx * NJ + j]
                gn[n] += (gSum - gn[n]) * kG

                if (moves) {
                    if (e < 0.2f) {
                        if (hypot(x - originX, (y - originY) * 1.2f) < reach) lit[n] -= lit[n] * dark
                    } else if (e > late || (wave(x, y, z) >= 0f && (type != TYPE_UP || x < 1400f || y < above || e > 0.9f))) {
                        lit[n] += (1f - lit[n]) * back
                    }
                    if (e > 1f) lit[n] = 1f - (1f - lit[n]) * 0.9f
                }

                val c = th[n]
                val left = if (k > 0) th[n - NJ] else c
                val right = if (k < NS - 1) th[n + NJ] else c
                val up = if (j > 0) th[n - 1] else c
                val down = if (j < NJ - 1) th[n + 1] else c
                tv[n] += (
                    -85f * c - 1.7f * tv[n] +
                        150f * (left + right - 2f * c) +
                        1500f * (up + down - 2f * c) +
                        w0 * l * p +
                        saK * ca[j] + caK * sa[j] +
                        sbK * cb[j] + cbK * sb[j] +
                        gn[n] * tw[n]
                    ) * dt
            }
        }
        for (n in 0 until N) th[n] += tv[n] * dt
    }

    private fun nearDisc(d: RibbedDisc, dx2: Float, y: Float): Float {
        val b = (y - d.y) * d.stretch
        return bell((sqrt(dx2 + b * b) - d.radius) / (d.halo * 0.75f))
    }

    private fun phi(l: Float): Float {
        val t = min(l / 1950f, 1.1f)
        val u = 1f - t
        return ph[0] * u * u * u + 3f * ph[1] * u * u * t + 3f * ph[2] * u * t * t + ph[3] * t * t * t
    }

    private fun crest(x: Float): Float {
        val a = max(1f, x - front.x)
        var l = max(40f, a)
        var y = front.y
        for (i in 0 until 4) {
            val f = phi(l)
            if (f < 0.06f) return -400f
            if (f > 3f) return 1600f
            y = (front.y - a / tan(f)).coerceIn(-900f, 2200f)
            l = hypot(a, y - front.y)
        }
        return y.coerceIn(-400f, 1600f)
    }

    private fun sdRect(x: Float, y: Float): Float {
        val a = abs(x - front.x) - front.hx + front.rad
        val b = abs(y - front.y) - front.hy + front.rad
        return hypot(max(a, 0f), max(b, 0f)) + min(max(a, b), 0f) - front.rad
    }

    private fun zFront(x: Float, y: Float): Float = when (front.mode) {
        1 -> {
            val e = y - front.y
            abs(x - front.x + front.tilt * e) - (front.h * (1f - front.bow * e * e / 1166400f) + front.skew * e / 1080f)
        }
        2 -> {
            val z = sdRect(x, y) * front.dir
            if (front.mx == 0f) z else {
                val d = discs[act]
                mix(z, hypot(x - d.x, (y - d.y) * d.stretch) - d.radius, front.mx)
            }
        }
        3 -> {
            val a = x - front.x
            val b = y - front.y
            val l = hypot(a, b)
            var q = atan2(a, -b)
            if (q < -2.2f) q += TWO_PI
            (q - phi(l)) * l
        }
        else -> 999f
    }

    private fun wave(x: Float, y: Float, z: Float): Float = when (type) {
        TYPE_DOWN -> {
            val d = discs[act]
            -((x - d.x) * 0.86f + (y - d.y) * 0.5f) - max(0f, d.radius) * 0.45f
        }
        TYPE_UP -> if (since < T1) -1f else -z - 30f
        TYPE_FILM -> -z - 30f
        TYPE_FILM_BACK -> when {
            gate > 1550f -> 1000f
            gate > 0f -> gate - x * 0.75f - y * 0.66f - 60f
            else -> -z - 40f
        }
        else -> 1f
    }

    /** Active field shader variant: 0 discs, 1 curtain, 3 blade, 6 film-back closing frame. */
    fun fieldVariant(): Int = when {
        front.mode == 0 || front.amp <= 0.001f -> FIELD_DISC
        front.mode == 2 && type == TYPE_FILM_BACK -> FIELD_BACK
        front.mode == 1 -> FIELD_CURTAIN
        front.mode == 3 -> FIELD_BLADE
        else -> FIELD_DISC
    }

    /** True when the active front contributes to the glass pass (`FRONT = 1`). */
    fun hasFrontLight(): Boolean = front.mode != 0 && front.amp > 0.001f

    private fun edgeBlend(): Float =
        if (type == TYPE_UP) smooth(0.18f, 0.335f, since) else smooth(0.32f, 0.48f, since)

    private fun bladeEdgeMask(i: Int): Float =
        1f - smooth(0.105f + 0.009f * (i and 3), 0.172f + 0.009f * (i and 3), since)

    /** Prepares merged edge positions [sd] and brightness [eb] when [linesActive] is true. */
    fun prepareEdges() {
        if (!linesActive) return
        val h = edgeBlend()
        rb.copyInto(eb)
        for (i in 0 until 26) {
            sd[i] = mix(rx[i], SIDE[i], h)
            for (j in i + 1 until 26) {
                val q = abs(rx[j] - rx[i])
                if (q < 12f) {
                    val w = exp(-q / 3f)
                    eb[i] += rb[j] * w
                    eb[j] += rb[i] * w
                }
            }
            val mask = if (type == TYPE_UP) bladeEdgeMask(i) else 1f
            eb[i] = if (i == 0 || i == 25) 0f else min(1.25f, eb[i]) * mask
        }
        sd[0] = 0f
        sd[25] = W
        for (i in 1 until 25) {
            if (sd[i] - sd[i - 1] < 1f) sd[i] = sd[i - 1]
        }
    }

    /** Packs the 40x25 rod state into [gridData] and computes tight lit spans [span] & [litK0]..[litK1]. */
    fun fillGrid(allLit: Boolean) {
        litK0 = NS
        litK1 = -1
        litY0 = H
        litTwist = 0f
        for (k in 0 until NS) {
            var j0 = NJ
            var j1 = -1
            for (j in 0 until NJ) {
                val n = k * NJ + j
                val a = n * 4
                val litSm = if (lit[n] >= 0.85f) 1f else smooth(0f, 0.85f, lit[n])
                val v = (1f - litSm * (1f - quiet[n])) * rev[n]
                gridData[a] = th[n]
                gridData[a + 1] = v
                gridData[a + 2] = lt[n]
                gridData[a + 3] = gn[n]
                if (v > 0f) {
                    if (j < j0) j0 = j
                    j1 = j
                    val q = abs(th[n])
                    if (q > litTwist) litTwist = q
                }
            }
            rowMin[k] = j0
            rowMax[k] = j1
        }
        for (k in 0 until NS) {
            val l = max(0, k - 1)
            val r = min(NS - 1, k + 1)
            val j0 = min(rowMin[l], min(rowMin[k], rowMin[r]))
            val j1 = max(rowMax[l], max(rowMax[k], rowMax[r]))
            var y0 = 0f
            var y1 = 0f
            if (allLit) {
                y1 = H
                if (type == TYPE_FILM_BACK && gate > 0f) {
                    y0 = ((gate - SIDE[k + 1] * 0.75f - 260f) / 0.66f).coerceIn(0f, H)
                }
            } else if (j1 >= 0) {
                y0 = max(0f, (j0 - 1.5f) * H / NJ)
                y1 = min(H, (j1 + 2.5f) * H / NJ)
            }
            span[k * 2] = y0
            span[k * 2 + 1] = y1
            if (y1 > y0) {
                if (k < litK0) litK0 = k
                litK1 = k
                if (y0 < litY0) litY0 = y0
            }
        }
    }

    companion object {
        const val NS = 25
        const val NJ = 40
        const val N = NS * NJ
        const val W = 1920f
        const val H = 1080f
        const val T1 = 0.10f
        const val RX = 1978f
        const val RY = 1210f
        const val RR = 231f
        const val TIME_WRAP = 3600f
        private const val TWO_PI = (2.0 * PI).toFloat()

        const val TYPE_NONE = 0
        const val TYPE_DOWN = 1
        const val TYPE_UP = 2
        const val TYPE_FILM = 3
        const val TYPE_FILM_BACK = 4

        const val FIELD_DISC = 0
        const val FIELD_CURTAIN = 1
        const val FIELD_BLADE = 2
        const val FIELD_BACK = 3

        val SIDE = floatArrayOf(
            0f, 80f, 146f, 224f, 305f, 384f, 450f, 534f, 605f, 699f, 779f, 849f, 924f,
            998f, 1072f, 1156f, 1238f, 1304f, 1371f, 1451f, 1548f, 1607f, 1677f, 1770f, 1845f, 1920f,
        )
        val CX = FloatArray(NS) { (SIDE[it] + SIDE[it + 1]) * 0.5f }

        private fun bell(z: Float): Float {
            val q = z * z
            return if (q > 11.5f) 0f else exp(-q)
        }

        private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        internal fun ribRand(i: Float): Float {
            val s = sin(i.toDouble() * 127.1 + 11.7) * 43758.5453
            return (s - floor(s)).toFloat()
        }
    }
}
