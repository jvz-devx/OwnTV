package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure Kotlin core of the Flow background (ported from flow-core.js):
 * - Scene definitions (home, rows, list, guide, live, film, series, profiles, player) with multi-form variation per page.
 * - Static non-crossing line mesh (~19k points) built once off the main thread.
 * - Critically damped spring transitions (down, up, open, back, drift) with seamless mid-gust interruption.
 * - Pre-allocated uniform arrays with zero heap allocations per frame.
 */

internal enum class FlowScene(val hasPanel: Boolean) {
    HOME(true),
    ROWS(true),
    LIST(true),
    GUIDE(true),
    LIVE(true),
    FILM(false),
    SERIES(false),
    PROFILES(false),
    PLAYER(false);

    companion object {
        fun of(page: LookPage): FlowScene = when (page.screen) {
            LookScreen.HOME -> HOME
            LookScreen.LIVE -> if (page.isGuide) GUIDE else LIVE
            LookScreen.LISTS -> if (page.isGuide) GUIDE else LIST
            LookScreen.SETTINGS -> LIST
            LookScreen.DETAILS -> FILM
            LookScreen.PROFILES -> PROFILES
            LookScreen.PLAYER -> PLAYER
            LookScreen.PROGRAMMES -> LIST
        }
    }
}

internal enum class FlowKind { DOWN, UP, OPEN, BACK, DRIFT }

/** Static line point buffers built once at warm-up and uploaded to static VBOs. */
internal class FlowMesh(
    /** 14 floats per point (s0, s1, s2, s3) matching look_flow_calc_*.vert. */
    val calc: FloatArray,
    /** 1 float per point: bit 0 = start of line, bit 1 = end of line. */
    val show: FloatArray,
    val points: Int,
    val lines: Int,
)

/** Deterministic Mulberry32 PRNG matching flow-core.js. */
internal class FlowRandom(seed: Int) {
    private var a = seed

    fun next(): Float {
        a += 0x6D2B79F5
        var t = (a xor (a ushr 15)) * (1 or a)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL) / 4294967296.0f
    }
}

internal class FlowCore {
    val lean = LookLean()

    // State arrays — all kept for lifetime, zero per-frame allocations.
    val goal = FloatArray(NF)
    val near = FloatArray(NF)
    val nearV = FloatArray(NF)
    val far = FloatArray(NPOS)
    val farV = FloatArray(NPOS)
    val stiff = FloatArray(NF) { 6f }
    val seen = FloatArray(NF)
    val seenF = FloatArray(NPOS)
    val born = FloatArray(NF)
    val old = FloatArray(NPOS)

    /** Packed U uniform array: 36 vec4s = 144 floats (first 18 = current, second 18 = old). */
    val uni = FloatArray(NU * 8)

    /** F uniform array: 10 vec4s = 40 floats (first 5 = current front, second 5 = old front). */
    val frontU = FloatArray(40)
    val lampH = FloatArray(12)
    val rip = FloatArray(4)
    val stoneU = FloatArray(12)
    val pageA = FloatArray(3)
    val pageB = FloatArray(3)
    val pageNow = FloatArray(3)
    val sparkQ = FloatArray(160)

    private val trail = FloatArray(84)
    private val spotO = FloatArray(5)
    private val p9 = FloatArray(8)
    private val s9 = FloatArray(2)
    private val sp = FloatArray(12)

    var scene: FlowScene = FlowScene.HOME
        private set
    var seed: Int = 1
        private set
    var kind: FlowKind = FlowKind.DRIFT
        private set

    var isLightTheme: Boolean = false
        private set
    var strength: LookStrength = LookStrength.NORMAL
        private set
    var linesKnob: Float = 1f
        private set

    var phase: Float = REST_PHASE
        private set
    var breath: Float = 0f
        private set
    private var waveTime = 0f
    var passAt: Float = 0f
        private set
    var half: Int = 0
        private set
    var change: Float = 1f
        private set
    var otherMode: Int = 0
        private set

    var since: Float = 9f
        private set
    var run: Float = -1f
        private set
    var ebb: Int = 0
        private set
    var inv: Float = 0.1f
        private set
    var drain: Float = 0f
        private set
    var fin: Float = 0f
        private set
    var finOld: Float = 0f
        private set
    var endOld: Float = 0f
        private set
    var tideR: Float = 0f
        private set
    var tideOn: Boolean = false
        private set

    private var wait = 0f
    private var busy = false
    private var slip = 0f
    private var rush = 0f
    private var frontEdge = 0f
    private var u0 = 0f
    private var len = 2400f
    private var dim = 1f
    private var skipTo = 0f
    private var times = 0
    private var visitCounter = 0
    private var hurry = false
    private var hasColor = false

    // Spark state
    var sparkT: Float = -1f
        private set
    var sparkL: Float = 1f
        private set
    private var sparkV = 8200f
    private var sparkTail = 340f
    private var sparkW = 1.2f
    private var sparkNear = 5f
    private var sparkMid = 26f
    private var sparkFar = 110f
    private var sparkFade = 0.1115f
    private var sparkEnd = 0.1499f

    /** True while a page transition, color fade, or gust settle is still in flight. */
    val isChanging: Boolean
        get() = busy || change < 1f || slip > 0f || ebb > 0 || run >= 0f || sparkT >= 0f

    /** True when the GPU must use the full MOVE vertex shader rather than the lighter REST shader. */
    val needsMoveShader: Boolean
        get() = busy || ebb > 0 || run >= 0f || stoneU[7] > 0.001f

    /** Sets density scaling (1.0f at Level 0, 0.72f at Level 1). */
    fun setDensity(linesScale: Float) {
        if (abs(linesKnob - linesScale) < 1e-4f) return
        linesKnob = linesScale
        aim()
        if (!isChanging) {
            near.copyInto(seen)
            goal.copyInto(near)
            goal.copyInto(far, 0, 0, NPOS)
        }
    }

    /** Updates theme/strength/page color. Returns true when the caller should upload a fresh half of the color table. */
    fun updateLook(isLight: Boolean, strength: LookStrength, pageArgb: Int, isTide: Boolean = false): Boolean {
        val themeChanged = hasColor && isLightTheme != isLight
        val shapeChanged = !hasColor || isLightTheme != isLight || this.strength != strength
        isLightTheme = isLight
        this.strength = strength

        val pr = (pageArgb shr 16 and 255) / 255f
        val pg = (pageArgb shr 8 and 255) / 255f
        val pb = (pageArgb and 255) / 255f

        if (!hasColor) {
            hasColor = true
            half = 0
            pageA[0] = pr; pageA[1] = pg; pageA[2] = pb
            pageB[0] = pr; pageB[1] = pg; pageB[2] = pb
            pageNow[0] = pr; pageNow[1] = pg; pageNow[2] = pb
            change = 1f
            otherMode = 0
            aim()
            settle()
            return true
        }

        if (shapeChanged) {
            if (wait <= 0f) {
                aim()
                for (i in 0 until NF) stiff[i] = 6.5f
            }
            busy = true
        }
        half = 1 - half
        pageB[0] = pageA[0]; pageB[1] = pageA[1]; pageB[2] = pageA[2]
        pageA[0] = pr; pageA[1] = pg; pageA[2] = pb
        otherMode = if (themeChanged) 1 else if (isTide) 2 else 0
        change = 0f
        hurry = false
        return true
    }

    /** Jumps straight to the resting pose of [newScene] with [newSeed] (used on first frame / stills / tests). */
    fun stand(newScene: FlowScene, newSeed: Int = FlowStillPainter.REST_SEED) {
        scene = newScene
        seed = newSeed
        kind = FlowKind.DRIFT
        phase = REST_PHASE
        breath = 0f
        waveTime = 0f
        passAt = 0f
        aim()
        settle()
    }

    /**
     * Triggers an interruptible directional transition from [from] to [to].
     * Automatically advances the per-page variation seed like the approved demo.
     */
    fun go(from: LookPage?, to: LookPage, explicitSeed: Int? = null, wallX: Float = 148f) {
        val nextScene = FlowScene.of(to)
        val prevScreen = from?.screen
        val nextKind = when {
            to.screen == LookScreen.DETAILS && prevScreen != LookScreen.DETAILS -> FlowKind.OPEN
            prevScreen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS -> FlowKind.BACK
            from == null -> FlowKind.DRIFT
            to.place.compareTo(from.place) < 0 -> FlowKind.UP
            else -> FlowKind.DOWN
        }

        val originX = when (nextKind) {
            FlowKind.OPEN -> 1032f
            FlowKind.BACK -> 366f
            else -> 143f
        }
        val originY = when (nextKind) {
            FlowKind.OPEN -> 360f
            FlowKind.BACK -> 477f
            else -> to.originY.coerceIn(120f, 960f)
        }

        visitCounter++
        val nextSeed = explicitSeed ?: (1 + ((to.id * 3 + visitCounter) and 0x7FFFFFFF) % 12)
        goRaw(nextScene, nextKind, originX, originY, nextSeed, wallX)
    }

