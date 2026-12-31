package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure motion, choreography, interruptible transitions, wrapped slow-life oscillators, bounding box,
 * transition spark dot, and zero-allocation uniform packing for the Rings background.
 * Ported directly from rings-move.js and rings-core.js, with the 7.20 s menu-up launch repair.
 */

internal class RingsDisc {
    val x = DoubleArray(RingsIdx.N)
    val t = DoubleArray(RingsIdx.N)
    val a = DoubleArray(RingsIdx.N)
    val f = DoubleArray(RingsIdx.N)
    val vArr = DoubleArray(RingsIdx.N)
    val turns = DoubleArray(RingsIdx.BANDS)
    val k = DoubleArray(RingsIdx.BANDS)

    // Wrapped slow-life oscillator phases [0, TAU) for periods 109, 203, 149, 181, 167, 131, 89 s.
    val slowPhase = DoubleArray(SLOW_PERIODS.size)
    var glintTime = 0.0
    var glintIndex = 0

    var side = 1
    var oside = 1
    var bed = 0.0
    var cut = 0.0
    var on = false
    var phase = 0.0
    var life = 1.0
    var ease = 1.0
    var gl = 1.0
    var took = false
    var settled = true
    var fromSlot = 0
    var toSlot = 0
    var share = 1.0
    var front = -1.0
    var much = 1.0
    var v = 0.0
    var q = 9.0
    var plan = PLAN_NONE
    var loose = false
    var px = 0.0
    var py = 0.0
    var sg = 1.0
    var r0 = 0.0
    var r1 = 0.0
    var r2 = 0.0
    var cx = 0.0
    var cy = 0.0
    var radTarget = 1.0
    var sum = 0.0
    var hb = 0
    var hf = 0.5
    var outEdge = true

    var xPos = 0.0
    var yPos = 0.0
    var rad = 1.0
    var sq = 1.0
    var rim = 1.0
    var kick = 0.0
    var ember = 0.0
    var ox = 0.0
    var oy = 0.0
    var oR = 1.0
    var quick = 1.0
    var linger = 0.0
    var lim = 1.0
    var ahb = 0
    var ahf = 0.5
    var aout = true
    var turn = 1.0

    // Transition glint (spark head tail along rim).
    var glintOn = 0.0
    var glintR = 0.0
    var glintAlong = 0.0
    var glintBack = 1.0
    var glintLong = 200.0

    fun reset(): RingsDisc {
        side = 1
        oside = 1
        bed = 0.0
        cut = 0.0
        on = false
        phase = 0.0
        slowPhase.fill(0.0)
        glintTime = 0.0
        glintIndex = 0
        life = 1.0
        ease = 1.0
        gl = 1.0
        took = false
        settled = true
        fromSlot = 0
        toSlot = 0
        share = 1.0
        front = -1.0
        much = 1.0
        v = 0.0
        q = 9.0
        plan = PLAN_NONE
        loose = false
        px = 0.0
        py = 0.0
        sg = 1.0
        r0 = 0.0
        r1 = 0.0
        r2 = 0.0
        glintOn = 0.0
        xPos = 0.0
        yPos = 0.0
        rad = 1.0
        sq = 1.0
        rim = 1.0
        kick = 0.0
        ember = 0.0
        ox = 0.0
        oy = 0.0
        oR = 1.0
        quick = 1.0
        linger = 0.0
        lim = 1.0
        ahb = 0
        ahf = 0.5
        aout = true
        turn = 1.0
        return this
    }

    fun copyFrom(src: RingsDisc) {
        src.x.copyInto(x)
        src.t.copyInto(t)
        src.turns.copyInto(turns)
        src.slowPhase.copyInto(slowPhase)
        glintTime = src.glintTime
        glintIndex = src.glintIndex
        hb = src.hb
        hf = src.hf
        outEdge = src.outEdge
        sum = src.sum
        fromSlot = src.fromSlot
        toSlot = src.toSlot
        share = src.share
        phase = src.phase
        life = src.life
        side = src.side
    }

    fun initPhases(basePhase: Double) {
        phase = basePhase
        for (i in SLOW_PERIODS.indices) {
            slowPhase[i] = wrapTau(basePhase * (1 + SLOW_PERIODS[i].toInt() % 3))
        }
        glintTime = 0.0
        glintIndex = 0
    }

    fun aim(scene: RingsSceneId, seed: Int, isLight: Boolean, strength: LookStrength, swap: Boolean = true) {
        RingsScenes.compile(t, scene, isLight, seed, strength)
        RingsScenes.compile(f, RingsSceneId.WHEEL, isLight, seed + 1, strength)
        var rAcc = 0.0
        hb = 0
        hf = 0.5
        for (b in 0 until RingsIdx.BANDS) {
            val p = RingsIdx.B0 + b * RingsIdx.BN
            val g = t[p + RingsIdx.JGAP]
            val w = t[p + RingsIdx.JW]
            if (w > 1e-6 && t[RingsIdx.HOT_AT] >= rAcc + g && t[RingsIdx.HOT_AT] <= rAcc + g + w) {
                hb = b
                hf = (t[RingsIdx.HOT_AT] - rAcc - g) / w
            }
            rAcc += g + w
        }
        if (swap) {
            var same = 0.0
            var turned = 0.0
            for (b in 0 until RingsIdx.BANDS) {
                val p = RingsIdx.B0 + b * RingsIdx.BN
                val m = (t[p + RingsIdx.JFROM] + t[p + RingsIdx.JTO]) * 0.5
                val n = (f[p + RingsIdx.JFROM] + f[p + RingsIdx.JTO]) * 0.5
                same += t[p + RingsIdx.JW] * abs(m - n)
                turned += t[p + RingsIdx.JW] * abs(m - 1.0 + n)
            }
            if (turned < same) {
                for (b in 0 until RingsIdx.BANDS) {
                    val p = RingsIdx.B0 + b * RingsIdx.BN
                    f[p + RingsIdx.JFROM] = 1.0 - f[p + RingsIdx.JFROM]
                    f[p + RingsIdx.JTO] = 1.0 - f[p + RingsIdx.JTO]
                }
            }
        }
        sum = rAcc
        outEdge = t[RingsIdx.START] < 0.0
        val rVal = exp(t[RingsIdx.SIZE])
        val c = cos(t[RingsIdx.ROLL])
        val s = sin(t[RingsIdx.ROLL])
        val ex = cos(t[RingsIdx.DIR]) * rVal
        val ey = sin(t[RingsIdx.DIR]) * t[RingsIdx.SQUASH] * rVal
        radTarget = rVal
        cx = t[RingsIdx.X] - (ex * c - ey * s)
        cy = t[RingsIdx.Y] - (ex * s + ey * c)
    }

    fun start(planId: Int, startX: Double, startY: Double, signDir: Double, seed: Int) {
        on = true
        much = 0.0
        took = false
        q = 0.0
        plan = planId
        px = startX
        py = startY
        sg = signDir
        settled = false
        loose = false
        r0 = hash(seed, 12.98)
        r1 = hash(seed, 78.23)
        r2 = hash(seed, 37.72)
        initPhases((hash(seed, 5.3) + 1.0) * 3.0)
        for (b in 0 until RingsIdx.BANDS) turns[b] = (hash(seed, 9.1 + b) + 1.0) * 0.5
        glintOn = 0.0
        ease = 0.0
        gl = 0.0
    }

    fun take(
        scene: RingsSceneId?,
        seed: Int,
        isLight: Boolean,
        strength: LookStrength,
        planId: Int,
        startX: Double,
        startY: Double,
        signDir: Double,
        ids: Int,
        swap: Boolean = true,
    ) {
        if (side < 0) mirror()
        x.copyInto(a)
        oside = side
        val rVal = exp(a[RingsIdx.SIZE]) * side
        val c = cos(a[RingsIdx.ROLL])
        val s = sin(a[RingsIdx.ROLL])
        val ex = cos(a[RingsIdx.DIR]) * rVal
        val ey = sin(a[RingsIdx.DIR]) * a[RingsIdx.SQUASH] * rVal
        ox = a[RingsIdx.X] - (ex * c - ey * s)
        oy = a[RingsIdx.Y] - (ex * s + ey * c)
        oR = abs(rVal)
        aout = a[RingsIdx.START] < -0.5
        ahb = 0
        ahf = 0.5
        var rAcc = 0.0
        for (b in 0 until RingsIdx.BANDS) {
            val p = RingsIdx.B0 + b * RingsIdx.BN
            val g = a[p + RingsIdx.JGAP]
            val w = a[p + RingsIdx.JW]
            if (w > 0.5 && a[RingsIdx.HOT_AT] >= rAcc + g - 0.5) {
                ahb = b
                ahf = ((a[RingsIdx.HOT_AT] - rAcc - g) / w).coerceIn(0.0, 1.0)
            }
            rAcc += g + w
        }
        if (scene != null) aim(scene, seed, isLight, strength, swap)
        while (a[RingsIdx.DIR] - t[RingsIdx.DIR] > PI) a[RingsIdx.DIR] -= TAU
        while (t[RingsIdx.DIR] - a[RingsIdx.DIR] > PI) a[RingsIdx.DIR] += TAU
        on = true
        took = true
        q = 0.0
        plan = planId
        px = startX
        py = startY
        sg = signDir
        settled = false
        loose = false
        kick = 0.0
        much = 1.0
        r0 = hash(ids, 12.98)
        r1 = hash(ids, 78.23)
        r2 = hash(ids, 37.72)
        bed = 0.0
        cut = 0.0
        wind(signDir, 0.45)
    }

    fun mirror() {
        var rAcc = x[RingsIdx.START]
        for (b in 0 until RingsIdx.BANDS) {
            rAcc += x[RingsIdx.B0 + b * RingsIdx.BN] + x[RingsIdx.B0 + b * RingsIdx.BN + 1]
        }
        x.copyInto(a)
        for (b in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + b * RingsIdx.BN
            val p = RingsIdx.B0 + (RingsIdx.BANDS - 1 - b) * RingsIdx.BN
            for (i in 0 until RingsIdx.BN) x[o + i] = a[p + i]
            x[o + RingsIdx.JGAP] = if (b > 0) a[p + RingsIdx.BN + RingsIdx.JGAP] else 0.0
            x[o + RingsIdx.JSOFT_IN] = a[p + RingsIdx.JSOFT_OUT]
            x[o + RingsIdx.JSOFT_OUT] = a[p + RingsIdx.JSOFT_IN]
            x[o + RingsIdx.JFROM] = a[p + RingsIdx.JTO]
            x[o + RingsIdx.JTO] = a[p + RingsIdx.JFROM]
            x[o + RingsIdx.JASKEW] = -a[p + RingsIdx.JASKEW]
        }
        x[RingsIdx.HOT_AT] = rAcc - a[RingsIdx.START] - a[RingsIdx.HOT_AT]
        x[RingsIdx.START] = -rAcc
        x[RingsIdx.DIR] += PI
        x[RingsIdx.BEFORE] = a[RingsIdx.AFTER]
        x[RingsIdx.AFTER] = a[RingsIdx.BEFORE]
        x[RingsIdx.HOT_BEFORE] = a[RingsIdx.HOT_AFTER]
        x[RingsIdx.HOT_AFTER] = a[RingsIdx.HOT_BEFORE]
        x[RingsIdx.LAMP] = -x[RingsIdx.LAMP]
        x[RingsIdx.TRAIL] = -x[RingsIdx.TRAIL]
        side = 1
    }

    fun wind(signDir: Double, least: Double = 0.45) {
        val d = (a[RingsIdx.DIR] - t[RingsIdx.DIR]) / TAU
        turn = 0.0
        while ((d + turn) * -signDir < least) turn -= signDir
        while ((d + turn) * -signDir > 1.0 + least) turn += signDir
    }

    fun rest() {
        side = 1
        bed = 0.0
        cut = 0.0
        ember = 0.0
        took = false
        t.copyInto(x)
        plan = PLAN_NONE
        settled = true
        much = 1.0
        xPos = cx
        yPos = cy
        rad = radTarget
        sq = t[RingsIdx.SQUASH]
        glintOn = 0.0
        v = 0.0
        ease = 1.0
        if (front >= 0.0) {
            front = -1.0
            fromSlot = toSlot
            share = 1.0
        }
    }

    fun geo(cxVal: Double, cyVal: Double, rSigned: Double, sqVal: Double, rollVal: Double, dirVal: Double) {
        side = if (rSigned < 0.0) -1 else 1
        val c = cos(rollVal)
        val s = sin(rollVal)
        val ex = cos(dirVal) * rSigned
        val ey = sin(dirVal) * sqVal * rSigned
        x[RingsIdx.X] = cxVal + ex * c - ey * s
        x[RingsIdx.Y] = cyVal + ex * s + ey * c
        x[RingsIdx.DIR] = dirVal
        x[RingsIdx.SIZE] = ln(max(1.0, abs(rSigned)))
        x[RingsIdx.SQUASH] = sqVal
        x[RingsIdx.ROLL] = rollVal
        xPos = cxVal
        yPos = cyVal
        rad = abs(rSigned)
        sq = sqVal
    }

    fun hang(ax: Double, ay: Double, th: Double, rSigned: Double, sqVal: Double, rollVal: Double, dirVal: Double) {
        val c = cos(rollVal)
        val s = sin(rollVal)
        val ex = cos(th) * rSigned
        val ey = sin(th) * sqVal * rSigned
        geo(ax - (ex * c - ey * s), ay - (ex * s + ey * c), rSigned, sqVal, rollVal, dirVal)
    }

    fun bands(p: Double, t0: Double, w: Double) {
        for (b in 0 until RingsIdx.BANDS) {
            val e = heavyS(p - t0 - 0.022 * b, w)
            val base = RingsIdx.B0 + b * RingsIdx.BN
            for (i in 0 until RingsIdx.BN) {
                val n = base + i
                x[n] = f[n] + (t[n] - f[n]) * e
            }
        }
    }

    fun open(all: Double, gaps: Double = 1.0, thin: Double = 1.0, e: Double = 1.0): Double {
        val rNow = rad
        val few = thin * (1.0 - sm(90.0, 430.0, rNow))
        var rAcc = 0.0
        for (b in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + b * RingsIdx.BN
            rAcc += x[o] * k[b] + max(0.0, x[o + 1]) * k[b] * gaps
        }
        val fScale = all * mix(1.0, min(1.0, rNow * 0.70 / max(1.0, rAcc * all)), lim)
        rAcc = 0.0
        var at = 0.0
        var was = 0.0
        for (b in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + b * RingsIdx.BN
            var w = x[o] * k[b] * fScale
            var g = x[o + 1] * k[b] * (if (x[o + 1] > 0.0) gaps * fScale else fScale)
            val s = min(1.0, 0.25 + fScale * k[b])
            x[o + RingsIdx.JSOFT_IN] *= s
            x[o + RingsIdx.JSOFT_OUT] *= s
            if (few > 0.0) {
                val n = FILL[b] * rNow * k[b]
                w = mix(w, n, few)
                g = mix(g, ROOM[b] * rNow * k[b], few)
                x[o + RingsIdx.JMUCH] = mix(x[o + RingsIdx.JMUCH], FULLNESS[b], few)
                x[o + RingsIdx.JSOFT_IN] = mix(x[o + RingsIdx.JSOFT_IN], n * 0.42, few)
                x[o + RingsIdx.JSOFT_OUT] = mix(x[o + RingsIdx.JSOFT_OUT], n * 0.34, few)
                x[o + RingsIdx.JASKEW] *= 1.0 - few
            }
            if (b == hb) at = rAcc + g + w * hf
            if (b == ahb) was = rAcc + g + w * ahf
            x[o] = w
            x[o + 1] = g
            rAcc += w + g
        }
        if (cut > 0.0) x[RingsIdx.CARVE] *= 1.0 + 0.9 * cut * sm(90.0, 190.0, rNow) * (1.0 - sm(300.0, 680.0, rNow))
        if (bed > 0.0) {
            for (b in 1 until RingsIdx.BANDS) {
                val o = RingsIdx.B0 + b * RingsIdx.BN
                val p = o - RingsIdx.BN
                val g = x[o + 1]
                if (g > 0.0 && x[p] > 1.0) {
                    val n = min(g, 60.0) * 0.92 * bed
                    x[p] += n
                    x[o + 1] -= n
                    x[p + RingsIdx.JSOFT_OUT] += n * 1.5
                }
            }
        }
        if (e < 1.0) at = mix(was, at, e)
        x[RingsIdx.START] = if (e < 1.0) mix(if (aout) -rAcc else 0.0, if (outEdge) -rAcc else 0.0, e) else if (outEdge) -rAcc else 0.0
        x[RingsIdx.HOT_AT] = at
        rim = rNow * side + x[RingsIdx.START] + rAcc - 1.0
        return rAcc
    }

    fun calm(qVal: Double, late: Double = 0.0) {
        val o = if (took) 1.0 - sm(0.0, 0.09, qVal) else 0.0
        val n = sm(0.26, 0.50, qVal - late)
        val src = if (o > 0.0) a else t
        for (i in RingsIdx.CALM_X..RingsIdx.CALM_FALL) x[i] = src[i]
        x[RingsIdx.FOOT_X] = src[RingsIdx.FOOT_X]
        x[RingsIdx.RAIL_TO] = src[RingsIdx.RAIL_TO]
        x[RingsIdx.CALM] = o * a[RingsIdx.CALM] + n * t[RingsIdx.CALM]
        x[RingsIdx.CLOCK] = o * a[RingsIdx.CLOCK] + (if (took) sm(0.12, 0.25, qVal) else sm(0.50, 0.95, qVal)) * t[RingsIdx.CLOCK]
        x[RingsIdx.FOOT] = o * a[RingsIdx.FOOT] + n * t[RingsIdx.FOOT]
        x[RingsIdx.RAIL] = o * a[RingsIdx.RAIL] + t[RingsIdx.RAIL] * sm(0.12, 0.23, qVal)
        x[RingsIdx.CALM_FALL] = mix(230.0, src[RingsIdx.CALM_FALL], sm(0.45, 1.1, qVal))
        x[RingsIdx.CALM_MOST] = (if (qVal < 0.12 && took) a else t)[RingsIdx.CALM_MOST]
    }

    fun land(e: Double) {
        if (e <= 0.0) return
        val diff = x[RingsIdx.DIR] - t[RingsIdx.DIR]
        x[RingsIdx.DIR] -= TAU * round(diff / TAU)
        val m = x[RingsIdx.CALM_MOST]
        for (i in 0 until RingsIdx.N) x[i] += (t[i] - x[i]) * e
        x[RingsIdx.CALM_MOST] = m
        v *= 1.0 - e
    }

    fun drift(dt: Double) {
        var far = 0.0
        val e = exp(-6.5 * dt)
        for (i in 0 until RingsIdx.N) {
            val y = x[i] - t[i]
            val c = vArr[i] + 6.5 * y
            x[i] = t[i] + (y + c * dt) * e
            vArr[i] = (vArr[i] - 6.5 * c * dt) * e
            val d = (abs(x[i] - t[i]) + abs(vArr[i]) * 0.1) * UNIT[i]
            if (d > far) far = d
        }
        v = 260.0 * (far * 4.0).coerceIn(0.0, 1.0)
        rad = exp(x[RingsIdx.SIZE])
        if (far < 0.002) {
            loose = false
            vArr.fill(0.0)
            rest()
        }
    }

    companion object {
        const val TAU = PI * 2.0
        const val PLAN_NONE = 0
        const val PLAN_LEAVE = 1
        const val PLAN_ROLL = 2
        const val PLAN_FLY = 3
        const val PLAN_FILM = 4
        const val PLAN_BACK = 5
        const val PLAN_LIFT = 6
        const val PLAN_RISE = 7
        const val PLAN_CLOSE = 8
        const val PLAN_HEART = 9
        const val PLAN_PART = 10

        val SLOW_PERIODS = doubleArrayOf(109.0, 203.0, 149.0, 181.0, 167.0, 131.0, 89.0)
        const val GLINT_EVERY = 11.0
        const val GLINT_DUR = 3.4

        private val FILL = doubleArrayOf(0.225, 0.050, 0.085, 0.016, 0.055)
        private val ROOM = doubleArrayOf(0.0, 0.004, 0.014, 0.026, 0.020)
        private val FULLNESS = doubleArrayOf(1.0, 0.80, 0.88, 0.8, 0.5)

        val UNIT = DoubleArray(RingsIdx.N) { 1.0 }.apply {
            val pxFields = intArrayOf(
                RingsIdx.X, RingsIdx.Y, RingsIdx.BEFORE, RingsIdx.AFTER, RingsIdx.LAMP, RingsIdx.LAMP_W,
                RingsIdx.START, RingsIdx.HOT_AT, RingsIdx.HOT_BEFORE, RingsIdx.HOT_AFTER,
                RingsIdx.CALM_X, RingsIdx.CALM_Y, RingsIdx.CALM_W, RingsIdx.CALM_H, RingsIdx.CALM_FALL,
                RingsIdx.TILT_W, RingsIdx.CALM_MOST, RingsIdx.FOOT_X, RingsIdx.TRAIL,
            )
            for (idx in pxFields) this[idx] = 0.03
            for (b in 0 until RingsIdx.BANDS) {
                val base = RingsIdx.B0 + b * RingsIdx.BN
                this[base + RingsIdx.JW] = 0.03
                this[base + RingsIdx.JGAP] = 0.03
                this[base + RingsIdx.JWIN] = 0.03
                this[base + RingsIdx.JSOFT_IN] = 0.03
                this[base + RingsIdx.JSOFT_OUT] = 0.03
                this[base + RingsIdx.JSPEED] = 0.03
                this[base + RingsIdx.JASKEW] = 0.03
            }
        }

        fun hash(seed: Int, n: Double): Double {
            val s = sin(seed * n + n * 3.7) * 43758.5453
            return (s - floor(s)) * 2.0 - 1.0
        }

        fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t
        fun lmix(a: Double, b: Double, t: Double): Double = exp(mix(ln(max(1.0, a)), ln(max(1.0, b)), t))
        fun sm(a: Double, b: Double, x: Double): Double {
            val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
            return t * t * (3.0 - 2.0 * t)
        }

        fun heavyS(t: Double, w: Double): Double = if (t <= 0.0) 0.0 else 1.0 - (1.0 + w * t) * exp(-w * t)
        fun bump(x: Double): Double = sin(PI * x.coerceIn(0.0, 1.0))
        fun turnTo(a: Double, b: Double): Double {
            val d = (b - a) % TAU
            return when {
                d > PI -> d - TAU
                d < -PI -> d + TAU
                else -> d
            }
        }

        fun wrapTau(a: Double): Double {
            val r = a % TAU
            return if (r < 0.0) r + TAU else r
        }
    }
}