    /** Lower-level transition entry point (also exercised directly by unit tests). */
    fun goRaw(
        nextScene: FlowScene,
        nextKind: FlowKind,
        fromX: Float,
        fromY: Float,
        nextSeed: Int,
        wallX: Float = 148f,
    ) {
        val prevKind = kind
        kind = nextKind
        var x = fromX
        val y = fromY
        if (nextKind == FlowKind.UP && nextScene.hasPanel) {
            x = max(x, wallX - 90f)
        }
        s9[0] = x
        s9[1] = y

        val spec = kindSpec(nextKind)
        val isGust = nextKind != FlowKind.DRIFT

        if (isGust) {
            breathe()
            for (i in 0 until NPOS) old[i] = seen[i]
            pack(seen, NU * 4)
            for (i in 0 until 20) frontU[20 + i] = frontU[i]
            finOld = fin
            endOld = if (prevKind == FlowKind.BACK) 1f else frontU[20]
            fin = 0f
            if (run < 0f) frontU[20 + 14] = 0f
        }

        scene = nextScene
        seed = nextSeed
        tideOn = isGust && spec.tide > 0f
        if (tideOn && change < 1f) change = 1f

        val dStart = (s9[0] - old[0]) * (s9[0] - old[0]) + (s9[1] - old[1]) * (s9[1] - old[1])
        val dEnd = (s9[0] - old[6]) * (s9[0] - old[6]) + (s9[1] - old[7]) * (s9[1] - old[7])
        drain = if (dStart < dEnd) 0f else 1f
        tideR = 0f
        aim()
        goal[I_AT] = x
        goal[I_AT + 1] = y
        goal[I_REACH] = 560f
        inv = spec.turn
        dim = 1f

        for (i in 0 until NF) stiff[i] = if (IS_LIGHT[i]) spec.light else spec.field
        stiff[I_WHIRL] = 7f
        busy = true
        wait = 0f
        if (!isGust) {
            slip = 1f
            return
        }

        times = (times + 1) and 1023
        val rnd = FlowRandom(seed * 5281 + times * 97 + 13)
        fun j(k: Float) = (rnd.next() * 2f - 1f) * k

        fillGustPath(nextKind, x, y, goal, s9, p9)
        val turn = j(0.10f)
        val ct = cos(turn)
        val st = sin(turn)
        goal.copyInto(born)
        for (i in 0 until 4) {
            val dx = p9[i * 2] - x
            val dy = p9[i * 2 + 1] - y
            born[i * 2] = x + ct * dx - st * dy
            born[i * 2 + 1] = y + st * dx + ct * dy
        }
        born[3] += j(70f)
        born[5] += j(90f)
        for (i in 0 until 3) born[8 + i] = spec.fan[i] * (1f + j(if (i > 0) 0.22f else 0.12f))
        born[11] = spec.fan[3]
        born[12] *= 0.4f
        born[20] = 0f
        born[I_SHEAR_0] *= 0.7f
        born[I_SHEAR_1] *= 0.7f
        born[I_GAIN] = max(goal[I_GAIN] * 0.9f, spec.gain) * (if (isLightTheme) 0.9f else 1f)
        born[I_LINES] = max(1f, goal[I_LINES]) * spec.lines
        born[I_THICK] = goal[I_THICK] * 1.06f
        born[I_LANE + 1] = max(goal[I_LANE + 1], 0.022f)
        born[I_LANE + 3] = max(goal[I_LANE + 3], 0.018f)
        goal[I_WHIRL] = 0f

        born.copyInto(near)
        born.copyInto(far, 0, 0, NPOS)
        if (spec.root) {
            for (iter in 0 until 3) {
                spot(near, nearest(near, s9[0], s9[1]), spotO)
                val dx = s9[0] - spotO[0]
                val dy = s9[1] - spotO[1]
                near[0] += dx; near[1] += dy; near[2] += dx; near[3] += dy
                far[0] += dx; far[1] += dy; far[2] += dx; far[3] += dy
            }
        }
        // Keep a bounded fraction of the interrupted path's momentum. Widths, masks
        // and light levels belong to the new scene and must never overshoot with it.
        val redirect = run >= 0f
        for (i in 0 until 8) {
            nearV[i] = if (redirect) nearV[i].coerceIn(-1800f, 1800f) * 0.32f else 0f
            farV[i] = if (redirect) farV[i].coerceIn(-1800f, 1800f) * 0.32f else 0f
        }
        nearV.fill(0f, 8)
        farV.fill(0f, 8)
        nearV[I_WHIRL] = spec.whirl
        wait = if (redirect) 0f else spec.wait
        since = 0f
        ebb = 1
        run = 0f
        slip = 1f
        skipTo = if (spec.wall == 1 && nextScene.hasPanel) max(0f, wallX - x) else 0f

        u0 = nearest(near, s9[0], s9[1])
        len = trace(near)
        frontU[0] = u0
        frontU[4] = spec.rag * (1f + j(0.25f))
        frontEdge = spec.edge * (1f + j(0.2f))
        frontU[7] = spec.tail
        frontU[9] = spec.stay
        frontU[10] = spec.calm
        frontU[14] = if (spec.wall == 1) 2f else 1f
        frontU[16] = lineAt(near, u0, s9[0], s9[1]) + spec.line
        spot(near, u0, spotO)
        if (!spec.two.isNaN()) near[I_TWO] = frontU[16] + spec.two
        frontU[17] = spotO[4] / spec.side0
        frontU[18] = spotO[4] / spec.side1
        frontU[19] = spec.late
        updateFront(wallX)

        if (nextKind == FlowKind.OPEN) {
            triggerGlint(x - 115f, y - 165f, 230f)
        }
    }

    private fun triggerGlint(x: Float, y: Float, w: Float) {
        val r = x + w
        val up = (seed * 7 % 5) * 3f - 6f
        sp[0] = x + w * 0.06f; sp[1] = y - 3f
        sp[2] = x + w * 0.50f; sp[3] = y - 6f
        sp[4] = r - 36f; sp[5] = 60f + up
        sp[6] = r + 150f; sp[7] = 82f + up * 0.6f
        sp[8] = r + 330f; sp[9] = 92f
        sp[10] = r + 560f; sp[11] = 44f
        var length = 0f
        for (i in 0 until 40) {
            val f = i / 39f * 5f
            val k = min(4, floor(f).toInt())
            val t = f - k
            val t2 = t * t
            val t3 = t2 * t
            for (axis in 0 until 2) {
                val pA = sp[max(0, k - 1) * 2 + axis]
                val pB = sp[k * 2 + axis]
                val pC = sp[k * 2 + 2 + axis]
                val pD = sp[min(5, k + 2) * 2 + axis]
                sparkQ[i * 4 + axis] = 0.5f * (
                    2f * pB + (pC - pA) * t +
                        (2f * pA - 5f * pB + 4f * pC - pD) * t2 +
                        (3f * pB - 3f * pC + pD - pA) * t3
                    )
            }
            if (i > 0) {
                length += hypot(sparkQ[i * 4] - sparkQ[(i - 1) * 4], sparkQ[i * 4 + 1] - sparkQ[(i - 1) * 4 + 1])
            }
        }
        for (i in 0 until 40) {
            val aIdx = max(0, i - 1) * 4
            val bIdx = min(39, i + 1) * 4
            val dx = sparkQ[bIdx] - sparkQ[aIdx]
            val dy = sparkQ[bIdx + 1] - sparkQ[aIdx + 1]
            val l = max(hypot(dx, dy), 1e-4f)
            sparkQ[i * 4 + 2] = dx / l
            sparkQ[i * 4 + 3] = dy / l
        }
        sparkL = max(length, 1f)
        sparkT = 0f
        sparkV = 8200f
        sparkTail = 340f
        sparkW = 1.2f
        sparkNear = 5f
        sparkMid = 26f
        sparkFar = 110f
        sparkFade = 0.1115f
        sparkEnd = 0.1499f
        rip[0] = where(sparkQ[156], sparkQ[157])
        rip[2] = len / 230f
        rip[3] = 0f
    }

    private fun updateFront(wallX: Float = 148f) {
        trace(near)
        val t = max(0f, run - 0.03f)
        val g = kindSpec(kind)
        if (run > 0.92f || g.v <= 0f) {
            run = -1f
            fin = 0f
            for (i in 0 until 20) frontU[i] = 0f
            return
        }
        fin = smooth(g.fin0, g.fin1, run)
        val d = g.v * (t - g.slow * (1f - exp(-t / g.slow))) + g.first * smooth(0f, 0.05f, t) + skipTo
        frontU[1] = len
        frontU[2] = max(0f, d + (u0 - frontU[0]) * len)
        frontU[3] = max(0f, d - g.hold) * g.back
        frontU[5] = min(frontEdge, 60f + d * 0.5f + 400f * smooth(0.1f, 0.2f, t))
        frontU[6] = g.head * (1f - smooth(0.30f, 0.72f, t))
        frontU[8] = g.glow * (1f - smooth(0.30f, 0.66f, t))
        frontU[11] = smooth(g.clear0, g.clear1, t)
        frontU[10] = g.calm * mix(6f, 1f, smooth(0.10f, 0.20f, t))
        frontU[15] = dim
        val wall = if (scene.hasPanel) g.wall else 0
        var wx = when {
            wall == 1 -> wallX
            wall > 1 -> mix(-420f, 590f, smooth(0.08f, 0.24f, t))
            else -> -900f
        }
        wx -= 560f * smooth(0.42f, 0.84f, t)
        frontU[12] = wx
        frontU[13] = if (wall > 0) mix(60f, 330f, smooth(0.08f, 0.2f, t)) else 60f
    }