internal class RingsState {
    val discs = Array(3) { RingsDisc() }
    var main: RingsDisc = discs[0]
        private set
    var old: RingsDisc = discs[1]
        private set
    var older: RingsDisc = discs[2]
        private set

    var scene: RingsSceneId = RingsSceneId.HOME
        private set
    var seed: Int = 0
        private set
    var since: Double = 99.0
        private set
    var how: Int = HOW_NONE
        private set
    var isLight: Boolean = false
        private set
    var strength: LookStrength = LookStrength.NORMAL
        private set

    /** Smooth column panel visibility (0 = no column, 1 = full column). */
    var pan: Float = 0f
        private set
    var panTarget: Float = 0f
        private set

    private var life = 1.0
    private var visit = 0
    private var ids = 0
    private var isBack = false
    private val lastViewPerScene = IntArray(RingsSceneId.entries.size) { -1 }

    // Kept scratch arrays for flight/zoom trajectories and uniform packing (zero allocation).
    private val cardRect = doubleArrayOf(880.0, 151.0, 235.0, 333.0)
    private val posterRect = doubleArrayOf(176.0, 192.0, 380.0, 570.0)
    private val preRect = doubleArrayOf(1492.0, 140.0, 364.0, 205.0)
    private val fr = DoubleArray(5)
    private val zr = DoubleArray(5)

    // Pre-allocated uniform arrays filled by fillDiscUniforms().
    val uB0 = FloatArray(RingsIdx.BANDS * 4)
    val uB1 = FloatArray(RingsIdx.BANDS * 4)
    val uB2 = FloatArray(RingsIdx.BANDS * 4)
    val uStand = FloatArray(4)
    val uPose = FloatArray(4)
    val uReach = FloatArray(4)
    val uLamp = FloatArray(4)
    val uHot = FloatArray(4)
    val uCalm = FloatArray(4)
    val uCalmBy = FloatArray(4)
    val uGlint = FloatArray(4)
    val uFilm = FloatArray(4)
    val uFine = FloatArray(4)
    val uTurn = FloatArray(4)
    val uCover = FloatArray(2)
    val uCut = FloatArray(2)
    val uRows = FloatArray(3)
    val uView = FloatArray(4)
    val uFoot = FloatArray(4)
    var uLag = 0.9f
        private set
    var useChangeProgram = false
        private set

    val isChanging: Boolean
        get() {
            if (abs(pan - panTarget) > 0.003f) return true
            for (i in 0 until 3) {
                val d = discs[i]
                if (d.on && (d.plan != RingsDisc.PLAN_NONE || d.loose || d.share < 1.0 || d.front >= 0.0 || d.kick > 0.0)) {
                    return true
                }
            }
            return false
        }

    val atRest: Boolean get() = !isChanging

    fun isSlotHeld(slot: Int): Boolean {
        for (i in 0 until 3) {
            val d = discs[i]
            if (d.on && (d.fromSlot == slot || d.toSlot == slot)) return true
        }
        return false
    }

    /** Jumps cleanly to the resting seed-0 pose of [page] (matches RingsStill pixel-for-pixel). */
    fun stand(
        page: LookPage,
        isLight: Boolean,
        strength: LookStrength,
        hasColumn: Boolean,
        slot: Int,
        moving: Boolean = true,
    ) {
        this.isLight = isLight
        this.strength = strength
        scene = RingsScenes.sceneFor(page)
        seed = 0
        since = 99.0
        how = HOW_NONE
        lastViewPerScene[scene.ordinal] = RingsScenes.viewIndex(scene, 0)
        for (i in 0 until 3) discs[i].reset()
        main = discs[0]
        old = discs[1]
        older = discs[2]
        main.aim(scene, 0, isLight, strength, swap = false)
        main.on = true
        main.initPhases((RingsDisc.hash(1, 5.3) + 1.0) * 3.0)
        life = if (moving) 1.0 else 0.0
        main.life = life
        main.rest()
        main.fromSlot = slot
        main.toSlot = slot
        for (b in 0 until RingsIdx.BANDS) {
            main.turns[b] = (RingsDisc.hash(1, 9.1 + b) + 1.0) * 0.5
        }
        pan = if (hasColumn) 1f else 0f
        panTarget = pan
    }

    fun setColumn(hasColumn: Boolean) {
        panTarget = if (hasColumn) 1f else 0f
    }

    /** Picks the next verified variation seed (1..SEEDS), avoiding consecutive identical views on the same screen. */
    private fun nextSeedFor(target: RingsSceneId): Int {
        val views = RingsScenes.viewCount(target)
        val prevView = lastViewPerScene[target.ordinal]
        var candidate = RingsScenes.seedOf(++visit)
        if (views > 1 && RingsScenes.viewIndex(target, candidate) == prevView) {
            candidate = RingsScenes.seedOf(++visit)
        }
        lastViewPerScene[target.ordinal] = RingsScenes.viewIndex(target, candidate)
        return candidate
    }

    /**
     * Starts an interruptible directional page transition from [from] to [to].
     * Never snaps or pops, including rapid consecutive interruptions and film reversals.
     */
    fun go(
        from: LookPage?,
        to: LookPage,
        isLight: Boolean,
        strength: LookStrength,
        hasColumn: Boolean,
        targetSlot: Int,
    ) {
        this.isLight = isLight
        this.strength = strength
        panTarget = if (hasColumn) 1f else 0f

        val prevScreen = from?.screen
        val nextScene = RingsScenes.sceneFor(to)
        val nextHow = when {
            prevScreen == LookScreen.PROFILES && to.screen != LookScreen.PROFILES -> HOW_SPLIT
            to.screen == LookScreen.DETAILS && prevScreen != LookScreen.DETAILS -> HOW_OPEN
            prevScreen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS -> HOW_BACK
            to.screen == LookScreen.PLAYER && prevScreen != LookScreen.PLAYER -> HOW_WATCH
            prevScreen == LookScreen.PLAYER && to.screen != LookScreen.PLAYER -> HOW_LEAVE
            from == null || to.place >= from.place -> HOW_DOWN
            else -> HOW_UP
        }
        val originX = when (nextHow) {
            HOW_OPEN, HOW_BACK -> 997.0
            HOW_WATCH, HOW_LEAVE -> 1674.0
            HOW_SPLIT -> 960.0
            else -> 140.0
        }
        val originY = when (nextHow) {
            HOW_OPEN, HOW_BACK -> 318.0
            HOW_WATCH, HOW_LEAVE -> 242.0
            HOW_SPLIT -> 540.0
            else -> to.originY.toDouble().coerceIn(120.0, 960.0)
        }
        goDirect(nextScene, nextSeedFor(nextScene), nextHow, originX, originY, targetSlot)
    }

    internal fun goDirect(
        nextScene: RingsSceneId,
        nextSeed: Int,
        nextHow: Int,
        originX: Double,
        originY: Double,
        targetSlot: Int,
    ) {
        how = nextHow
        ids++
        since = 0.0
        scene = nextScene
        seed = nextSeed
        isBack = nextHow == HOW_BACK || nextHow == HOW_LEAVE

        val planId = planFor(nextHow)
        val sg = if (nextHow == HOW_UP || isBack) -1.0 else 1.0
        val mainVisible = main.on && main.much > 0.5
        val apart = nextHow == HOW_SPLIT && mainVisible

        // Back while a channel is still opening: the ring around the preview is the one that turns back.
        if (nextHow == HOW_LEAVE && old.on && old.plan == RingsDisc.PLAN_LIFT && main.much < 0.6) {
            val tmp = old
            old = main
            main = tmp
            old.reset()
        }

        if (main.on && main.much > 0.5 && (nextHow == HOW_BACK || nextHow == HOW_LEAVE || apart)) {
            val d = main
            if (apart) {
                val h = older
                older = old
                old = h
                h.reset()
                h.copyFrom(d)
                h.take(null, 0, isLight, strength, RingsDisc.PLAN_HEART, originX, originY, -1.0, ids)
            }
            d.take(nextScene, nextSeed, isLight, strength, planId, originX, originY, sg, ids, swap = nextHow == HOW_BACK)
            if (!apart) d.wind(sg, 0.25)
            applyColorSlotOnTaken(d, targetSlot, isBackWave = nextHow == HOW_BACK)
        } else {
            // Rapid double-tap guard: if main just birthed (< 0.15) while old is still visibly fading, keep old intact.
            if (main.on && main.much <= 0.15 && old.on && old.much > main.much && nextHow != HOW_WATCH) {
                val d = main
                val fallbackSlot = old.toSlot
                d.reset()
                d.aim(nextScene, nextSeed, isLight, strength, swap = nextHow != HOW_OPEN)
                d.start(planId, originX, originY, sg, ids)
                val slot = if (targetSlot >= 0) targetSlot else fallbackSlot
                d.fromSlot = slot
                d.toSlot = slot
            } else {
                val d = older
                older = old
                old = main
                main = d
                if (mainVisible && nextHow == HOW_WATCH) {
                    val h = old
                    val prevOut = h.outEdge
                    h.take(null, 0, isLight, strength, RingsDisc.PLAN_LIFT, originX, originY, 1.0, ids)
                    h.outEdge = prevOut
                } else if (old.on) {
                    old.x.copyInto(old.a)
                    old.plan = RingsDisc.PLAN_LEAVE
                    old.q = 0.0
                    old.loose = false
                    old.settled = false
                    old.quick = if (nextHow == HOW_OPEN) 1.5 else 1.0
                    old.linger = if (nextHow == HOW_DOWN || nextHow == HOW_UP) 0.075 else 0.0
                }
                d.reset()
                d.aim(nextScene, nextSeed, isLight, strength, swap = nextHow != HOW_OPEN)
                d.start(planId, originX, originY, sg, ids)
                val slot = if (targetSlot >= 0) targetSlot else old.toSlot
                d.fromSlot = slot
                d.toSlot = slot
            }
        }
        main.life = life
    }

    /** Smoothly drifts geometry and colors on the same screen when settings (theme/color/second/strength) change. */
    fun changeStyle(isLight: Boolean, strength: LookStrength, slot: Int) {
        this.isLight = isLight
        this.strength = strength
        val d = main
        if (!d.on) return
        d.vArr.fill(0.0)
        d.aim(scene, seed, isLight, strength, swap = false)
        d.plan = RingsDisc.PLAN_NONE
        d.took = false
        d.loose = true
        d.settled = false
        d.ease = 1.0
        d.glintOn = 0.0
        while (d.x[RingsIdx.DIR] - d.t[RingsIdx.DIR] > PI) d.x[RingsIdx.DIR] -= RingsDisc.TAU
        while (d.t[RingsIdx.DIR] - d.x[RingsIdx.DIR] > PI) d.x[RingsIdx.DIR] += RingsDisc.TAU
        applyColorSlot(d, slot, wave = false)
    }

    /** Smoothly transitions the active disc's palette to [slot] (e.g., film hue tint arriving/clearing). */
    fun applyTintSlot(slot: Int, wave: Boolean) {
        if (slot < 0 || !main.on) return
        applyColorSlot(main, slot, wave)
    }

    private fun applyColorSlotOnTaken(d: RingsDisc, slot: Int, isBackWave: Boolean) {
        if (slot < 0 || slot == d.toSlot) return
        d.fromSlot = if (d.share < 0.5 && d.front < 0.0) d.fromSlot else d.toSlot
        d.toSlot = slot
        d.front = if (isBackWave) 0.0 else -1.0
        d.share = if (isBackWave) 1.0 else 0.0
    }

    private fun applyColorSlot(d: RingsDisc, slot: Int, wave: Boolean) {
        if (slot < 0 || slot == d.toSlot) return
        d.fromSlot = if (d.share < 0.5 && d.front < 0.0) d.fromSlot else d.toSlot
        d.toSlot = slot
        if (wave) {
            d.front = 0.0
            d.share = 1.0
            d.ember = 0.0
        } else {
            d.front = -1.0
            d.share = 0.0
            d.ember = 0.0
        }
    }

    /** Advances physics and slow life by [dtSec]. Zero allocations. */
    fun step(dtSec: Float, moving: Boolean) {
        val dt = dtSec.toDouble().coerceIn(0.0, 0.05)
        since += dt

        // Column panel alpha smoothing.
        if (abs(pan - panTarget) > 0.0005f) {
            pan += (panTarget - pan) * (1f - exp((-30.0 * dt)).toFloat())
            if (abs(pan - panTarget) < 0.001f) pan = panTarget
        }

        val targetLife = if (moving) 1.0 else 0.0
        life += (targetLife - life) * (1.0 - exp(-3.0 * dt))
        if (abs(targetLife - life) < 0.002) life = targetLife

        for (idx in 0 until 3) {
            val d = discs[idx]
            if (!d.on) continue
            d.life = life
            if (d.share < 1.0) {
                d.share = min(1.0, d.share + dt * (if (d.plan != RingsDisc.PLAN_NONE) 6.0 else 2.2))
                if (d.share >= 1.0) d.fromSlot = d.toSlot
            }
            // Advance a tint-wave running outside PLAN_BACK.
            if (d.front >= 0.0 && d.plan != RingsDisc.PLAN_BACK) {
                d.front = min(1.0, d.front + dt * 2.2)
                d.ember = 0.45 * RingsDisc.bump(d.front)
                if (d.front >= 1.0) {
                    d.front = -1.0
                    d.fromSlot = d.toSlot
                    d.ember = 0.0
                }
            }
            stepDisc(d, dt)
        }
    }

    private fun stepDisc(d: RingsDisc, dt: Double) {
        d.q += dt
        val lifeDt = dt * d.life
        if (lifeDt > 0.0) {
            for (i in RingsDisc.SLOW_PERIODS.indices) {
                d.slowPhase[i] = RingsDisc.wrapTau(d.slowPhase[i] + lifeDt * RingsDisc.TAU / RingsDisc.SLOW_PERIODS[i])
            }
            d.glintTime += lifeDt
            while (d.glintTime >= RingsDisc.GLINT_EVERY) {
                d.glintTime -= RingsDisc.GLINT_EVERY
                d.glintIndex = (d.glintIndex + 1) and 0xFFFF
            }
        }

        val q = d.q
        if (d.plan != RingsDisc.PLAN_NONE) {
            d.ease = if (d.took) max(1.0 - RingsDisc.sm(0.0, 0.11, q), RingsDisc.sm(0.6, 1.4, q)) else RingsDisc.sm(0.6, 1.4, q)
            d.gl = if (d.took) d.gl * exp(-dt * 30.0) else 0.0
            d.lim = if (d.took) RingsDisc.sm(0.0, 0.14, q) else 1.0
            runPlan(d, q)
            if (d.plan != RingsDisc.PLAN_NONE && d.on) {
                d.land(RingsDisc.sm(0.62, 1.40, q))
            }
        } else {
            if (d.loose) d.drift(dt)
            if (d.gl < 1.0) d.gl = min(1.0, d.gl + dt * 0.5)
        }

        if (d.kick > 0.0) {
            d.v = d.kick
            d.kick *= exp(-3.5 * dt)
            if (d.kick < 1.0) {
                d.kick = 0.0
                d.v = 0.0
            }
        }

        val rSafe = max(60.0, exp(d.x[RingsIdx.SIZE]))
        val invScale = dt / rSafe / RingsDisc.TAU * RingsTextures.REPEAT
        for (b in 0 until RingsIdx.BANDS) {
            val speed = d.x[RingsIdx.B0 + b * RingsIdx.BN + RingsIdx.JSPEED] * d.life + d.v * d.sg * (1.12 - 0.1 * b)
            var tVal = (d.turns[b] - speed * invScale) % 1.0
            if (tVal < 0.0) tVal += 1.0
            d.turns[b] = tVal
        }
    }

    private fun runPlan(d: RingsDisc, q: Double) {
        when (d.plan) {
            RingsDisc.PLAN_LEAVE -> planLeave(d, q)
            RingsDisc.PLAN_ROLL -> planRoll(d, q)
            RingsDisc.PLAN_FLY -> planFly(d, q)
            RingsDisc.PLAN_FILM -> planFilm(d, q)
            RingsDisc.PLAN_BACK -> planBack(d, q)
            RingsDisc.PLAN_LIFT -> planLift(d, q)
            RingsDisc.PLAN_RISE -> planRise(d, q)
            RingsDisc.PLAN_CLOSE -> planClose(d, q)
            RingsDisc.PLAN_HEART -> planHeart(d, q)
            RingsDisc.PLAN_PART -> planPart(d, q)
        }
    }

    private fun planLeave(d: RingsDisc, tSec: Double) {
        val q = tSec * d.quick
        d.a.copyInto(d.x)
        if (d.linger > 0.0) {
            // Soft ember decay so menu-up never leaves an empty screen at 0.08..0.11 s while the new ring launches.
            val e = RingsDisc.sm(0.012, 0.095, q)
            val z = 1.0 - RingsDisc.sm(0.095, 0.25, q)
            for (b in 0 until RingsIdx.BANDS) {
                d.x[RingsIdx.B0 + b * RingsIdx.BN + RingsIdx.JMUCH] *= (1.0 - 0.62 * e) * z
            }
            d.x[RingsIdx.LIT] *= 1.0 - e
            d.x[RingsIdx.HOT] *= 1.0 - e
            d.x[RingsIdx.TRACKS] *= 1.0 - 0.85 * e
            d.x[RingsIdx.BODY] *= 1.0 - 0.40 * e
            d.x[RingsIdx.BITE] = RingsDisc.mix(d.x[RingsIdx.BITE], 1.0, e)
            d.gl = 1.0 - RingsDisc.sm(0.0, 0.04, q)
            d.ease = 1.0
            d.v = 500.0 * e
            if (q > 0.25) d.on = false
            return
        }
        val e = RingsDisc.sm(0.0, 0.15, q)
        for (b in 0 until RingsIdx.BANDS) {
            d.x[RingsIdx.B0 + b * RingsIdx.BN + RingsIdx.JMUCH] *= 1.0 - RingsDisc.sm(0.01 + 0.010 * b, 0.115 + 0.012 * b, q)
        }
        d.x[RingsIdx.BEFORE] *= 1.0 - 0.6 * e
        d.x[RingsIdx.AFTER] *= 1.0 - 0.6 * e
        d.x[RingsIdx.FLOOR] *= 1.0 - e
        d.x[RingsIdx.HOT] *= 1.0 - RingsDisc.sm(0.0, 0.10, q)
        d.x[RingsIdx.TRACKS] *= 1.0 - 0.6 * e
        d.gl = 1.0 - RingsDisc.sm(0.0, 0.08, q)
        d.ease = 1.0
        d.v = 700.0 * e
        if (q > 0.17) d.on = false
    }

    private fun planRoll(d: RingsDisc, q: Double) {
        val b = if (d.r2 > 0.0) 1.0 else -1.0
        toss(
            d = d,
            q = q,
            mid = 500.0 + 60.0 * d.r0,
            goRate = 13.0 + 0.6 * d.r1,
            grow = 15.0 + 0.8 * d.r1,
            stay = 0.17,
            endRate = 10.0,
            flat = if (b > 0.0) 0.80 + 0.08 * d.r1 else 0.60 + 0.08 * d.r1,
            tip = 9.0,
            rollTarget = -d.sg * b * (0.34 + 0.14 * d.r0),
            dip = d.sg * (if (b > 0.0) 10.0 else -130.0) + 25.0 * d.r1,
            turnCount = (if (b > 0.0) 1.42 else 1.16) + 0.2 * d.r1,
            launchDelay = 0.03,
        )
    }

    // Menu up: earlier launch (launchDelay 0.008 vs 0.03), fuller early radius (grow 23.5, mid 460) and gentler early tilt
    // (tip 9.5, flat 0.38) so at t+0.10 s (7.20 s) the ring is already past the column sweeping across the page. Zero extra GPU cost.
    private fun planFly(d: RingsDisc, q: Double) {
        val dip = RingsDisc.mix(
            62.0,
            -180.0 - 60.0 * d.r1,
            RingsDisc.sm(200.0, 480.0, (d.py + max(0.0, d.t[RingsIdx.Y])) * 0.5),
        )
        toss(
            d = d,
            q = q,
            mid = 460.0 + 45.0 * d.r2,
            goRate = 14.2 + 0.5 * d.r1,
            grow = 23.5,
            stay = 0.17,
            endRate = 9.8,
            flat = 0.38 + 0.06 * d.r0,
            tip = 9.5,
            rollTarget = -0.50 - 0.12 * d.r2,
            dip = dip,
            turnCount = 1.1 + 0.2 * d.r2,
            launchDelay = 0.008,
        )
    }