    /** Advances springs, gust fronts, sparks, and slow breathing by [dtRaw] seconds. Zero allocations. */
    fun step(dtRaw: Float, moving: Boolean, wallX: Float = 148f) {
        val dt = dtRaw.coerceIn(0f, 0.05f)
        if (dt <= 0f) return
        since = min(since + dt, 100f)
        if (ebb > 0 && since > (if (ebb > 1) 0.24f else OLD_0 + OLD_1 + inv)) ebb = 0
        if (run >= 0f) {
            run += dt
            updateFront(wallX)
        }
        if (sparkT >= 0f) {
            sparkT += dt
            val t = sparkT - (sparkL * 0.86f) / sparkV
            rip[1] = max(0f, t) * 3200f / max(len, 1f)
            rip[3] = if (t < 0f) 0f else 0.85f * sparkW * smooth(0f, 0.03f, t) * (1f - smooth(0.10f, 0.55f, t))
            if (t > 0.6f) {
                sparkT = -1f
                rip[3] = 0f
            }
        }
        val spec = kindSpec(kind)
        if (tideOn && run >= 0f) {
            val dtRun = max(0f, run - 0.05f)
            val dtLate = max(0f, run - 0.15f)
            tideR = spec.tide + dtRun * (if (spec.wall > 0) 4600f else 7000f) +
                if (spec.wall > 0) 6e4f * dtLate * dtLate else 0f
        }
        if (busy) {
            val n = min(24, max(1, (dt * 120f + 0.5f).toInt()))
            val h = dt / n
            for (sub in 0 until n) {
                if (wait > 0f) {
                    wait = max(0f, wait - h)
                    val w = 7f
                    nearV[I_WHIRL] += (-w * w * near[I_WHIRL] - 1.3f * w * nearV[I_WHIRL]) * h
                    near[I_WHIRL] += nearV[I_WHIRL] * h
                    continue
                }
                for (i in 0 until NF) {
                    val z = if (IS_LIGHT[i]) 0.96f else if (i == I_WHIRL) 0.65f else 0.88f
                    val w = stiff[i]
                    nearV[i] += (w * w * (goal[i] - near[i]) - 2f * z * w * nearV[i]) * h
                    near[i] += nearV[i] * h
                    if (i < NPOS) {
                        val wf = w * spec.far
                        farV[i] += (wf * wf * (goal[i] - far[i]) - 2f * z * wf * farV[i]) * h
                        far[i] += farV[i] * h
                    }
                }
            }
            var most = 0f
            for (i in 0 until NF) {
                val wt = WORTH[i]
                most = max(most, abs(near[i] - goal[i]) * wt)
                most = max(most, abs(nearV[i]) * wt * 0.08f)
                if (i < NPOS) {
                    most = max(most, abs(far[i] - goal[i]) * wt)
                    most = max(most, abs(farV[i]) * wt * 0.08f)
                }
            }
            if (wait <= 0f && run < 0f && ebb == 0 && most < 0.3f) {
                busy = false
                nearV.fill(0f)
                farV.fill(0f)
            }
        } else if (slip > 0f) {
            val k = 1f - exp(-dt * 2f)
            var m = 0f
            for (i in 0 until NF) {
                near[i] += (goal[i] - near[i]) * k
                m = max(m, abs(near[i] - goal[i]) * WORTH[i])
            }
            for (i in 0 until NPOS) far[i] = near[i]
            if (m < 0.004f) slip = 0f
        }

        val mv = if (moving) 1f else 0f
        rush *= exp(-dt * 5f)
        if (rush < 0.01f) rush = 0f
        phase = (phase + dt * mv * (1f + rush * 9f) / 14f) % 1f
        breath += dt * mv
        waveTime = (waveTime + dt * mv) % 36f
        passAt = (passAt + dt * mv / 61f) % 1f
        if (change < 1f) {
            change = min(1f, change + dt / (if (hurry) 0.16f else 0.60f))
        }
    }

    /** Jumps cleanly to settled resting state. */
    fun settle() {
        fin = 0f; finOld = 0f
        run = -1f
        sparkT = -1f
        rip[3] = 0f
        for (i in 0 until 20) frontU[i] = 0f
        ebb = 0
        since = 9f
        dim = 1f
        slip = 0f
        wait = 0f
        tideOn = false
        tideR = 0f
        aim()
        goal.copyInto(near)
        goal.copyInto(far, 0, 0, NPOS)
        nearV.fill(0f)
        farV.fill(0f)
        busy = false
        change = 1f
        stoneU[7] = 0f
    }

    /** Fills [seen], [seenF], [uni], [lampH], [pageNow], and [stoneU] for the current frame. Zero allocations. */
    fun prepareUniforms(moving: Boolean) {
        breathe()
        pack(seen, 0)

        val f = phase * TAU
        val mv = if (moving) 1f else 0f
        val m = 0.55f + 0.45f * mv
        lampH[0] = cos(f)
        lampH[1] = sin(f)
        lampH[2] = 0.62f * m
        lampH[3] = otherMode.toFloat()
        lampH[4] = passAt
        lampH[5] = 0.55f * mv
        lampH[6] = change
        lampH[7] = half * 0.5f
        lampH[8] = s9[0]
        lampH[9] = s9[1]
        lampH[10] = tideR
        lampH[11] = 0f // Step A: always drawn over the plain page

        val pk = if (otherMode == 1) smooth(0f, 1f, change) else 1f
        pageNow[0] = mix(pageB[0], pageA[0], pk)
        pageNow[1] = mix(pageB[1], pageA[1], pk)
        pageNow[2] = mix(pageB[2], pageA[2], pk)

        val spec = kindSpec(kind)
        stoneU[9] = if (isLightTheme) 40f else 19.6f
        stoneU[10] = OLD_1 + spec.turn
    }

    /** Spark uniforms (returns false when no spark is active). */
    fun fillSparkParams(outK: FloatArray, outR: FloatArray): Boolean {
        if (sparkT < 0f || sparkT > sparkEnd) return false
        val fadeMul = if (sparkFade > 0f) 1f - smooth(sparkFade, sparkEnd, sparkT) else 1f
        outK[0] = sparkT * sparkV
        outK[1] = sparkL
        outK[2] = sparkTail
        outK[3] = sparkW * fadeMul
        outR[0] = sparkNear
        outR[1] = sparkMid
        outR[2] = sparkFar
        outR[3] = half * 0.5f
        return true
    }

    fun gateParams(): FloatArray = kindSpec(kind).gate

    fun aim() {
        val a = goal[I_AT]
        val b = goal[I_AT + 1]
        val r = goal[I_REACH]
        numbersOf(scene, seed, isLightTheme, strength, linesKnob, goal)
        goal[I_AT] = a
        goal[I_AT + 1] = b
        goal[I_REACH] = r
    }

    private fun breathe() {
        val t = breath
        fun s(p: Float, a: Float) = sin(t / p + a) - sin(a)
        near.copyInto(seen)
        far.copyInto(seenF)
        val panelScale = if (scene.hasPanel) 1f else 0f

        // A shared 36-second cycle keeps both ends of a strand in step. The transition shader
        // interpolates these angles, so oscillate them without wrapping across a full turn.
        val cycle = waveTime * (TAU / 36f)
        // Let the two interior controls roll past each other without moving the endpoints.
        val roll = sin(5f * cycle)
        val echo = sin(4f * cycle)

        fun sway(index: Int, delta: Float) {
            seen[index] += delta
            seenF[index] += delta
        }
        sway(3, 18f * roll + 13f * echo + 32f * lean.y)
        sway(5, 13f * echo - 18f * roll + 21f * lean.y)
        sway(2, 9f * echo + 38f * lean.x)
        sway(4, -12f * roll + 26f * lean.x)
        sway(13, 1.05f * echo)
        sway(15, 0.9f * roll)
        sway(17, -0.75f * sin(6f * cycle))
        sway(19, 0.6f * sin(7f * cycle))
        seen[11] += 0.02f * s(83f, 0.3f); seenF[11] += 0.02f * s(83f, 0.3f)
        val partMul = 1f + 0.22f * s(44f, 0.2f) * panelScale
        seen[20] *= partMul; seenF[20] *= partMul

        // These phases go directly into sin/cos. Travel along the ribbon even on an idle
        // page, with a six-second swell and a faster ripple. At time zero both match the still.
        seen[I_SHEAR_0 + 3] -= 6f * cycle
        seen[I_SHEAR_1 + 3] += 8f * cycle
        val vLight = sceneSpec(scene).varyLight
        for (i in 0 until 3) {
            val q = I_LIGHT_0 + i * 6
            val c = cos(near[q + 4])
            val n = sin(near[q + 4])
            val m = 1.5f * vLight * s(31f + 9f * i, i * 2f + (seed % 6))
            seen[q] += c * m
            seen[q + 1] += n * m
            seen[q + 5] *= 1f + 0.22f * s(37f + 7f * i, 4f - i * 1.7f + (seed % 5))
        }
        seen[I_LANE + 1] = max(0f, seen[I_LANE + 1] * (1f + 0.85f * s(29f, (seed % 7).toFloat())))
        seen[I_LANE + 3] = max(0f, seen[I_LANE + 3] * (1f + 0.85f * s(41f, 3f + (seed % 5))))
        seen[I_TWO] += 0.06f * s(97f, 0f)
        seen[I_BRIGHT] += 0.3f * s(131f, 0f)
    }

    private fun pack(a: FloatArray, offset: Int) {
        for (i in 0 until 2) {
            val q = if (i == 0) I_SHEAR_0 else I_SHEAR_1
            val k = TAU / a[q + 2]
            val p = offset + i * 4
            uni[p] = cos(a[q + 1]) * k
            uni[p + 1] = sin(a[q + 1]) * k
            uni[p + 2] = a[q + 3]
            uni[p + 3] = a[q] / k
        }
        for (i in 0 until 3) {
            val q = I_LIGHT_0 + i * 6
            val p = offset + 8 + i * 8
            val c = cos(a[q + 4])
            val s = sin(a[q + 4])
            val rx = max(a[q + 2], 1f)
            val ry = max(a[q + 3], 1f)
            uni[p] = a[q]
            uni[p + 1] = a[q + 1]
            uni[p + 2] = c / rx
            uni[p + 3] = s / rx
            uni[p + 4] = -s / ry
            uni[p + 5] = c / ry
            uni[p + 6] = a[q + 5]
            uni[p + 7] = 28.3f / min(rx, ry)
        }
        for (i in 0 until 4) {
            uni[offset + 32 + i] = a[I_LANE + i]
            uni[offset + 36 + i] = a[I_TWO + i]
            uni[offset + 40 + i] = a[I_LINES + i]
        }
        uni[offset + 36 + 2] = a[I_BRIGHT]
        uni[offset + 39] = a[I_SOFT]
        uni[offset + 44] = a[I_GATHER]
        uni[offset + 45] = a[I_DEEP]
        uni[offset + 46] = a[I_WHIRL]
        val reachSq = a[I_REACH] * a[I_REACH]
        uni[offset + 47] = 1f / (if (reachSq > 0f) reachSq else 1f)
        uni[offset + 48] = a[I_AT]
        uni[offset + 49] = a[I_AT + 1]
        for (i in 0 until 16) uni[offset + 52 + i] = a[I_TEXT_0 + i]
        for (i in 0 until 4) uni[offset + 68 + i] = a[I_LIMIT + i]
    }