    private fun toss(
        d: RingsDisc,
        q: Double,
        mid: Double,
        goRate: Double,
        grow: Double,
        stay: Double,
        endRate: Double,
        flat: Double,
        tip: Double,
        rollTarget: Double,
        dip: Double,
        turnCount: Double,
        launchDelay: Double,
    ) {
        val r = q - BIRTH
        if (r <= 0.0) {
            d.much = 0.0
            return
        }
        d.much = 1.0
        d.t.copyInto(d.x)
        val p = r - 0.05 * RingsDisc.sm(0.105, 0.25, r) * (1.0 - RingsDisc.sm(0.36, 0.95, r))
        d.bands(p, 0.22, 8.5)
        val m = RingsDisc.heavyS(p - launchDelay, goRate)
        val h = RingsDisc.bump(m)
        val radNow = exp(
            RingsDisc.mix(
                RingsDisc.mix(ln(20.0), ln(mid), RingsDisc.heavyS(p, grow)),
                d.t[RingsIdx.SIZE],
                RingsDisc.heavyS(p - stay, endRate),
            ),
        )
        val e = RingsDisc.heavyS(p - 0.24, 9.0)
        val sq = RingsDisc.mix(
            RingsDisc.mix(0.97, flat, RingsDisc.heavyS(p - 0.03, tip)),
            d.t[RingsIdx.SQUASH],
            RingsDisc.heavyS(p - stay, 8.6),
        )
        val roll = RingsDisc.mix(rollTarget, d.t[RingsIdx.ROLL], RingsDisc.heavyS(p - 0.09, 8.6)) * RingsDisc.heavyS(p, 24.0)
        val th = PI + RingsDisc.turnTo(PI, d.t[RingsIdx.DIR]) * RingsDisc.heavyS(p - 0.04, 10.0)
        val a0 = RingsDisc.turnTo(d.t[RingsIdx.DIR] - d.sg * RingsDisc.TAU * (0.8 + turnCount), PI) * (1.0 - RingsDisc.heavyS(p, 24.0))
        d.cut = 1.0 - e
        val spinFactor = min(1.0, 520.0 / radNow)
        d.hang(
            RingsDisc.mix(d.px, d.t[RingsIdx.X], m),
            RingsDisc.mix(d.py, d.t[RingsIdx.Y], RingsDisc.heavyS(p - launchDelay * 0.7, goRate * 0.95)) + h * dip,
            th,
            radNow,
            sq,
            roll,
            d.t[RingsIdx.DIR] - d.sg * RingsDisc.TAU * spinFactor * (0.80 * (1.0 - draws(p)) + turnCount * (1.0 - RingsDisc.heavyS(p, 11.5))) + a0,
        )
        throwOut(d, p, 0.46, 0.045, 13.0)
        d.open(1.0, 1.0 + 0.35 * h)
        dress(d, p, e, near = 0.17, seen = 1.0, round = 0.46)
        d.calm(q)
        d.v = 2500.0 * exp(-3.5 * p) * RingsDisc.sm(0.0, 0.05, p)
        if (q > 1.45) d.rest()
    }

    private fun planFilm(d: RingsDisc, q: Double) {
        val p = q - 0.015
        if (p <= 0.0) {
            d.much = 0.0
            return
        }
        d.much = 1.0
        d.t.copyInto(d.x)
        val f = evalFlight(q)
        val g = RingsDisc.heavyS(p, 12.5 + d.r0)
        val m = RingsDisc.heavyS(p - 0.12, 9.8)
        val e = RingsDisc.heavyS(p - 0.10, 9.5)
        val fx = f[0] + f[2] * 0.5
        val fy = f[1] + f[3] * 0.5
        val far = RingsDisc.bump(RingsDisc.heavyS(p - 0.02, 5.4))
        val radNow = exp(RingsDisc.mix(ln(168.0), d.t[RingsIdx.SIZE], g) + 0.12 * RingsDisc.bump(RingsDisc.heavyS(p, 7.5)))
        val outOff = 150.0 * far
        d.geo(
            RingsDisc.mix(fx, d.cx, m),
            RingsDisc.mix(fy, d.cy, m),
            radNow,
            RingsDisc.mix(0.62, d.t[RingsIdx.SQUASH], RingsDisc.heavyS(p, 10.0)),
            d.t[RingsIdx.ROLL] - d.sg * (0.75 + 0.25 * d.r1) * (1.0 - RingsDisc.heavyS(p, 8.0)),
            d.t[RingsIdx.DIR] - d.sg * RingsDisc.TAU * (0.88 + 0.2 * d.r2) * (1.0 - RingsDisc.heavyS(p, 10.5)),
        )
        throwOut(d, p, 0.18, 0.06, 10.0)
        d.bed = 0.6 * (1.0 - e)
        d.x[RingsIdx.B0 + 3 * RingsIdx.BN + RingsIdx.JGAP] += outOff * 0.42
        d.x[RingsIdx.B0 + 4 * RingsIdx.BN + RingsIdx.JGAP] += outOff * 0.58
        d.open(1.0, 1.0 + 0.6 * (1.0 - e), thin = 0.5)
        d.x[RingsIdx.START] += outOff
        dress(d, p + 0.10, e)
        d.glintOn *= 0.7
        d.calm(q)
        d.x[RingsIdx.CALM] = d.t[RingsIdx.CALM] * RingsDisc.sm(0.13, 0.27, q)
        d.v = 2900.0 * exp(-3.3 * p) * RingsDisc.sm(0.0, 0.05, p)
        if (q > 1.45) d.rest()
    }

    private fun planBack(d: RingsDisc, q: Double) {
        hold(
            d = d,
            q = q,
            z = evalFlight(q),
            wait = 0.0,
            close = 17.5,
            at = 0.105,
            goRate = 15.0,
            late = 0.01,
            dim = 15.0,
            slit = 26.0,
            arc = 0.17,
            sqTarget = 0.62 + 0.08 * d.r0,
            wide = 1.10,
            rollTarget = 0.42 * (if (d.r1 > 0.0) 1.0 else -1.0) + 0.1 * d.r2,
            dx = 0.0,
            dy = -50.0 - 40.0 * d.r1,
            round = 0.55,
            spinRate = 19.0,
        )
        val z = RingsDisc.sm(0.07, 0.16, q) * (1.0 - RingsDisc.sm(0.40, 0.70, q))
        d.x[RingsIdx.RAIL] = max(d.x[RingsIdx.RAIL], 0.92 * z)
        if (z > 0.0) d.x[RingsIdx.RAIL_TO] = max(d.x[RingsIdx.RAIL_TO], RingsDisc.mix(150.0, 596.0, z))
        if (d.fromSlot != d.toSlot) {
            d.front = if (q > 0.0) RingsDisc.sm(-0.012, 0.235, q + 0.012 * RingsDisc.sm(0.0, 0.05, q)) else 0.0
            d.ember = 0.74 * RingsDisc.sm(0.0, 0.078, q) * (1.0 - RingsDisc.sm(0.24, 0.40, q))
        }
        if (q > 1.45) d.rest()
    }

    private fun planLift(d: RingsDisc, q: Double) {
        val z = evalZoom(q)
        val p = ((z[2] - preRect[2]) / (1920.0 - preRect[2])).coerceIn(0.0, 1.0)
        val lowY = preRect[1] + preRect[3] + (744.0 - preRect[1] - preRect[3]) * (1.0 - (1.0 - p).pow(1.4))
        val hh = (lowY - z[1]) * 0.5
        val u = RingsDisc.heavyS(q - 0.004, 38.0)
        val f = RingsDisc.sm(0.0, 0.09, q)
        val r1 = z[2] * RingsDisc.mix(0.74, 0.585, p) * (1.0 + 0.02 * d.r0)
        val n = RingsDisc.sm(0.10, 0.26, q)
        d.a.copyInto(d.x)
        val from = d.a[RingsIdx.DIR] + (if (d.a[RingsIdx.DIR] < LEFT + 1.0) RingsDisc.TAU else 0.0)
        val rNow = RingsDisc.lmix(d.oR, r1, u)
        d.geo(
            RingsDisc.mix(d.ox, z[0] + z[2] * 0.5, u),
            RingsDisc.mix(d.oy, z[1] + hh, u),
            rNow,
            RingsDisc.mix(d.a[RingsIdx.SQUASH], (hh + RingsDisc.mix(74.0, 92.0, p)) / max(1.0, r1), u),
            RingsDisc.mix(d.a[RingsIdx.ROLL], -0.03 + 0.05 * d.r1, u),
            RingsDisc.mix(from, LEFT - RUN * RingsDisc.sm(0.04, 0.26, q), RingsDisc.heavyS(q - 0.004, 30.0)),
        )
        d.k.fill(1.0)
        d.cut = f
        d.open(1.0, 1.0, thin = 0.0, e = 0.0)
        val circ = RingsDisc.TAU * rNow
        d.x[RingsIdx.BEFORE] = RingsDisc.lmix(d.a[RingsIdx.BEFORE], circ * 0.34, f)
        d.x[RingsIdx.AFTER] = RingsDisc.lmix(d.a[RingsIdx.AFTER], circ * RingsDisc.mix(0.40, 0.20, n), f)
        d.x[RingsIdx.FLOOR] = RingsDisc.mix(d.a[RingsIdx.FLOOR], 0.42 * (1.0 - n), f)
        d.x[RingsIdx.TRAIL] = RingsDisc.mix(d.a[RingsIdx.TRAIL], 40.0, f)
        d.x[RingsIdx.LAMP] *= 1.0 - f
        d.x[RingsIdx.LAMP_W] = RingsDisc.lmix(d.a[RingsIdx.LAMP_W], circ * 0.13, f)
        d.x[RingsIdx.HOT] = RingsDisc.mix(d.a[RingsIdx.HOT], 1.5, f)
        d.x[RingsIdx.HOT_BEFORE] = RingsDisc.lmix(d.a[RingsIdx.HOT_BEFORE], circ * 0.12, f)
        d.x[RingsIdx.HOT_AFTER] = RingsDisc.lmix(d.a[RingsIdx.HOT_AFTER], circ * 0.16, f)
        d.x[RingsIdx.TRACKS] *= 1.0 + 0.4 * f
        val o = 1.0 - RingsDisc.sm(0.0, 0.034, q)
        d.x[RingsIdx.CALM] *= o
        d.x[RingsIdx.FOOT] *= o
        d.x[RingsIdx.CLOCK] *= o
        d.x[RingsIdx.RAIL] *= 1.0 - RingsDisc.sm(0.03, 0.10, q)
        d.much = 1.0 - RingsDisc.sm(0.175, 0.257, q)
        d.ease = 1.0 - f
        d.gl = 1.0 - f
        d.v = 2300.0 * RingsDisc.sm(0.0, 0.05, q) * exp(-3.2 * q)
        if (q > 0.28) d.on = false
    }

    private fun planRise(d: RingsDisc, q: Double) {
        val p = q - 0.105
        if (p <= 0.0) {
            d.much = 0.0
            return
        }
        d.much = RingsDisc.sm(0.0, 0.07, p)
        d.t.copyInto(d.x)
        val m = RingsDisc.heavyS(p, 11.0)
        d.geo(d.cx, d.cy, d.radTarget, d.t[RingsIdx.SQUASH], d.t[RingsIdx.ROLL], d.t[RingsIdx.DIR] + (1.0 - m) * min(1.5, 860.0 / d.radTarget))
        d.k.fill(1.0)
        d.open(1.0, 1.0 + 0.3 * (1.0 - m), thin = 0.0)
        d.x[RingsIdx.HOT] = RingsDisc.mix(1.5, d.t[RingsIdx.HOT], m)
        d.calm(q)
        d.v = 1900.0 * exp(-3.4 * p) * RingsDisc.sm(0.0, 0.05, p)
        if (q > 1.45) d.rest()
    }

    private fun planClose(d: RingsDisc, q: Double) {
        hold(
            d = d,
            q = q,
            z = evalZoom(q),
            wait = 0.030,
            close = 30.0,
            at = 0.17,
            goRate = 12.5,
            late = 0.0,
            dim = 12.0,
            slit = 16.0,
            arc = 0.22,
            sqTarget = 0.66,
            wide = RingsDisc.mix(0.84, 1.12, RingsDisc.heavyS(q - 0.02, 15.0)),
            rollTarget = 0.10 - 0.14 * d.r1,
            dx = 50.0 + 30.0 * d.r0,
            dy = 20.0,
            round = 0.55,
            spinRate = 15.0,
        )
        d.x[RingsIdx.CALM] *= RingsDisc.mix(0.45, 1.0, RingsDisc.sm(0.34, 0.52, q))
        if (q > 1.45) d.rest()
    }

    private fun planHeart(d: RingsDisc, q: Double) {
        val m = RingsDisc.heavyS(q, 13.0)
        val rNow = exp(RingsDisc.mix(d.a[RingsIdx.SIZE], ln(150.0), m))
        d.a.copyInto(d.x)
        d.geo(
            RingsDisc.mix(d.ox, d.px, m),
            RingsDisc.mix(d.oy, d.py, m),
            rNow,
            RingsDisc.mix(d.a[RingsIdx.SQUASH], 1.0, m),
            d.a[RingsIdx.ROLL] * (1.0 - m),
            d.a[RingsIdx.DIR] - RingsDisc.TAU * 0.7 * m,
        )
        val circ = RingsDisc.TAU * rNow
        val f = RingsDisc.sm(0.0, 0.12, q)
        d.x[RingsIdx.BEFORE] = RingsDisc.lmix(d.a[RingsIdx.BEFORE], circ * 0.5, f)
        d.x[RingsIdx.AFTER] = RingsDisc.lmix(d.a[RingsIdx.AFTER], circ * 0.5, f)
        d.x[RingsIdx.FLOOR] = RingsDisc.mix(d.a[RingsIdx.FLOOR], 0.8, f)
        d.x[RingsIdx.HOT_BEFORE] = RingsDisc.lmix(d.a[RingsIdx.HOT_BEFORE], circ * 0.3, f)
        d.x[RingsIdx.HOT_AFTER] = RingsDisc.lmix(d.a[RingsIdx.HOT_AFTER], circ * 0.3, f)
        d.x[RingsIdx.LAMP_W] = RingsDisc.lmix(d.a[RingsIdx.LAMP_W], circ * 0.2, f)
        d.k.fill(1.0)
        d.open(1.0, 1.0, thin = 0.0, e = 0.0)
        for (b in 0 until RingsIdx.BANDS) {
            d.x[RingsIdx.B0 + b * RingsIdx.BN + RingsIdx.JMUCH] *= if (b < 2) 1.0 - RingsDisc.sm(0.16, 0.30, q) else 0.0
        }
        d.x[RingsIdx.HOT] *= 1.0 - RingsDisc.sm(0.12, 0.26, q)
        d.v = 1600.0 * RingsDisc.sm(0.0, 0.08, q)
        if (q > 0.31) d.on = false
    }

    private fun planPart(d: RingsDisc, q: Double) {
        val m = RingsDisc.heavyS(q - 0.01, 9.6)
        val e = RingsDisc.heavyS(q - 0.10, 9.6)
        for (i in 0 until RingsIdx.N) d.x[i] = RingsDisc.mix(d.a[i], d.t[i], e)
        val h = RingsDisc.bump(m)
        d.geo(
            RingsDisc.mix(d.ox, d.cx, m) + h * 140.0,
            RingsDisc.mix(d.oy, d.cy, m) - h * 60.0,
            exp(RingsDisc.mix(d.a[RingsIdx.SIZE], d.t[RingsIdx.SIZE], m) + 0.22 * h),
            RingsDisc.mix(d.a[RingsIdx.SQUASH], d.t[RingsIdx.SQUASH], m),
            RingsDisc.mix(d.a[RingsIdx.ROLL], d.t[RingsIdx.ROLL], m) - 0.22 * h,
            RingsDisc.mix(d.a[RingsIdx.DIR], d.t[RingsIdx.DIR], m),
        )
        for (b in 0 until RingsIdx.BANDS) {
            val w = if (b < 2) RingsDisc.heavyS(q - 0.15 - 0.03 * b, 10.0) else 1.0
            d.k[b] = 1.0
            d.x[RingsIdx.B0 + b * RingsIdx.BN + RingsIdx.JMUCH] *= w
        }
        d.x[RingsIdx.HOT] *= RingsDisc.heavyS(q - 0.17, 10.0)
        d.open(1.0, 1.0 + 0.6 * h, thin = 0.0, e = e)
        d.calm(q)
        d.v = 1500.0 * RingsDisc.sm(0.0, 0.06, q) * exp(-3.0 * q)
        if (q > 1.45) d.rest()
    }

    private fun hold(
        d: RingsDisc,
        q: Double,
        z: DoubleArray,
        wait: Double,
        close: Double,
        at: Double,
        goRate: Double,
        late: Double,
        dim: Double,
        slit: Double,
        arc: Double,
        sqTarget: Double,
        wide: Double,
        rollTarget: Double,
        dx: Double,
        dy: Double,
        round: Double,
        spinRate: Double,
    ) {
        val u = RingsDisc.heavyS(q - wait, close)
        val r = RingsDisc.heavyS(q - at, goRate)
        val e = RingsDisc.heavyS(q - at - late, dim)
        val f = RingsDisc.sm(0.0, 0.13, q)
        val n = f * (1.0 - e)
        for (i in 0 until RingsIdx.N) d.x[i] = RingsDisc.mix(d.a[i], d.t[i], e)
        val r1 = 0.5 * hypot(z[2], z[3] / sqTarget) * wide
        val ra = RingsDisc.lmix(d.oR, r1, u)
        val sa = RingsDisc.mix(d.a[RingsIdx.SQUASH], sqTarget, u)
        val rollA = RingsDisc.mix(d.a[RingsIdx.ROLL], rollTarget, u)
        val th = d.t[RingsIdx.DIR]
        val c = cos(rollA)
        val vSin = sin(rollA)
        val ex = cos(th) * ra
        val ey = sin(th) * sa * ra
        val h = RingsDisc.bump(r)
        val radNow = RingsDisc.lmix(ra, d.radTarget, r)
        val ax = RingsDisc.mix(d.ox, z[0] + z[2] * 0.5, u) + ex * c - ey * vSin
        val ay = RingsDisc.mix(d.oy, z[1] + z[3] * 0.5, u) + ex * vSin + ey * c
        d.hang(
            RingsDisc.mix(ax, d.t[RingsIdx.X], r) + h * dx,
            RingsDisc.mix(ay, d.t[RingsIdx.Y], r) + h * dy,
            th,
            radNow,
            RingsDisc.mix(sa, d.t[RingsIdx.SQUASH], r),
            RingsDisc.mix(rollA, d.t[RingsIdx.ROLL], r),
            d.t[RingsIdx.DIR] + (d.a[RingsIdx.DIR] - d.t[RingsIdx.DIR] + d.turn * RingsDisc.TAU) * (1.0 - RingsDisc.heavyS(q - 0.025, spinRate)),
        )
        d.k.fill(1.0)
        d.cut = n
        d.open(1.0, 1.0 + 0.3 * h, thin = 0.0, e = e)
        val circ = RingsDisc.TAU * abs(radNow)
        val w = RingsDisc.heavyS(q - at + 0.03, slit)
        val reach = circ * RingsDisc.mix(0.5, arc, w)
        d.x[RingsIdx.BEFORE] = RingsDisc.lmix(RingsDisc.lmix(d.a[RingsIdx.BEFORE], reach, f), d.t[RingsIdx.BEFORE], e)
        d.x[RingsIdx.AFTER] = RingsDisc.lmix(RingsDisc.lmix(d.a[RingsIdx.AFTER], reach, f), d.t[RingsIdx.AFTER], e)
        d.x[RingsIdx.FLOOR] = RingsDisc.mix(RingsDisc.mix(d.a[RingsIdx.FLOOR], round, f) * (1.0 - w), d.t[RingsIdx.FLOOR], e)
        d.x[RingsIdx.LIT] *= RingsDisc.mix(1.0, 0.72, n)
        d.x[RingsIdx.LAMP_W] = RingsDisc.lmix(RingsDisc.lmix(d.a[RingsIdx.LAMP_W], circ * 0.17, f), d.t[RingsIdx.LAMP_W], e)
        d.x[RingsIdx.LAMP] = RingsDisc.mix(d.a[RingsIdx.LAMP] * (1.0 - f), d.t[RingsIdx.LAMP], e)
        d.x[RingsIdx.HOT_BEFORE] = RingsDisc.lmix(RingsDisc.lmix(d.a[RingsIdx.HOT_BEFORE], circ * 0.18, f), d.t[RingsIdx.HOT_BEFORE], e)
        d.x[RingsIdx.HOT_AFTER] = RingsDisc.lmix(RingsDisc.lmix(d.a[RingsIdx.HOT_AFTER], circ * 0.22, f), d.t[RingsIdx.HOT_AFTER], e)
        d.x[RingsIdx.TRACKS] *= RingsDisc.mix(1.0, 1.5, n)
        d.x[RingsIdx.TRAIL] = RingsDisc.mix(d.a[RingsIdx.TRAIL], d.t[RingsIdx.TRAIL], e) - d.sg * min(80.0, radNow * 0.13) * n
        d.calm(q)
        d.v = 2700.0 * RingsDisc.sm(0.0, 0.07, q) * exp(-3.0 * q)
    }