    /** Evaluates the current curve at (u, c) with the exact shader waves: out = [x, y, tx, ty, rw]. */
    fun spot(g: FloatArray, u: Float, out: FloatArray, c: Float = 0f): FloatArray {
        val v = 1f - u
        var x = v * v * v * g[0] + 3f * v * v * u * g[2] + 3f * v * u * u * g[4] + u * u * u * g[6]
        var y = v * v * v * g[1] + 3f * v * v * u * g[3] + 3f * v * u * u * g[5] + u * u * u * g[7]
        var tx = v * v * (g[2] - g[0]) + 2f * v * u * (g[4] - g[2]) + u * u * (g[6] - g[4])
        var ty = v * v * (g[3] - g[1]) + 2f * v * u * (g[5] - g[3]) + u * u * (g[7] - g[5])
        var l = hypot(tx, ty)
        if (l < 1e-5f) l = 1f
        tx /= l; ty /= l

        var q = u - g[11]
        val side = smooth(-0.12f, 0.12f, q)
        q = q * q / (q * q + 0.075f)
        val rw = g[9] + (mix(g[8], g[10], side) - g[9]) * q * 1.24f

        var o = c
        val k0 = TAU * 1.15f
        val k1 = TAU * 2.45f
        val k2 = TAU * 4.6f
        o += g[14] / k0 * sin(k0 * c + TAU * 0.62f * u + g[15])
        o += g[16] / k1 * sin(k1 * c + TAU * -0.85f * u + g[17])
        o += g[18] / k2 * sin(k2 * c + TAU * 1.35f * u + g[19])
        o = o * rw + g[12] * sin(TAU * 1.1f * u + g[13])

        x -= ty * o
        y += tx * o
        for (i in 0 until 2) {
            val s = if (i == 0) I_SHEAR_0 else I_SHEAR_1
            val kw = TAU / g[s + 2]
            val kx = cos(g[s + 1]) * kw
            val ky = sin(g[s + 1]) * kw
            val f = x * kx + y * ky + g[s + 3]
            val amp = g[s] / kw
            val d = cos(f) * amp * (kx * tx + ky * ty)
            x -= ky * amp * sin(f)
            y += kx * amp * sin(f)
            tx -= ky * d
            ty += kx * d
        }
        l = hypot(tx, ty)
        if (l < 1e-5f) l = 1f
        out[0] = x; out[1] = y; out[2] = tx / l; out[3] = ty / l; out[4] = rw
        return out
    }

    private fun nearest(g: FloatArray, x: Float, y: Float): Float {
        var best = 0f
        var bestD = Float.MAX_VALUE
        for (i in 0..32) {
            val u = i / 32f
            spot(g, u, spotO)
            val e = (spotO[0] - x) * (spotO[0] - x) + (spotO[1] - y) * (spotO[1] - y)
            if (e < bestD) { bestD = e; best = u }
        }
        var step = 1f / 64f
        while (step > 0.002f) {
            val base = best
            for (dir in -1..1 step 2) {
                val u = base + dir * step
                spot(g, u, spotO)
                val e = (spotO[0] - x) * (spotO[0] - x) + (spotO[1] - y) * (spotO[1] - y)
                if (e < bestD) { bestD = e; best = u }
            }
            step *= 0.5f
        }
        return best
    }

    private fun lineAt(g: FloatArray, u: Float, x: Float, y: Float): Float {
        var best = 0f
        var bestD = Float.MAX_VALUE
        for (i in -12..12) {
            val q = i / 24f
            spot(g, u, spotO, q)
            val e = (spotO[0] - x) * (spotO[0] - x) + (spotO[1] - y) * (spotO[1] - y)
            if (e < bestD) { bestD = e; best = q }
        }
        var step = 1f / 48f
        while (step > 0.001f) {
            val base = best
            for (dir in -1..1 step 2) {
                val q = base + dir * step
                spot(g, u, spotO, q)
                val e = (spotO[0] - x) * (spotO[0] - x) + (spotO[1] - y) * (spotO[1] - y)
                if (e < bestD) { bestD = e; best = q }
            }
            step *= 0.5f
        }
        return best
    }

    private fun trace(g: FloatArray): Float {
        var total = 0f
        for (i in 0..20) {
            spot(g, i / 20f, spotO)
            trail[i * 4] = spotO[0]
            trail[i * 4 + 1] = spotO[1]
            trail[i * 4 + 2] = spotO[2]
            trail[i * 4 + 3] = spotO[3]
            if (i > 0) {
                total += hypot(trail[i * 4] - trail[(i - 1) * 4], trail[i * 4 + 1] - trail[(i - 1) * 4 + 1])
            }
        }
        return max(total, 1f)
    }

    private fun where(x: Float, y: Float): Float {
        var best = 0f
        var bestD = Float.MAX_VALUE
        for (i in 0 until 20) {
            val q = i * 4
            val ax = trail[q]; val ay = trail[q + 1]
            val ex = trail[q + 4] - ax; val ey = trail[q + 5] - ay
            val denom = ex * ex + ey * ey
            val t = if (denom > 1e-6f) (((x - ax) * ex + (y - ay) * ey) / denom).coerceIn(0f, 1f) else 0f
            val dx = ax + ex * t - x
            val dy = ay + ey * t - y
            val e = dx * dx + dy * dy
            if (e < bestD) { bestD = e; best = (i + t) / 20f }
        }
        return best
    }

    companion object {
        const val NPOS = 24
        const val NF = 88
        const val NU = 18
        const val SUB_FULL = 3
        const val SUB_LIGHT = 2
        const val OLD_0 = 0.05f
        const val OLD_1 = 0.15f
        const val REST_PHASE = 0.15f
        const val TAU = (2.0 * PI).toFloat()
        private const val RAD = (PI / 180.0).toFloat()

        // Indices into the 88-float scene parameter vector.
        const val I_SHEAR_0 = 24
        const val I_SHEAR_1 = 28
        const val I_LIGHT_0 = 32
        const val I_LANE = 50
        const val I_TWO = 54
        const val I_BRIGHT = 56
        const val I_SOFT = 57
        const val I_LINES = 58
        const val I_THICK = 59
        const val I_GAIN = 60
        const val I_SHADE = 61
        const val I_GATHER = 62
        const val I_DEEP = 63
        const val I_TEXT_0 = 64
        const val I_LIMIT = 80
        const val I_WHIRL = 84
        const val I_REACH = 85
        const val I_AT = 86

        private val IS_LIGHT = BooleanArray(NF) { i -> (i in 32 until 50) || i == I_GAIN }

        private val WORTH = FloatArray(NF) { 300f }.apply {
            for (i in 0 until 8) this[i] = 1f
            this[8] = 0.6f; this[9] = 0.6f; this[10] = 0.6f
            this[11] = 900f; this[12] = 1f; this[20] = 1f; this[13] = 60f
            this[14] = 80f; this[16] = 80f; this[18] = 80f
            this[15] = 40f; this[17] = 40f; this[19] = 40f
            for (s in intArrayOf(I_SHEAR_0, I_SHEAR_1)) {
                this[s] = 1f; this[s + 1] = 200f; this[s + 2] = 0.3f; this[s + 3] = 60f
            }
            for (k in 0 until 3) {
                val q = I_LIGHT_0 + k * 6
                this[q] = 0.25f; this[q + 1] = 0.25f; this[q + 2] = 0.25f; this[q + 3] = 0.25f
                this[q + 4] = 60f; this[q + 5] = 60f
            }
            for (k in 0 until 16) this[I_TEXT_0 + k] = 0.3f
            this[I_SOFT] = 0.3f
            this[I_AT] = 0f; this[I_AT + 1] = 0f; this[I_REACH] = 0f
            this[I_WHIRL] = 100f
        }

        private class FormSpec(
            val path: FloatArray, // 8
            val width: FloatArray, // 4
            val sway: FloatArray, // 2
            val bends: FloatArray, // 6
            val waves: FloatArray, // 8
            val part: FloatArray, // 4
            val lanes: FloatArray, // 4
            val light: FloatArray, // 18
            val two: FloatArray, // 2
            val gain: Float,
        )

        private class SceneSpec(
            val base: FormSpec,
            val forms: Array<FormSpec>,
            val text: FloatArray, // 20 (4 boxes x 5 floats: l, t, r, b, limit)
            val soft: Float,
            val lines: Float,
            val thick: Float,
            val varyPath: Float,
            val varySway: Float,
            val varyPhase: Float,
            val varyWidth: Float,
            val varyLight: Float,
        )

        private class KindSpec(
            val root: Boolean,
            val fan: FloatArray,
            val side0: Float,
            val side1: Float,
            val late: Float,
            val first: Float,
            val v: Float,
            val slow: Float,
            val back: Float,
            val rag: Float,
            val edge: Float,
            val head: Float,
            val tail: Float,
            val glow: Float,
            val stay: Float,
            val wait: Float,
            val field: Float,
            val light: Float,
            val far: Float,
            val turn: Float,
            val fin0: Float,
            val fin1: Float,
            val clear0: Float,
            val clear1: Float,
            val calm: Float,
            val gain: Float,
            val lines: Float,
            val whirl: Float,
            val wall: Int,
            val hold: Float = 0f,
            val line: Float = 0f,
            val two: Float = Float.NaN,
            val tide: Float = 0f,
            val gate: FloatArray = floatArrayOf(1500f, 1200f),
        )

        private val KIND_DOWN = KindSpec(
            root = true, fan = floatArrayOf(480f, 320f, 1500f, 0.10f), side0 = 420f, side1 = 900f, late = 420f,
            first = 160f, v = 5200f, slow = 0.06f, back = 0.1f, rag = 0.42f, edge = 240f, head = 1.0f, tail = 520f,
            glow = 1f, stay = 900f, wait = 0.10f, field = 9.2f, light = 7.4f, far = 0.84f, turn = 0.07f,
            fin0 = 0.32f, fin1 = 0.82f, clear0 = 0.18f, clear1 = 0.31f, calm = 330f, gain = 1.35f, lines = 1f,
            whirl = 0f, wall = 1,
        )
        private val KIND_UP = KindSpec(
            root = true, fan = floatArrayOf(460f, 300f, 1400f, 0.15f), side0 = 420f, side1 = 520f, late = 360f,
            first = 200f, v = 5400f, slow = 0.04f, back = 0.1f, rag = 0.62f, edge = 280f, head = 0.9f, tail = 440f,
            glow = 1f, stay = 860f, wait = 0.12f, field = 9.6f, light = 7.8f, far = 0.84f, turn = 0.12f,
            fin0 = 0.34f, fin1 = 0.85f, clear0 = 0.13f, clear1 = 0.265f, calm = 300f, gain = 1.3f, lines = 0.85f,
            whirl = 0f, wall = 1,
        )
        private val KIND_OPEN = KindSpec(
            root = false, fan = floatArrayOf(1500f, 1080f, 1400f, 0.5f), side0 = 430f, side1 = 90f, late = 170f,
            first = 40f, v = 4800f, slow = 0.04f, back = 0.85f, rag = 0.60f, edge = 300f, head = 0.85f, tail = 380f,
            glow = 1f, stay = 760f, wait = 0.16f, field = 8.2f, light = 7.0f, far = 0.86f, turn = 0.055f,
            fin0 = 0.31f, fin1 = 0.80f, clear0 = 0.13f, clear1 = 0.265f, calm = 300f, gain = 1.35f, lines = 1.1f,
            whirl = 4f, wall = 0, hold = 420f, line = -0.11f, tide = 700f, gate = floatArrayOf(260f, 620f),
        )
        private val KIND_BACK = KindSpec(
            root = false, fan = floatArrayOf(1200f, 840f, 1100f, 0.42f), side0 = 430f, side1 = 120f, late = 200f,
            first = 200f, v = 4600f, slow = 0.04f, back = 0.95f, rag = 0.40f, edge = 240f, head = 0.8f, tail = 380f,
            glow = 1f, stay = 700f, wait = 0.15f, field = 9.0f, light = 7.8f, far = 0.84f, turn = 0.07f,
            fin0 = 0.26f, fin1 = 0.76f, clear0 = 0.17f, clear1 = 0.30f, calm = 320f, gain = 1.3f, lines = 1f,
            whirl = -4f, wall = 2, hold = 200f, line = -0.15f, two = -0.09f, tide = 90f, gate = floatArrayOf(260f, 620f),
        )
        private val KIND_DRIFT = KindSpec(
            root = false, fan = floatArrayOf(0f, 0f, 0f, 0f), side0 = 1f, side1 = 1f, late = 0f, first = 0f,
            v = 0f, slow = 0.05f, back = 0f, rag = 0f, edge = 100f, head = 0f, tail = 100f, glow = 0f, stay = 100f,
            wait = 0f, field = 4.2f, light = 4.2f, far = 0.85f, turn = 0.1f, fin0 = 0.55f, fin1 = 0.90f,
            clear0 = 0.13f, clear1 = 0.265f, calm = 300f, gain = 1f, lines = 1f, whirl = 0f, wall = 0,
        )

        private fun kindSpec(kind: FlowKind): KindSpec = when (kind) {
            FlowKind.DOWN -> KIND_DOWN
            FlowKind.UP -> KIND_UP
            FlowKind.OPEN -> KIND_OPEN
            FlowKind.BACK -> KIND_BACK
            FlowKind.DRIFT -> KIND_DRIFT
        }

        private fun fillGustPath(kind: FlowKind, x: Float, y: Float, r: FloatArray, s: FloatArray, out: FloatArray) {
            when (kind) {
                FlowKind.DOWN -> {
                    out[0] = x - 280f; out[1] = y - 40f; out[2] = x + 640f; out[3] = y - 10f
                    out[4] = r[4]; out[5] = r[5]; out[6] = r[6]; out[7] = r[7]
                }
                FlowKind.UP -> {
                    out[0] = x - 300f; out[1] = y + 90f; out[2] = x + 430f; out[3] = y - 70f
                    out[4] = mix(r[4], 1420f, 0.6f); out[5] = -330f; out[6] = r[6]; out[7] = r[7]
                }
                FlowKind.OPEN -> {
                    out[0] = x - 1350f; out[1] = y + 430f; out[2] = x - 420f; out[3] = y - 60f
                    out[4] = x + 480f; out[5] = y + 40f; out[6] = x + 1500f; out[7] = y - 400f
                }
                FlowKind.BACK -> {
                    out[0] = s[0] - 1000f; out[1] = s[1] + 330f; out[2] = s[0] + 60f; out[3] = s[1] - 90f
                    out[4] = x + 420f; out[5] = y + 330f; out[6] = r[6]; out[7] = mix(r[7], y + 60f, 0.4f)
                }
                FlowKind.DRIFT -> for (i in 0 until 8) out[i] = r[i]
            }
        }

        // Exact scene compositions from flow-core.js section 1.
        private val HOME_BASE = FormSpec(
            path = floatArrayOf(330f, 900f, 1010f, 800f, 1330f, 190f, 2230f, 330f),
            width = floatArrayOf(2100f, 600f, 1900f, 0.62f),
            sway = floatArrayOf(46f, 2.2f),
            bends = floatArrayOf(0.40f, 1.2f, 0.26f, 4.1f, 0.16f, 2.0f),
            waves = floatArrayOf(46f, 70f, 900f, 1.0f, 30f, 10f, 620f, 3.0f),
            part = floatArrayOf(0f, 0.5f, 0.2f, 0f),
            lanes = floatArrayOf(0.10f, 0.018f, -0.17f, 0.012f),
            light = floatArrayOf(1610f, 330f, 420f, 230f, -14f, 1f, 1220f, 600f, 340f, 130f, -34f, 0.5f, 1890f, 380f, 230f, 320f, 0f, 0.75f),
            two = floatArrayOf(0.12f, 0.13f), gain = 1.5f,
        )
        private val HOME_SPEC = SceneSpec(
            base = HOME_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(820f, 1120f, 1540f, 800f, 1390f, 300f, 1830f, -230f),
                    width = floatArrayOf(1500f, 520f, 1500f, 0.56f),
                    sway = floatArrayOf(40f, 4.0f),
                    bends = floatArrayOf(0.40f, 2.6f, 0.26f, 0.6f, 0.16f, 3.4f),
                    waves = floatArrayOf(60f, 100f, 1000f, 2.2f, 26f, 20f, 560f, 0.5f),
                    part = HOME_BASE.part,
                    lanes = floatArrayOf(-0.08f, 0.016f, 0.2f, 0.02f),
                    light = floatArrayOf(1540f, 430f, 430f, 210f, -66f, 1f, 1740f, 180f, 330f, 150f, -52f, 0.75f, 1370f, 720f, 260f, 100f, -34f, 0.55f),
                    two = floatArrayOf(-0.10f, 0.13f), gain = 1.5f,
                ),
                FormSpec(
                    path = floatArrayOf(620f, 1020f, 1240f, 640f, 1560f, 330f, 2330f, 480f),
                    width = floatArrayOf(1300f, 560f, 1500f, 0.36f),
                    sway = floatArrayOf(30f, 1.0f),
                    bends = floatArrayOf(0.34f, 5.2f, 0.22f, 2.0f, 0.14f, 0.8f),
                    waves = floatArrayOf(44f, 95f, 1100f, 0.4f, 22f, 10f, 640f, 2.0f),
                    part = floatArrayOf(175f, 0.60f, 0.23f, 0f),
                    lanes = floatArrayOf(0.26f, 0.014f, -0.24f, 0.02f),
                    light = floatArrayOf(1480f, 430f, 400f, 220f, -22f, 1f, 1880f, 400f, 240f, 330f, 0f, 0.7f, 1240f, 640f, 260f, 120f, -36f, 0.8f),
                    two = floatArrayOf(0.17f, 0.14f), gain = 1.95f,
                ),
            ),
            text = floatArrayOf(600f, 36f, 1040f, 112f, 0.7f, 1700f, 36f, 1900f, 108f, 0.9f, 600f, 330f, 1190f, 588f, 0.7f, 600f, 800f, 1960f, 1060f, 0.4f),
            soft = 150f, lines = 1f, thick = 1f, varyPath = 60f, varySway = 26f, varyPhase = 0.9f, varyWidth = 0.2f, varyLight = 45f,
        )

        private val ROWS_BASE = FormSpec(
            path = floatArrayOf(420f, 1010f, 980f, 760f, 1420f, 1080f, 2220f, 880f),
            width = floatArrayOf(520f, 210f, 460f, 0.52f),
            sway = floatArrayOf(14f, 0.6f),
            bends = floatArrayOf(0.42f, 0.9f, 0.26f, 3.1f, 0.14f, 5.0f),
            waves = floatArrayOf(22f, 60f, 800f, 0.4f, 12f, 0f, 520f, 2.0f),
            part = floatArrayOf(0f, 0.5f, 0.2f, 0f),
            lanes = floatArrayOf(0.12f, 0.02f, -0.2f, 0.015f),
            light = floatArrayOf(1330f, 920f, 520f, 66f, 2f, 1f, 1720f, 980f, 280f, 84f, -8f, 1f, 880f, 905f, 260f, 52f, -4f, 0.8f),
            two = floatArrayOf(0.10f, 0.13f), gain = 1.7f,
        )
        private val ROWS_SPEC = SceneSpec(
            base = ROWS_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(860f, 1260f, 1180f, 820f, 1560f, 900f, 2200f, 1010f),
                    width = floatArrayOf(620f, 230f, 420f, 0.5f),
                    sway = ROWS_BASE.sway, bends = ROWS_BASE.bends, waves = ROWS_BASE.waves, part = ROWS_BASE.part, lanes = ROWS_BASE.lanes,
                    light = floatArrayOf(1420f, 922f, 460f, 66f, 3f, 1f, 1760f, 960f, 260f, 90f, 6f, 1f, 1080f, 960f, 200f, 70f, -30f, 0.7f),
                    two = floatArrayOf(-0.12f, 0.13f), gain = 1.7f,
                ),
            ),
            text = floatArrayOf(600f, 30f, 1980f, 830f, 0.4f, 600f, 990f, 1400f, 1036f, 0.5f, 600f, 30f, 1980f, 830f, 0.4f, 600f, 30f, 1980f, 830f, 0.4f),
            soft = 44f, lines = 1f, thick = 1f, varyPath = 24f, varySway = 10f, varyPhase = 1.1f, varyWidth = 0.2f, varyLight = 24f,
        )

        private val LIST_BASE = FormSpec(
            path = floatArrayOf(300f, 965f, 1580f, 1120f, 1980f, 1090f, 1860f, -120f),
            width = floatArrayOf(440f, 340f, 400f, 0.60f),
            sway = floatArrayOf(20f, 0.4f),
            bends = floatArrayOf(0.40f, 0.3f, 0.24f, 1.7f, 0.12f, 0.5f),
            waves = floatArrayOf(16f, 20f, 760f, 0.3f, 10f, 80f, 420f, 1.0f),
            part = floatArrayOf(0f, 0.5f, 0.2f, 0f),
            lanes = floatArrayOf(0.10f, 0.03f, -0.16f, 0.02f),
            light = floatArrayOf(1290f, 1024f, 760f, 118f, 0f, 1f, 1870f, 740f, 106f, 600f, 0f, 1f, 1780f, 1016f, 260f, 124f, -24f, 1f),
            two = floatArrayOf(-0.10f, 0.12f), gain = 2.9f,
        )
        private val LIST_FORMS = arrayOf(
            FormSpec(
                path = floatArrayOf(430f, 940f, 980f, 1140f, 1630f, 1010f, 2100f, 800f),
                width = floatArrayOf(500f, 350f, 500f, 0.56f),
                sway = LIST_BASE.sway,
                bends = floatArrayOf(0.42f, 2.8f, 0.24f, 0.2f, 0.12f, 3.0f),
                waves = LIST_BASE.waves, part = LIST_BASE.part, lanes = LIST_BASE.lanes,
                light = floatArrayOf(1250f, 1020f, 650f, 112f, 0f, 1f, 1780f, 970f, 270f, 140f, -4f, 1f, 1900f, 850f, 50f, 230f, 0f, 0.8f),
                two = floatArrayOf(0.08f, 0.13f), gain = 2.9f,
            ),
            FormSpec(
                path = floatArrayOf(760f, 1080f, 1670f, 990f, 1900f, 1050f, 1860f, -160f),
                width = floatArrayOf(560f, 360f, 420f, 0.46f),
                sway = LIST_BASE.sway,
                bends = floatArrayOf(0.40f, 4.6f, 0.24f, 1.1f, 0.12f, 2.2f),
                waves = LIST_BASE.waves, part = LIST_BASE.part, lanes = LIST_BASE.lanes,
                light = floatArrayOf(1760f, 1034f, 320f, 104f, -14f, 1f, 1868f, 640f, 104f, 560f, 0f, 1f, 1360f, 1024f, 500f, 110f, 0f, 0.9f),
                two = floatArrayOf(0.02f, 0.12f), gain = 2.9f,
            ),
        )
        private val LIST_SPEC = SceneSpec(
            base = LIST_BASE, forms = LIST_FORMS,
            text = floatArrayOf(600f, 30f, 1856f, 972f, 0.5f, 600f, 992f, 1616f, 1030f, 1f, 600f, 30f, 1856f, 972f, 0.5f, 600f, 30f, 1856f, 972f, 0.5f),
            soft = 44f, lines = 1.3f, thick = 1.08f, varyPath = 18f, varySway = 6f, varyPhase = 1.1f, varyWidth = 0.16f, varyLight = 26f,
        )
        private val GUIDE_SPEC = SceneSpec(
            base = LIST_BASE, forms = LIST_FORMS,
            text = floatArrayOf(600f, 30f, 1856f, 972f, 0.5f, 600f, 992f, 1616f, 1030f, 1f, 600f, 30f, 1856f, 972f, 0.5f, 600f, 916f, 1800f, 998f, 0.04f),
            soft = 44f, lines = 1.3f, thick = 1.08f, varyPath = 18f, varySway = 6f, varyPhase = 1.1f, varyWidth = 0.16f, varyLight = 26f,
        )

        private val LIVE_BASE = FormSpec(
            path = floatArrayOf(420f, 1010f, 980f, 420f, 1190f, 1120f, 2160f, 800f),
            width = floatArrayOf(1500f, 460f, 1400f, 0.47f),
            sway = floatArrayOf(30f, 1.0f),
            bends = floatArrayOf(0.38f, 3.6f, 0.24f, 0.4f, 0.14f, 3.0f),
            waves = floatArrayOf(44f, 80f, 1000f, 0.2f, 20f, 10f, 560f, 1.4f),
            part = floatArrayOf(0f, 0.5f, 0.2f, 0f),
            lanes = floatArrayOf(0.14f, 0.018f, -0.12f, 0.02f),
            light = floatArrayOf(1090f, 755f, 430f, 170f, 14f, 1f, 1620f, 870f, 350f, 110f, 0f, 0.65f, 740f, 810f, 220f, 160f, 0f, 0.5f),
            two = floatArrayOf(0.10f, 0.12f), gain = 1.25f,
        )
        private val LIVE_SPEC = SceneSpec(
            base = LIVE_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(330f, 1190f, 820f, 470f, 1240f, 560f, 2150f, 1130f),
                    width = floatArrayOf(1300f, 440f, 1300f, 0.52f),
                    sway = floatArrayOf(26f, 3.2f),
                    bends = floatArrayOf(0.40f, 0.8f, 0.24f, 2.9f, 0.15f, 5.0f),
                    waves = floatArrayOf(40f, 60f, 1100f, 2.0f, 24f, 0f, 600f, 0.4f),
                    part = LIVE_BASE.part, lanes = LIVE_BASE.lanes,
                    light = floatArrayOf(1060f, 720f, 400f, 170f, 4f, 1f, 1520f, 880f, 340f, 120f, 22f, 0.65f, 760f, 860f, 220f, 140f, -40f, 0.6f),
                    two = floatArrayOf(-0.12f, 0.12f), gain = 1.25f,
                ),
                FormSpec(
                    path = floatArrayOf(500f, 700f, 900f, 980f, 1500f, 560f, 2230f, 940f),
                    width = floatArrayOf(1100f, 520f, 1500f, 0.40f),
                    sway = floatArrayOf(30f, 0.3f),
                    bends = floatArrayOf(0.38f, 4.4f, 0.24f, 1.6f, 0.14f, 0.2f),
                    waves = floatArrayOf(50f, 95f, 950f, 1.2f, 20f, 20f, 520f, 2.6f),
                    part = floatArrayOf(90f, 0.47f, 0.16f, 0f), lanes = LIVE_BASE.lanes,
                    light = floatArrayOf(1080f, 790f, 430f, 170f, 0f, 1f, 1600f, 860f, 340f, 110f, 8f, 0.7f, 740f, 800f, 200f, 120f, 0f, 0.5f),
                    two = floatArrayOf(0.18f, 0.12f), gain = 1.25f,
                ),
            ),
            text = floatArrayOf(600f, 30f, 1870f, 500f, 0.35f, 1480f, 340f, 1880f, 720f, 0.4f, 600f, 992f, 1560f, 1036f, 0.6f, 600f, 30f, 1870f, 500f, 0.35f),
            soft = 150f, lines = 1f, thick = 1f, varyPath = 50f, varySway = 18f, varyPhase = 1.0f, varyWidth = 0.2f, varyLight = 45f,
        )

        private val FILM_BASE = FormSpec(
            path = floatArrayOf(-420f, 720f, 240f, 420f, 980f, 420f, 2250f, -120f),
            width = floatArrayOf(1250f, 840f, 1050f, 0.60f),
            sway = floatArrayOf(10f, 0.5f),
            bends = floatArrayOf(0.36f, 0.4f, 0.22f, 2.6f, 0.13f, 4.4f),
            waves = floatArrayOf(24f, 75f, 1100f, 0.3f, 14f, 0f, 640f, 1.0f),
            part = floatArrayOf(345f, 0.357f, 0.20f, 0f),
            lanes = floatArrayOf(-0.13f, 0.02f, 0.2f, 0.014f),
            light = floatArrayOf(330f, 110f, 480f, 170f, -6f, 1f, 1180f, 74f, 600f, 112f, -8f, 0.85f, 76f, 560f, 136f, 440f, 0f, 0.9f),
            two = floatArrayOf(-0.24f, 0.13f), gain = 1.55f,
        )
        private val FILM_SPEC = SceneSpec(
            base = FILM_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(-160f, -330f, 10f, 480f, 190f, 860f, 560f, 1640f),
                    width = floatArrayOf(900f, 560f, 1300f, 0.46f),
                    sway = floatArrayOf(10f, 2.0f),
                    bends = floatArrayOf(0.38f, 3.0f, 0.22f, 0.8f, 0.13f, 1.6f),
                    waves = floatArrayOf(26f, 40f, 1000f, 1.6f, 12f, 90f, 520f, 0.2f),
                    part = floatArrayOf(0f, 0.5f, 0.2f, 0f), lanes = FILM_BASE.lanes,
                    light = floatArrayOf(250f, 950f, 300f, 200f, 24f, 1f, 84f, 480f, 126f, 520f, 0f, 1f, 330f, 70f, 330f, 100f, 0f, 0.5f),
                    two = floatArrayOf(0.18f, 0.13f), gain = 1.55f,
                ),
                FormSpec(
                    path = floatArrayOf(-300f, 240f, 420f, 640f, 1020f, -60f, 2280f, 190f),
                    width = floatArrayOf(1300f, 680f, 1200f, 0.66f),
                    sway = floatArrayOf(12f, 3.4f),
                    bends = floatArrayOf(0.38f, 5.4f, 0.22f, 4.0f, 0.13f, 0.4f),
                    waves = floatArrayOf(30f, 85f, 1200f, 2.4f, 14f, 10f, 600f, 0.6f),
                    part = floatArrayOf(330f, 0.35f, 0.20f, 0.05f), lanes = FILM_BASE.lanes,
                    light = floatArrayOf(1420f, 86f, 600f, 126f, 3f, 1f, 380f, 104f, 480f, 126f, 8f, 0.9f, 70f, 540f, 116f, 440f, 0f, 0.65f),
                    two = floatArrayOf(-0.12f, 0.13f), gain = 1.55f,
                ),
            ),
            text = floatArrayOf(596f, 236f, 1860f, 1050f, 0.4f, 596f, 236f, 1240f, 520f, 0.3f, 596f, 500f, 1860f, 860f, 0.3f, 596f, 990f, 1130f, 1040f, 0.4f),
            soft = 120f, lines = 1f, thick = 1f, varyPath = 34f, varySway = 14f, varyPhase = 1.0f, varyWidth = 0.16f, varyLight = 40f,
        )

        private val SERIES_BASE = FormSpec(
            path = floatArrayOf(250f, -420f, 400f, 160f, 300f, 800f, 620f, 1500f),
            width = floatArrayOf(1700f, 800f, 1500f, 0.60f),
            sway = floatArrayOf(14f, 2.0f),
            bends = floatArrayOf(0.36f, 3.0f, 0.22f, 0.8f, 0.13f, 1.6f),
            waves = floatArrayOf(24f, 20f, 1000f, 0.6f, 14f, 90f, 560f, 1.2f),
            part = floatArrayOf(262f, 0.47f, 0.21f, 0f),
            lanes = floatArrayOf(-0.15f, 0.02f, 0.2f, 0.014f),
            light = floatArrayOf(250f, 985f, 260f, 220f, 24f, 1f, 84f, 500f, 126f, 470f, 0f, 1f, 170f, 40f, 260f, 160f, 0f, 0.8f),
            two = floatArrayOf(0.18f, 0.13f), gain = 1.35f,
        )
        private val SERIES_SPEC = SceneSpec(
            base = SERIES_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(640f, -380f, 160f, 200f, 420f, 760f, 150f, 1480f),
                    width = floatArrayOf(1300f, 740f, 1500f, 0.55f),
                    sway = floatArrayOf(14f, 4.0f),
                    bends = floatArrayOf(0.38f, 5.0f, 0.22f, 2.4f, 0.13f, 3.2f),
                    waves = SERIES_BASE.waves, part = floatArrayOf(262f, 0.50f, 0.21f, 0f), lanes = SERIES_BASE.lanes,
                    light = floatArrayOf(90f, 330f, 140f, 440f, 0f, 1f, 210f, 960f, 250f, 220f, -10f, 0.9f, 260f, 50f, 260f, 140f, -20f, 0.85f),
                    two = floatArrayOf(-0.14f, 0.13f), gain = 1.35f,
                ),
            ),
            text = floatArrayOf(610f, 36f, 1240f, 200f, 0.4f, 610f, 210f, 1900f, 420f, 0.3f, 610f, 470f, 1900f, 960f, 0.3f, 610f, 980f, 1200f, 1040f, 0.4f),
            soft = 90f, lines = 1f, thick = 1f, varyPath = 34f, varySway = 14f, varyPhase = 1.0f, varyWidth = 0.16f, varyLight = 30f,
        )

        private val PROFILES_BASE = FormSpec(
            path = floatArrayOf(-260f, 1010f, 560f, 1130f, 1120f, 760f, 2200f, 1120f),
            width = floatArrayOf(900f, 460f, 1300f, 0.44f),
            sway = floatArrayOf(30f, 0.8f),
            bends = floatArrayOf(0.40f, 2.4f, 0.24f, 5.0f, 0.14f, 1.0f),
            waves = floatArrayOf(40f, 85f, 1300f, 0.6f, 22f, 10f, 700f, 2.0f),
            part = floatArrayOf(0f, 0.5f, 0.3f, 0f),
            lanes = floatArrayOf(0.12f, 0.02f, -0.14f, 0.015f),
            light = floatArrayOf(360f, 955f, 470f, 140f, 8f, 1f, 1560f, 925f, 460f, 140f, 14f, 0.95f, 960f, 1010f, 440f, 86f, -8f, 0.75f),
            two = floatArrayOf(0.27f, 0.14f), gain = 1.4f,
        )
        private val PROFILES_SPEC = SceneSpec(
            base = PROFILES_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(-260f, 520f, 420f, 1210f, 1420f, 1190f, 2200f, 380f),
                    width = floatArrayOf(1500f, 640f, 1500f, 0.46f),
                    sway = floatArrayOf(40f, 2.0f),
                    bends = floatArrayOf(0.40f, 0.6f, 0.24f, 2.2f, 0.14f, 4.0f),
                    waves = floatArrayOf(30f, 60f, 1300f, 1.0f, 20f, 0f, 700f, 0.3f),
                    part = PROFILES_BASE.part, lanes = PROFILES_BASE.lanes,
                    light = floatArrayOf(960f, 1030f, 720f, 124f, 0f, 1f, 230f, 900f, 420f, 180f, 36f, 0.85f, 1690f, 880f, 420f, 180f, -36f, 0.85f),
                    two = floatArrayOf(-0.12f, 0.13f), gain = 1.4f,
                ),
                FormSpec(
                    path = floatArrayOf(1010f, -460f, 960f, 0f, 930f, 560f, 900f, 1420f),
                    width = floatArrayOf(1300f, 1700f, 2900f, 0.30f),
                    sway = floatArrayOf(40f, 4.2f),
                    bends = floatArrayOf(0.42f, 5.0f, 0.24f, 1.4f, 0.12f, 3.0f),
                    waves = floatArrayOf(40f, 10f, 1200f, 0.4f, 24f, 90f, 700f, 2.0f),
                    part = floatArrayOf(350f, 0.60f, 0.36f, 0f), lanes = PROFILES_BASE.lanes,
                    light = floatArrayOf(380f, 110f, 350f, 170f, -24f, 1f, 255f, 430f, 210f, 400f, 14f, 0.85f, 1660f, 380f, 220f, 440f, -14f, 0.8f),
                    two = floatArrayOf(0.24f, 0.14f), gain = 1.4f,
                ),
            ),
            text = floatArrayOf(570f, 310f, 1340f, 790f, 0.35f, 570f, 310f, 1340f, 790f, 0.35f, 780f, 310f, 1140f, 390f, 0.3f, 600f, 690f, 1330f, 780f, 0.3f),
            soft = 150f, lines = 1f, thick = 1.05f, varyPath = 80f, varySway = 30f, varyPhase = 1.0f, varyWidth = 0.16f, varyLight = 50f,
        )

        private val PLAYER_BASE = FormSpec(
            path = floatArrayOf(74f, 480f, 10f, 1240f, 700f, 1090f, 2010f, 985f),
            width = floatArrayOf(190f, 100f, 330f, 0.42f),
            sway = floatArrayOf(5f, 1.4f),
            bends = floatArrayOf(0.34f, 1.0f, 0.20f, 3.0f, 0.10f, 2.0f),
            waves = floatArrayOf(10f, 10f, 700f, 0.3f, 6f, 0f, 900f, 0f),
            part = floatArrayOf(0f, 0.5f, 0.2f, 0f),
            lanes = floatArrayOf(0.13f, 0.03f, -0.16f, 0.03f),
            light = floatArrayOf(76f, 900f, 140f, 280f, -10f, 1f, 700f, 1066f, 700f, 40f, 0f, 0.9f, 1720f, 1012f, 450f, 116f, -7f, 1f),
            two = floatArrayOf(0.05f, 0.12f), gain = 3.9f,
        )
        private val PLAYER_SPEC = SceneSpec(
            base = PLAYER_BASE,
            forms = arrayOf(
                FormSpec(
                    path = floatArrayOf(-90f, 620f, 20f, 1190f, 900f, 1000f, 2010f, 1075f),
                    width = floatArrayOf(210f, 100f, 260f, 0.4f),
                    sway = PLAYER_BASE.sway,
                    bends = floatArrayOf(0.34f, 2.6f, 0.20f, 0.8f, 0.10f, 4.0f),
                    waves = PLAYER_BASE.waves, part = PLAYER_BASE.part, lanes = PLAYER_BASE.lanes,
                    light = floatArrayOf(70f, 930f, 110f, 230f, -16f, 1f, 700f, 1066f, 700f, 40f, 0f, 0.8f, 1660f, 1026f, 450f, 100f, 5f, 1f),
                    two = floatArrayOf(-0.06f, 0.12f), gain = 3.9f,
                ),
            ),
            text = floatArrayOf(172f, 766f, 1772f, 972f, 0.5f, 172f, 960f, 1384f, 1044f, 0.34f, 1480f, 744f, 1980f, 880f, 0.1f, 172f, 960f, 1384f, 1044f, 0.34f),
            soft = 30f, lines = 0.9f, thick = 1.25f, varyPath = 8f, varySway = 3f, varyPhase = 0.9f, varyWidth = 0.14f, varyLight = 14f,
        )

        private fun sceneSpec(scene: FlowScene): SceneSpec = when (scene) {
            FlowScene.HOME -> HOME_SPEC
            FlowScene.ROWS -> ROWS_SPEC
            FlowScene.LIST -> LIST_SPEC
            FlowScene.GUIDE -> GUIDE_SPEC
            FlowScene.LIVE -> LIVE_SPEC
            FlowScene.FILM -> FILM_SPEC
            FlowScene.SERIES -> SERIES_SPEC
            FlowScene.PROFILES -> PROFILES_SPEC
            FlowScene.PLAYER -> PLAYER_SPEC
        }

        /** Fills [out] (88 floats) for [scene] and [seed] (choosing form and deterministic variation). */
        fun numbersOf(
            scene: FlowScene,
            seed: Int,
            isLight: Boolean,
            strength: LookStrength,
            linesKnob: Float,
            out: FloatArray,
        ) {
            val sc = sceneSpec(scene)
            val totalForms = sc.forms.size + 1
            val formIdx = ((seed % totalForms) + totalForms) % totalForms
            val f = if (formIdx == 0) sc.base else sc.forms[formIdx - 1]
            val rnd = FlowRandom(seed * 7919 + 101)
            val k = if (seed != 0) 1f else 0f
            fun j(q: Float) = (rnd.next() * 2f - 1f) * q * k

            val tThick = if (isLight) 0.86f else 1f
            val tShade = if (isLight) 0.30f else 0.55f
            val tGather = if (isLight) 0.55f else 0.78f
            val tDeep = if (isLight) 0.34f else 1f
            val tLimit = if (isLight) 0.125f else 0.235f

            val bodyLines = when (strength) {
                LookStrength.CALM -> 0.86f
                LookStrength.NORMAL -> 1f
                LookStrength.STRONG -> 1.24f
            }
            val bodyThick = when (strength) {
                LookStrength.CALM -> 0.97f
                LookStrength.NORMAL -> 1f
                LookStrength.STRONG -> 1.12f
            }

            val dx = j(sc.varyPath)
            val dy = j(sc.varyPath * 0.45f)
            val b1 = j(sc.varyPath)
            val b2 = j(sc.varyPath)
            for (i in 0 until 4) {
                out[i * 2] = f.path[i * 2] + dx * 0.5f
                out[i * 2 + 1] = f.path[i * 2 + 1] + dy + if (i == 1) b1 * 0.8f else if (i == 2) b2 * 0.8f else 0f
            }
            out[8] = f.width[0] * (1f + j(sc.varyWidth))
            out[9] = f.width[1] * (1f + j(sc.varyWidth) * 0.8f)
            out[10] = f.width[2] * (1f + j(sc.varyWidth))
            out[11] = f.width[3] + j(0.055f)
            out[12] = f.sway[0] + j(sc.varySway)
            out[13] = f.sway[1] + j(sc.varyPhase)

            var bendSum = 0f
            for (i in 0 until 3) {
                val a = f.bends[i * 2] * (1f + j(0.35f))
                bendSum += a
                out[14 + i * 2] = a
                out[15 + i * 2] = f.bends[i * 2 + 1] + j(sc.varyPhase)
            }
            // Guarantee sum of bends stays under 0.93 so lines can never cross or fold.
            if (bendSum > 0.93f) {
                val scale = 0.93f / bendSum
                for (i in 0 until 3) out[14 + i * 2] *= scale
            }

            for (i in 0 until 4) out[20 + i] = f.part[i]
            for (i in 0 until 2) {
                val q = if (i == 0) I_SHEAR_0 else I_SHEAR_1
                val wOff = i * 4
                out[q] = f.waves[wOff] * (1f + j(0.3f))
                out[q + 1] = (f.waves[wOff + 1] + j(9f)) * RAD
                out[q + 2] = f.waves[wOff + 2] * (1f + j(0.12f))
                out[q + 3] = f.waves[wOff + 3] + j(sc.varyPhase)
            }
            for (i in 0 until 3) {
                val q = I_LIGHT_0 + i * 6
                val lOff = i * 6
                val ry = f.light[lOff + 3]
                out[q] = f.light[lOff] + j(sc.varyLight)
                out[q + 1] = f.light[lOff + 1] + j(sc.varyLight * min(1f, ry / 200f))
                out[q + 2] = f.light[lOff + 2] * (1f + j(0.16f))
                out[q + 3] = ry * (1f + j(0.12f))
                out[q + 4] = f.light[lOff + 4] * RAD
                out[q + 5] = f.light[lOff + 5] * (1f + if (i > 0) j(0.35f) else 0f)
            }
            for (i in 0 until 2) {
                out[I_LANE + i * 2] = f.lanes[i * 2] + j(0.05f)
                out[I_LANE + i * 2 + 1] = f.lanes[i * 2 + 1] * (1f + j(0.3f))
            }
            out[I_TWO] = f.two[0] + j(0.10f)
            out[I_TWO + 1] = f.two[1] * (1f + j(0.15f))
            out[I_BRIGHT] = 0.37f + rnd.next() * k
            out[I_SOFT] = sc.soft
            out[I_LINES] = sc.lines * linesKnob * bodyLines
            out[I_THICK] = sc.thick * tThick * bodyThick
            out[I_GAIN] = f.gain
            out[I_SHADE] = tShade
            out[I_GATHER] = tGather
            out[I_DEEP] = tDeep
            for (i in 0 until 4) {
                val tOff = i * 5
                for (c in 0 until 4) out[I_TEXT_0 + i * 4 + c] = sc.text[tOff + c]
                out[I_LIMIT + i] = sc.text[tOff + 4] * tLimit
            }
            out[I_WHIRL] = 0f
        }

        /**
         * Builds the static non-crossing Flow line field once (same lines for every screen, ~19k points).
         * Matches flow-core.js `linesOf(11)` verbatim.
         */
        fun buildMesh(seed: Int = 11): FlowMesh {
            val rnd = FlowRandom(seed)
            fun bits(i: Int): Float {
                var q = 0
                for (b in 0 until 10) if ((i shr b) and 1 != 0) q = q or (512 shr b)
                return q / 1024f
            }

            class LineDef(
                val kind: Int,
                val c: Float,
                val strand: Float,
                val ua: Float,
                val ub: Float,
                val light: Float,
                val w: Float,
                val rank: Float,
                val r: Float,
                val wave: Float,
                val phase: Float,
                val a: Float,
                val loose: Float,
                val z: Float,
                val n: Int,
            )

            val list = ArrayList<LineDef>(1300)
            fun add(
                kind: Int,
                c: Float,
                len: Float,
                at: Float,
                light: Float,
                w: Float,
                rank: Float,
                a: Float,
                strand: Float = rnd.next(),
                phase: Float = rnd.next(),
                loose: Float = 0f,
            ) {
                val from = -0.03f + (1.06f - len) * at
                val r = rnd.next()
                val r1 = rnd.next()
                val r2 = rnd.next()
                val wave = 700f + 1100f * r1 * r1 + 260f * r2
                val lay = when (kind) { 0 -> 0f; 1 -> 1f; 2 -> 2f; else -> 1.4f }
                val z = lay * 0.5f + light * 0.7f + r * 0.5f
                val ub = from + len
                val n = max(4, ceil((ub - from) * (if (kind != 0) 46f else 30f)).toInt())
                list.add(LineDef(kind, c, strand, from, ub, light, w, rank, r, wave, phase, a, loose, z, n))
            }

            // 1. Deep soft lines
            val nd = 220
            for (i in 0 until nd) {
                val c = (i + 0.5f + 0.7f * (rnd.next() - 0.5f)) / nd - 0.5f
                val len = 0.5f + 0.55f * rnd.next()
                val at = rnd.next()
                val light = 0.20f + 0.16f * rnd.next()
                val rw = rnd.next()
                add(0, c, len, at, light, 2.6f + 3.4f * rw * rw, 0.55f * bits(i), 0.62f)
            }
            // 2. Strands that share their light
            var c = -0.5f
            var n = 0
            while (c < 0.5f) {
                val rk1 = rnd.next()
                val rk2 = rnd.next()
                val k = 3 + floor(5f * rk1 + 11f * rk2 * rk2).toInt()
                val gap = (0.75f + 0.7f * rnd.next()) / 470f
                val st = rnd.next()
                val len = 0.34f + 0.6f * rnd.next()
                val at = rnd.next()
                val ph = rnd.next()
                val dark = rnd.next() < 0.24f
                val li = if (dark) 0.11f + 0.08f * rnd.next() else 0.37f + 0.31f * rnd.next()
                for (i in 0 until k) {
                    if (c >= 0.5f) break
                    val u = if (k > 1) i / (k - 1f) * 2f - 1f else 0f
                    val lLen = (len * (0.62f + 0.6f * rnd.next())).coerceIn(0.1f, 1.05f)
                    val lAt = (at + (rnd.next() - 0.5f) * 0.35f).coerceIn(0f, 1f)
                    val lLight = li * (1f - 0.28f * u * u) * (0.72f + 0.5f * rnd.next())
                    val lW = if (dark) {
                        1.7f + 1.1f * rnd.next()
                    } else {
                        val rw = rnd.next()
                        0.82f + 0.62f * rw * rw + 0.22f * rnd.next()
                    }
                    val lPh = (ph + 0.10f * (rnd.next() - 0.5f) + 1f) % 1f
                    add(1, c, lLen, lAt, lLight, lW, 0.10f + 0.90f * bits((n++) and 1023), if (dark) 0.74f else 0.84f, st, lPh)
                    c += gap * (0.72f + 0.56f * rnd.next())
                }
                val rg = rnd.next()
                c += gap * (1.2f + 4.2f * rg * rg)
            }
            // 3. Single bright lines
            val nb = 110
            for (i in 0 until nb) {
                val lc = (i + 0.1f + 0.8f * rnd.next()) / nb - 0.5f
                val len = 0.30f + 0.62f * rnd.next()
                val at = rnd.next()
                val rl = rnd.next()
                val light = 0.62f + 0.34f * rl * rl
                val w = 0.92f + 0.5f * rnd.next()
                val loose = if (i % 9 == 4) (if (rnd.next() < 0.5f) -1f else 1f) * (0.004f + 0.005f * rnd.next()) else 0f
                add(2, lc, len, at, light, w, 0.42f * bits(i), 0.92f, loose = loose)
            }
            // 4. Short hairs
            val nh = 330
            for (i in 0 until nh) {
                val lc = rnd.next() - 0.5f
                val rl = rnd.next()
                val len = 0.06f + 0.20f * rl * rl + 0.04f * rnd.next()
                val at = rnd.next()
                val light = 0.24f + 0.36f * rnd.next()
                val w = 0.66f + 0.24f * rnd.next()
                val rank = 0.25f + 0.75f * rnd.next()
                add(3, lc, len, at, light, w, rank, 0.72f)
            }

            list.sortBy { it.z }
            var totalPts = 0
            for (l in list) totalPts += l.n + 1

            val calc = FloatArray(totalPts * 14)
            val show = FloatArray(totalPts)
            var q = 0
            for (l in list) {
                val len = l.ub - l.ua
                val soft = min(max(len * 2400f, 1f) * 0.42f, 240f) / (len * 2400f)
                val z = abs(l.r * 7.31f + l.strand * 3.7f) % 1f
                val op = if (l.kind == 0) -l.a else l.a
                for (i in 0..l.n) {
                    val a = i.toFloat() / l.n
                    val u = l.ua + len * a
                    val e = smooth(0f, 1f, a / soft) * smooth(0f, 1f, (1f - a) / soft)
                    val f = TAU * (u * 2500f / l.wave + l.phase)
                    val off = q * 14
                    calc[off] = u
                    calc[off + 1] = l.c + l.loose * sin(u * 9f + l.strand * 6f)
                    calc[off + 2] = l.strand
                    calc[off + 3] = a
                    calc[off + 4] = l.light
                    calc[off + 5] = l.w
                    calc[off + 6] = l.rank
                    calc[off + 7] = l.r
                    calc[off + 8] = op
                    calc[off + 9] = e
                    calc[off + 10] = z
                    calc[off + 11] = len
                    calc[off + 12] = cos(f)
                    calc[off + 13] = sin(f)
                    show[q] = ((if (i == 0) 1 else 0) + (if (i == l.n) 2 else 0)).toFloat()
                    q++
                }
            }
            return FlowMesh(calc, show, totalPts, list.size)
        }

        private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    }
}