    private fun dress(d: RingsDisc, p: Double, e: Double, near: Double = 0.17, seen: Double = 1.0, round: Double = 0.80) {
        val circ = RingsDisc.TAU * d.rad
        val big = RingsDisc.sm(230.0, 560.0, d.rad)
        val tail = circ * RingsDisc.mix(RingsDisc.mix(0.08 + 0.56 * draws(p), 0.46, RingsDisc.sm(0.12, 0.28, p)), 0.34, big)
        val head = circ * RingsDisc.mix(RingsDisc.mix(0.004, 0.40, RingsDisc.sm(0.09, 0.24, p)), 0.30, big)
        val aReach = if (d.sg > 0.0) tail else head
        val zReach = if (d.sg > 0.0) head else tail
        val w = RingsDisc.heavyS(p - near, 13.0)
        d.x[RingsIdx.BEFORE] = RingsDisc.lmix(aReach, d.t[RingsIdx.BEFORE], w)
        d.x[RingsIdx.AFTER] = RingsDisc.lmix(zReach, d.t[RingsIdx.AFTER], w)
        d.x[RingsIdx.FLOOR] = RingsDisc.mix(round * RingsDisc.sm(0.10, 0.22, p) * RingsDisc.mix(1.0, 0.42, big), d.t[RingsIdx.FLOOR], w)
        d.x[RingsIdx.LIT] *= RingsDisc.mix(0.60, 1.0, e)
        val ask = (1.0 - e) * (if (d.cut > 0.0) min(5.4, d.rad * 0.045) + 20.6 * RingsDisc.sm(260.0, 640.0, d.rad) else min(26.0, d.rad * 0.045))
        d.x[RingsIdx.B0 + RingsIdx.JASKEW] += ask * 0.6
        d.x[RingsIdx.B0 + RingsIdx.BN + RingsIdx.JASKEW] -= ask
        d.x[RingsIdx.B0 + 2 * RingsIdx.BN + RingsIdx.JASKEW] += ask * 0.9
        d.x[RingsIdx.B0 + 3 * RingsIdx.BN + RingsIdx.JASKEW] -= ask * 1.4
        d.x[RingsIdx.B0 + 4 * RingsIdx.BN + RingsIdx.JASKEW] += ask * 1.6
        d.x[RingsIdx.HOT_BEFORE] = RingsDisc.lmix(aReach * 0.34, d.t[RingsIdx.HOT_BEFORE], e)
        d.x[RingsIdx.HOT_AFTER] = RingsDisc.lmix(zReach * 0.42, d.t[RingsIdx.HOT_AFTER], e)
        d.x[RingsIdx.HOT] = RingsDisc.mix(1.25 + 0.5 * (1.0 - RingsDisc.sm(0.09, 0.24, p)), d.t[RingsIdx.HOT], e) * seen
        d.x[RingsIdx.HOT_W] = RingsDisc.mix(1.9 + 1.9 * RingsDisc.sm(90.0, 560.0, d.rad) + 0.8 * (1.0 - RingsDisc.sm(0.09, 0.24, p)), d.t[RingsIdx.HOT_W], e)
        d.x[RingsIdx.LAMP_W] = RingsDisc.lmix(max(40.0, circ * 0.17), d.t[RingsIdx.LAMP_W], e)
        d.x[RingsIdx.LAMP] = d.t[RingsIdx.LAMP] * e
        d.x[RingsIdx.TRACKS] = d.t[RingsIdx.TRACKS] * RingsDisc.mix(1.6, 1.0, e)
        d.x[RingsIdx.TRAIL] = d.t[RingsIdx.TRAIL] - d.sg * min(80.0, d.rad * 0.13) * RingsDisc.sm(0.06, 0.2, p) * (1.0 - RingsDisc.heavyS(p - 0.16, 6.5))
        for (b in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + b * RingsIdx.BN
            d.x[o + RingsIdx.JMUCH] *= RingsDisc.sm(0.010 * b, 0.03 + 0.02 * b, p) * seen
        }
        d.glintOn = 1.1 * RingsDisc.sm(0.0, 0.03, p) * (if (d.cut > 0.0) 1.0 - RingsDisc.sm(0.09, 0.20, p) else 1.0 - RingsDisc.sm(0.24, 0.46, p))
        d.glintR = d.rim
        d.glintAlong = 0.0
        d.glintBack = d.sg
        d.glintLong = max(30.0, circ * RingsDisc.mix(0.10, 0.30, RingsDisc.sm(0.0, 0.1, p)))
    }

    private fun throwOut(d: RingsDisc, p: Double, first: Double, lag: Double, w: Double) {
        for (b in 0 until RingsIdx.BANDS) {
            d.k[b] = RingsDisc.mix(first, 1.0, RingsDisc.heavyS(p - lag * (RingsIdx.BANDS - 1 - b) * 0.5, w))
        }
    }

    private fun draws(p: Double): Double = sin(PI * 0.5 * (p / 0.095).coerceIn(0.0, 1.0))

    private fun evalFlight(q: Double): DoubleArray {
        val w = if (isBack) 24.0 else 19.5
        val t = max(0.0, q - (if (isBack) 0.030 else 0.012))
        var k = 1.0 - exp(-w * t) * (1.0 + w * t)
        val g = 1.0 - RingsDisc.sm(0.62, 1.0, q)
        k = RingsDisc.mix(1.0, k, g)
        val lift = sin(PI * k) * g * 34.0 * (if (isBack) 1.0 else -1.0)
        val u = if (isBack) 1.0 - k else k
        for (i in 0 until 4) fr[i] = RingsDisc.mix(cardRect[i], posterRect[i], u)
        fr[1] += lift
        fr[4] = u
        return fr
    }

    private fun evalZoom(q: Double): DoubleArray {
        val p = if (isBack) {
            val w = 22.5
            val t = max(0.0, q - 0.022)
            val v = exp(-w * t) * (1.0 + w * t) * (1.0 - RingsDisc.sm(0.5, 0.85, q))
            if (v < 2e-5) 0.0 else v
        } else {
            val x = 34.0 * max(0.0, q - 0.040)
            RingsDisc.mix(1.0 - exp(-x) * (1.0 + x + x * x * 0.5), 1.0, RingsDisc.sm(0.17, 0.32, q))
        }
        for (i in 0 until 4) {
            val goal = when (i) {
                0, 1 -> 0.0
                2 -> 1920.0
                else -> 1080.0
            }
            zr[i] = RingsDisc.mix(preRect[i], goal, p)
        }
        zr[4] = p
        return zr
    }

    /**
     * Fills the pre-allocated GLSL uniform arrays for disc [d]. Zero allocations.
     * [dev] = 1920 / targetWidth (1.0 at 1080p, 2.0 at 540p).
     */
    fun fillDiscUniforms(d: RingsDisc, dev: Float, cover: Float, isRtl: Boolean) {
        val x = d.x
        val lifeEase = d.life * d.ease
        val sVal = if (d.side < 0) -1.0 else 1.0
        val rSigned = sVal * exp(x[RingsIdx.SIZE])
        val floorVal = x[RingsIdx.FLOOR]

        val ends = sin(d.slowPhase[0]) * lifeEase
        val breath = sin(d.slowPhase[1]) * lifeEase
        val breath2 = sin(d.slowPhase[2]) * lifeEase
        val wander = 0.13 * sin(d.slowPhase[3]) * lifeEase
        val hotBreath = sin(d.slowPhase[4]) * lifeEase
        val lampBreath = sin(d.slowPhase[5]) * lifeEase
        val hotReachBreath = sin(d.slowPhase[6]) * lifeEase

        val before = max(1.0, x[RingsIdx.BEFORE] * (1.0 - 0.24 * max(0.0, ends)))
        val after = max(1.0, x[RingsIdx.AFTER] * (1.0 - 0.24 * max(0.0, -ends)))
        var rAcc = rSigned + x[RingsIdx.START]
        val lead = x[RingsIdx.CALM_MOST].toInt().coerceIn(0, RingsIdx.BANDS - 1)
        var hotIn = 0.0
        val inside = rAcc

        for (b in 0 until RingsIdx.BANDS) {
            val o = b * 4
            val p = RingsIdx.B0 + b * RingsIdx.BN
            val wide = x[p] > 0.5 && x[p + RingsIdx.JMUCH] > 0.004
            var g = x[p + RingsIdx.JGAP]
            var w = max(0.0, x[p])
            if (b > 0 && w > 14.0 && x[p - RingsIdx.BN] > 14.0) {
                val q = if (b == 2) breath else -breath2 * 0.7
                val m = min(26.0, w * 0.22) * (0.5 + 0.5 * q)
                g += m
                w -= m
            }
            rAcc += g
            if (b == lead) hotIn = w * 0.20 * hotBreath
            uB0[o] = (sVal * max(1.0, sVal * rAcc)).toFloat()
            uB0[o + 1] = if (wide) w.toFloat() else 0f
            uB0[o + 2] = x[p + RingsIdx.JWIN].toFloat()
            uB0[o + 3] = d.turns[b].toFloat()
            rAcc += w

            uB1[o] = x[p + RingsIdx.JMUCH].toFloat()
            uB1[o + 1] = (1.0 / max(1.2, x[p + RingsIdx.JSOFT_IN])).toFloat()
            uB1[o + 2] = (1.0 / max(1.2, x[p + RingsIdx.JSOFT_OUT])).toFloat()
            uB1[o + 3] = x[p + RingsIdx.JASKEW].toFloat()

            val c = if (b == lead) wander * 0.35 else wander
            val run = abs((x[p + RingsIdx.JSPEED] * d.life + d.v * (1.12 - 0.1 * b)) / 60.0 / rSigned / RingsDisc.TAU * RingsTextures.REPEAT * RingsTextures.DISC_H)
            uB2[o] = (x[p + RingsIdx.JFROM] + c).coerceIn(0.0, 1.0).toFloat()
            uB2[o + 1] = (x[p + RingsIdx.JTO] + c).coerceIn(0.0, 1.0).toFloat()
            uB2[o + 2] = (0.6 * RingsDisc.sm(9.0, 30.0, run)).toFloat()
            uB2[o + 3] = (d.turns[b] * RingsDisc.TAU / RingsTextures.REPEAT * -4.0 + b).toFloat()
        }

        val far = abs(x[RingsIdx.TRAIL]) * 3.0
        val zAng = sVal * min(PI, (after * 1.12 + far) * sVal / rSigned)
        val aAng = if (floorVal > 0.004) RingsDisc.TAU - zAng else sVal * min(RingsDisc.TAU - sVal * zAng, (before * 1.12 + far) * sVal / rSigned)
        val mixed = d.fromSlot != d.toSlot && (d.front >= 0.0 || d.share < 1.0)
        useChangeProgram = mixed

        uStand[0] = x[RingsIdx.X].toFloat()
        uStand[1] = x[RingsIdx.Y].toFloat()
        uStand[2] = rSigned.toFloat()
        uStand[3] = x[RingsIdx.SQUASH].toFloat()

        uPose[0] = cos(x[RingsIdx.ROLL]).toFloat()
        uPose[1] = sin(x[RingsIdx.ROLL]).toFloat()
        uPose[2] = x[RingsIdx.DIR].toFloat()
        uPose[3] = (x[RingsIdx.DIR] - aAng).toFloat()

        uReach[0] = (1.0 / before).toFloat()
        uReach[1] = (1.0 / after).toFloat()
        uReach[2] = floorVal.toFloat()
        uReach[3] = (aAng + zAng).toFloat()

        uLamp[0] = (x[RingsIdx.LAMP] + 0.46 * x[RingsIdx.LAMP_W] * lampBreath).toFloat()
        uLamp[1] = (1.0 / max(1.0, x[RingsIdx.LAMP_W])).toFloat()
        uLamp[2] = (inside + x[RingsIdx.HOT_AT] + hotIn).toFloat()
        uLamp[3] = x[RingsIdx.HOT_W].toFloat()

        val hbInv = 1.0 / max(1.0, x[RingsIdx.HOT_BEFORE] * (1.0 + 0.22 * hotReachBreath))
        val haInv = 1.0 / max(1.0, x[RingsIdx.HOT_AFTER] * (1.0 - 0.22 * hotReachBreath))
        uHot[0] = x[RingsIdx.HOT].toFloat()
        uHot[1] = hbInv.toFloat()
        uHot[2] = haInv.toFloat()
        uHot[3] = x[RingsIdx.TRACKS].toFloat()

        uCalm[0] = x[RingsIdx.CALM_X].toFloat()
        uCalm[1] = x[RingsIdx.CALM_Y].toFloat()
        uCalm[2] = x[RingsIdx.CALM_W].toFloat()
        uCalm[3] = x[RingsIdx.CALM_H].toFloat()

        uCalmBy[0] = x[RingsIdx.CALM].toFloat()
        uCalmBy[1] = max(1.0, x[RingsIdx.CALM_FALL]).toFloat()
        uCalmBy[2] = dev
        uCalmBy[3] = max(1.0, x[RingsIdx.RAIL_TO]).toFloat()

        if (d.glintOn > 0.004) {
            uGlint[0] = d.glintR.toFloat()
            uGlint[1] = d.glintAlong.toFloat()
            uGlint[2] = (d.glintBack / max(1.0, d.glintLong)).toFloat()
            uGlint[3] = d.glintOn.toFloat()
        } else {
            val f = d.glintTime / RingsDisc.GLINT_DUR
            val on = if (f < 1.0 && d.gl > 0.004) {
                sin(PI * f).pow(0.8) * d.gl * d.life * min(1.0, x[RingsIdx.TRACKS])
            } else {
                0.0
            }
            val n = d.glintIndex
            val q = (n * 0.618034 + d.phase) % 1.0
            val back = if ((n and 1) != 0) -1.0 else 1.0
            val b = if (n % 3 == 1) (if (lead == 2) 0 else 2) else lead
            uGlint[0] = (uB0[b * 4] + uB0[b * 4 + 1] * (0.25 + 0.6 * q)).toFloat()
            uGlint[1] = (back * RingsDisc.mix(-x[RingsIdx.HOT_BEFORE] * 0.8, x[RingsIdx.HOT_AFTER] * 0.8 + 200.0, f)).toFloat()
            uGlint[2] = (back / 300.0).toFloat()
            uGlint[3] = (on * 0.9).toFloat()
        }

        uFilm[0] = x[RingsIdx.BITE].toFloat()
        uFilm[1] = x[RingsIdx.SOFT].toFloat()
        uFilm[2] = x[RingsIdx.BODY].toFloat()
        uFilm[3] = x[RingsIdx.LIT].toFloat()

        uFine[0] = (x[RingsIdx.TILT_W] / max(1.0, x[RingsIdx.LAMP_W])).toFloat()
        uFine[1] = x[RingsIdx.JITTER].toFloat()
        uFine[2] = x[RingsIdx.GRAIN_HUE].toFloat()
        uFine[3] = x[RingsIdx.SHINE].toFloat()

        uCut[0] = x[RingsIdx.CARVE].toFloat()
        uCut[1] = x[RingsIdx.COARSE].toFloat()

        if (!mixed) {
            uTurn[0] = 0f; uTurn[1] = 0f; uTurn[2] = 1f; uTurn[3] = 0f
            uLag = BEHIND.toFloat()
        } else if (d.front >= 0.0) {
            val w = max(4.0, (aAng + zAng) * sVal * rSigned / BORDER)
            uTurn[0] = (d.front * (1.28 + (1.0 + BEHIND) / w)).toFloat()
            uTurn[1] = w.toFloat()
            uTurn[2] = 0f
            uTurn[3] = min(1.0, d.ember * 2.0).toFloat()
            uLag = BEHIND.toFloat()
        } else {
            uTurn[0] = 0f; uTurn[1] = 0f; uTurn[2] = (d.share * 2.5).toFloat(); uTurn[3] = 0f
            uLag = 1.5f
        }

        uView[0] = if (isRtl) -1f else 1f
        uView[1] = 1f
        uView[2] = 1f
        uView[3] = x[RingsIdx.CLOCK].toFloat()

        uFoot[0] = x[RingsIdx.FOOT_X].toFloat()
        uFoot[1] = x[RingsIdx.FOOT].toFloat()
        uFoot[2] = x[RingsIdx.RAIL].toFloat()
        uFoot[3] = x[RingsIdx.TRAIL].toFloat()

        val firstSlot = if (mixed || (d.share < 0.5 && d.front < 0.0)) d.fromSlot else d.toSlot
        uRows[0] = firstSlot.toFloat() / RingsLut.SLOTS
        uRows[1] = d.toSlot.toFloat() / RingsLut.SLOTS
        uRows[2] = d.ember.toFloat()

        uCover[0] = 1f / cover
        uCover[1] = d.much.toFloat()
    }

    /**
     * Computes the tight even-aligned screen bounding box [x0, y0, x1, y1] (in 1920x1080 design coords, y-down)
     * covering all active discs. Returns true if non-empty. Zero allocations.
     */
    fun boundingBox(out: IntArray): Boolean {
        var x0 = 1920.0
        var y0 = 1080.0
        var x1 = 0.0
        var y1 = 0.0
        for (idx in 0 until 3) {
            val d = discs[idx]
            if (!d.on || d.much <= 0.003) continue
            val x = d.x
            val c = cos(x[RingsIdx.ROLL])
            val s = sin(x[RingsIdx.ROLL])
            val sVal = if (d.side < 0) -1.0 else 1.0
            val rSigned = sVal * exp(x[RingsIdx.SIZE])
            val rAbs = abs(rSigned)
            val q = x[RingsIdx.SQUASH]
            val ex = cos(x[RingsIdx.DIR]) * rSigned
            val ey = sin(x[RingsIdx.DIR]) * q * rSigned
            val cx = x[RingsIdx.X] - (ex * c - ey * s)
            val cy = x[RingsIdx.Y] - (ex * s + ey * c)
            val r0 = rSigned + x[RingsIdx.START]
            var r1 = r0
            var ask = 0.0
            for (b in 0 until RingsIdx.BANDS) {
                val p = RingsIdx.B0 + b * RingsIdx.BN
                r1 += max(0.0, x[p]) + max(0.0, x[p + 1])
                ask = max(ask, abs(x[p + RingsIdx.JASKEW]))
            }
            val far = abs(x[RingsIdx.TRAIL]) * 3.0
            val z = min(PI, (max(1.0, x[RingsIdx.AFTER]) * 1.12 + far) / rAbs)
            val a = if (x[RingsIdx.FLOOR] > 0.004) RingsDisc.TAU - z else min(RingsDisc.TAU - z, (max(1.0, x[RingsIdx.BEFORE]) * 1.12 + far) / rAbs)
            val step = (a + z) / 32.0
            val pad = ask + 6.0 + rAbs * (1.0 - cos(step * 0.5))
            for (i in 0..32) {
                val th = x[RingsIdx.DIR] + sVal * (step * i - a)
                val ct = cos(th)
                val qt = sin(th) * q
                val dx = ct * c - qt * s
                val dy = ct * s + qt * c
                val px0 = cx + dx * r0
                val py0 = cy + dy * r0
                val px1 = cx + dx * r1
                val py1 = cy + dy * r1
                x0 = min(x0, min(px0, px1) - pad)
                y0 = min(y0, min(py0, py1) - pad)
                x1 = max(x1, max(px0, px1) + pad)
                y1 = max(y1, max(py0, py1) + pad)
            }
        }
        val ix0 = max(0, (floor(x0 / 2.0).toInt()) * 2)
        val iy0 = max(0, (floor(y0 / 2.0).toInt()) * 2)
        val ix1 = min(1920, (ceil(x1 / 2.0).toInt()) * 2)
        val iy1 = min(1080, (ceil(y1 / 2.0).toInt()) * 2)
        out[0] = ix0
        out[1] = iy0
        out[2] = ix1
        out[3] = iy1
        return ix1 > ix0 && iy1 > iy0
    }

    /**
     * Transition spark dot [x, y, radius, alpha, dirX, dirY] for the first 100 ms of menu down/up. Zero allocations.
     */
    fun sparkDot(out: FloatArray) {
        val d = main
        val p = d.q - BIRTH
        out[3] = 0f
        if ((d.plan != RingsDisc.PLAN_ROLL && d.plan != RingsDisc.PLAN_FLY) || p <= 0.0 || p > 0.16) return
        val a = d.x[RingsIdx.DIR]
        val c = cos(d.x[RingsIdx.ROLL])
        val s = sin(d.x[RingsIdx.ROLL])
        val ex = cos(a) * d.rim
        val ey = sin(a) * d.rim * d.sq
        out[0] = (d.xPos + ex * c - ey * s).toFloat()
        out[1] = (d.yPos + ex * s + ey * c).toFloat()
        val h = -sin(a) * d.sg
        val v = cos(a) * d.sq * d.sg
        val len = hypot(h, v).let { if (it < 1e-6) 1.0 else it }
        out[4] = ((h * c - v * s) / len).toFloat()
        out[5] = ((h * s + v * c) / len).toFloat()
        out[2] = (2.6 + d.rad * 0.012).toFloat()
        out[3] = (RingsDisc.sm(0.0, 0.025, p) * (1.0 - RingsDisc.sm(0.05, 0.10, p))).toFloat()
    }

    companion object {
        const val HOW_NONE = 0
        const val HOW_DOWN = 1
        const val HOW_UP = 2
        const val HOW_OPEN = 3
        const val HOW_BACK = 4
        const val HOW_WATCH = 5
        const val HOW_LEAVE = 6
        const val HOW_SPLIT = 7

        private const val BIRTH = 0.012
        private const val LEFT = 2.35
        private const val RUN = 1.5
        private const val BORDER = 150.0
        private const val BEHIND = 0.9

        private fun planFor(how: Int): Int = when (how) {
            HOW_DOWN -> RingsDisc.PLAN_ROLL
            HOW_UP -> RingsDisc.PLAN_FLY
            HOW_OPEN -> RingsDisc.PLAN_FILM
            HOW_BACK -> RingsDisc.PLAN_BACK
            HOW_WATCH -> RingsDisc.PLAN_RISE
            HOW_LEAVE -> RingsDisc.PLAN_CLOSE
            HOW_SPLIT -> RingsDisc.PLAN_PART
            else -> RingsDisc.PLAN_ROLL
        }
    }
}
