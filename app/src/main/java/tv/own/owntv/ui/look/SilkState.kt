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
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/*
 * Pure physics, spline paths, rest poses, transition choreography, and GPU data packing for the live Silk background.
 * Ported from the approved wave-e Silk demo (one thread of light, one veil of cloth that hangs from it).
 *
 * Zero heap allocations inside step() and pack(): every ribbon chain, spline buffer, bloom row span, and upload
 * FloatArray is pre-allocated at construction.
 */

/** Smooth deterministic hash in [-1, 1]. Uses Double internally so large indices stay precise. */
internal fun silkHash(i: Float): Float {
    val s = sin(i.toDouble() * 127.1 + 311.7) * 43758.5453
    return ((s - floor(s)) * 2.0 - 1.0).toFloat()
}

/** Smooth 1D / 2D value noise with single-cell caching for sequential chain traversal. */
internal class SilkAir(private val k: Float) {
    private var ci = Int.MIN_VALUE
    private var cj = Int.MIN_VALUE
    private var a = 0f
    private var b = 0f
    private var c = 0f
    private var d = 0f

    fun n1(x: Float): Float {
        val i = floor(x).toInt()
        val f = x - i
        if (i != ci || cj != Int.MIN_VALUE) {
            val p = k * 57.3f
            ci = i
            cj = Int.MIN_VALUE
            a = silkHash(i + p)
            b = silkHash(i + 1 + p)
        }
        val u = f * f * f * (f * (f * 6f - 15f) + 10f)
        return a + (b - a) * u
    }

    fun n2(x: Float, y: Float): Float {
        val i = floor(x).toInt()
        val j = floor(y).toInt()
        val f = x - i
        val g = y - j
        if (i != ci || j != cj) {
            val p = (k + j * 13.7f) * 57.3f
            val q = (k + (j + 1) * 13.7f) * 57.3f
            ci = i
            cj = j
            a = silkHash(i + p)
            b = silkHash(i + 1 + p)
            c = silkHash(i + q)
            d = silkHash(i + 1 + q)
        }
        val u = f * f * f * (f * (f * 6f - 15f) + 10f)
        val v = g * g * (3f - 2f * g)
        val ab = a + (b - a) * u
        val cd = c + (d - c) * u
        return ab + (cd - ab) * v
    }

    fun reset() {
        ci = Int.MIN_VALUE
        cj = Int.MIN_VALUE
    }
}

/**
 * Evenly spaced arc-length table built from Catmull-Rom control points using pre-allocated scratch buffers.
 * Call [at] and read [gx]/[gy] to sample without allocating.
 */
internal class SilkLine {
    val x = FloatArray(PT)
    val y = FloatArray(PT)
    var n: Int = 0
        private set
    var length: Float = 0f
        private set
    var ex: Float = 1f
        private set
    var ey: Float = 0f
        private set
    var bx: Float = 1f
        private set
    var by: Float = 0f
        private set

    var gx: Float = 0f
        private set
    var gy: Float = 0f
        private set

    /** Builds this arc-length curve from the first [count] control points in [cx]/[cy]. */
    fun make(cx: FloatArray, cy: FloatArray, count: Int, smoothPasses: Int, tx: FloatArray, ty: FloatArray): SilkLine {
        val cn = count.coerceIn(2, 40)
        var m = 0
        val maxM = tx.size - 1
        for (i in 0 until cn - 1) {
            val a = max(i - 1, 0)
            val b = i
            val c = i + 1
            val d = min(i + 2, cn - 1)
            val t1 = segTime(cx, cy, a, b)
            val t2 = t1 + segTime(cx, cy, b, c)
            val t3 = t2 + segTime(cx, cy, c, d)
            for (j in 0 until 20) {
                if (m >= maxM) break
                val t = t1 + (t2 - t1) * (j / 20f)
                tx[m] = evalCatmull(cx[a], cx[b], cx[c], cx[d], t, t1, t2, t3)
                ty[m] = evalCatmull(cy[a], cy[b], cy[c], cy[d], t, t1, t2, t3)
                m++
            }
        }
        tx[m] = cx[cn - 1]
        ty[m] = cy[cn - 1]
        m++

        var k = 1
        var left = 0f
        x[0] = tx[0]
        y[0] = ty[0]
        for (i in 1 until m) {
            val x0 = tx[i - 1]
            val y0 = ty[i - 1]
            val dx = tx[i] - x0
            val dy = ty[i] - y0
            val l = hypot(dx, dy)
            if (l < 1e-5f) continue
            var dist = QS - left
            while (dist <= l && k < PT) {
                val frac = dist / l
                x[k] = x0 + dx * frac
                y[k] = y0 + dy * frac
                k++
                dist += QS
            }
            left = l - (dist - QS)
        }
        if (k < 2) {
            x[1] = cx[cn - 1]
            y[1] = cy[cn - 1]
            k = 2
        }
        n = k
        for (r in 0 until smoothPasses) {
            var px = x[0]
            var py = y[0]
            for (i in 1 until k - 1) {
                val curX = x[i]
                val curY = y[i]
                x[i] = 0.25f * px + 0.5f * curX + 0.25f * x[i + 1]
                y[i] = 0.25f * py + 0.5f * curY + 0.25f * y[i + 1]
                px = curX
                py = curY
            }
        }
        length = (k - 1) * QS
        val e = k - 1
        val ePrev = max(0, e - 3)
        val el = hypot(x[e] - x[ePrev], y[e] - y[ePrev]).let { if (it < 1e-4f) 1f else it }
        ex = (x[e] - x[ePrev]) / el
        ey = (y[e] - y[ePrev]) / el
        val bNext = min(3, e)
        val bl = hypot(x[bNext] - x[0], y[bNext] - y[0]).let { if (it < 1e-4f) 1f else it }
        bx = (x[bNext] - x[0]) / bl
        by = (y[bNext] - y[0]) / bl
        return this
    }

    fun copyFrom(other: SilkLine) {
        other.x.copyInto(x, 0, 0, other.n)
        other.y.copyInto(y, 0, 0, other.n)
        n = other.n
        length = other.length
        ex = other.ex
        ey = other.ey
        bx = other.bx
        by = other.by
    }

    fun at(s: Float) {
        val last = n - 1
        if (s <= 0f) {
            gx = x[0] + bx * s
            gy = y[0] + by * s
            return
        }
        val f = s / QS
        val i = f.toInt()
        if (i >= last) {
            val r = s - last * QS
            gx = x[last] + ex * r
            gy = y[last] + ey * r
            return
        }
        val k = f - i
        gx = x[i] + (x[i + 1] - x[i]) * k
        gy = y[i] + (y[i + 1] - y[i]) * k
    }

    fun slope(s: Float): Float {
        if (n < 3) return 0f
        val i = (s / QS).toInt().coerceIn(1, n - 2)
        return (y[i + 1] - y[i - 1]) / (2f * QS)
    }

    fun near(px: Float, py: Float): Float {
        var best = Float.MAX_VALUE
        var bestIdx = 0
        var i = 0
        while (i < n) {
            val dx = x[i] - px
            val dy = y[i] - py
            val d2 = dx * dx + dy * dy
            if (d2 < best) {
                best = d2
                bestIdx = i
            }
            i += 4
        }
        return bestIdx * QS
    }

    companion object {
        const val PT = 560
        const val QS = 10f

        private fun segTime(cx: FloatArray, cy: FloatArray, p: Int, q: Int): Float =
            sqrt(max(hypot(cx[p] - cx[q], cy[p] - cy[q]), 1f))

        private fun evalCatmull(p: Float, q: Float, r: Float, s: Float, t: Float, t1: Float, t2: Float, t3: Float): Float {
            val a1 = p + (q - p) * (t / t1)
            val a2 = q + (r - q) * ((t - t1) / (t2 - t1))
            val a3 = r + (s - r) * ((t - t2) / (t3 - t2))
            val b1 = a1 + (a2 - a1) * (t / t2)
            val b2 = a2 + (a3 - a2) * ((t - t1) / (t3 - t1))
            return b1 + (b2 - b1) * ((t - t1) / (t2 - t1))
        }
    }
}

/** Precomputed resting pose of a Silk ribbon on a screen. */
internal class SilkRestPose(
    val id: Int,
    val ctrl: FloatArray,
    val width: Float,
    val side: Float,
    val sw: Float,
    turnFn: (Float) -> Float,
    profFn: (Float) -> Float,
    tx: FloatArray,
    ty: FloatArray,
    cx: FloatArray,
    cy: FloatArray,
) {
    val x = FloatArray(SilkState.N)
    val y = FloatArray(SilkState.N)
    val prof = FloatArray(SilkState.N)
    val turn = FloatArray(SilkState.N)
    val len: Float
    val line = SilkLine()

    init {
        val cn = ctrl.size / 2
        for (i in 0 until cn) {
            cx[i] = ctrl[2 * i]
            cy[i] = ctrl[2 * i + 1]
        }
        line.make(cx, cy, cn, 30, tx, ty)
        len = line.length
        for (i in 0 until SilkState.N) {
            val q = i / (SilkState.N - 1f)
            line.at(q * len)
            x[i] = line.gx
            y[i] = line.gy
            prof[i] = profFn(q)
            turn[i] = turnFn(q)
        }
    }
}

/**
 * One living Silk ribbon: chain of [SilkState.N] points where 0 leads and N-1 trails.
 * Holds pre-allocated arrays only; zero allocations after construction.
 */
internal class SilkRibbon(val id: Int) {
    private val n = SilkState.N

    val x = FloatArray(n)
    val y = FloatArray(n)
    val ox = FloatArray(n)
    val oy = FloatArray(n)
    val vx = FloatArray(n)
    val vy = FloatArray(n)
    val tx = FloatArray(n)
    val ty = FloatArray(n)
    val tvx = FloatArray(n)
    val tvy = FloatArray(n)
    val w = FloatArray(n)
    val wv = FloatArray(n)
    val f = FloatArray(n)
    val fv = FloatArray(n)
    val m = FloatArray(n)
    val mv = FloatArray(n)
    val be = FloatArray(n)
    val wr = FloatArray(n)
    val line = SilkLine()

    private val wind = SilkAir(3f)
    private val gusts = SilkAir(8f + id)
    private val twist = SilkAir(21f + id)
    private val twirl = SilkAir(31f + id)

    val pq = FloatArray(3)
    val pa = FloatArray(3)
    val pd = FloatArray(3)

    var on = false
    var mode = MODE_FLY
    var t = 0f
    var delay = 0f
    var s = 0f
    var v = 0f
    var sT = 0f
    var vT = 0f
    var light = 0f
    var lightTo = 1f
    var rate = 10f
    var rest: SilkRestPose? = null
    var rev = false
    var side = 1f
    var wf = 200f
    var g = 0f
    var drag = 0f
    var ease = 9f
    var endEase = 8f
    var vmin = 0f
    var vmax = 0f
    var vend = 0f
    var rel = 0.1f
    var kT = 300f
    var len = 1300f
    var tip = 1f
    var lum = 1f
    var lumTo = 0f
    var h0 = -1f
    var h1 = -1f
    var hd = 0f
    var land = 9f
    var landed = false
    var uo = 0f
    var us = -1f
    var gone = false
    var seed = 0f
    var tf = 0.42f
    var qb = 0.25f
    var open = 420f
    var sweep = 0.7f
    var k0 = 15f
    var calm = 1f
    var sc = 0f
    var l0 = 1300f
    var lr = 1300f
    var gq = 9f
    var ga = 0f
    var roll = 0f
    var rollA = 0f

    private var gx = 0f
    private var gy = 0f

    fun zero(): SilkRibbon {
        mode = MODE_FLY
        t = 0f
        delay = 0f
        s = 0f
        v = 0f
        sT = 0f
        vT = 0f
        light = 0f
        lightTo = 1f
        rate = 10f
        rest = null
        rev = false
        side = 1f
        wf = 200f
        g = 0f
        drag = 0f
        ease = 9f
        endEase = 8f
        vmin = 0f
        vmax = 0f
        vend = 0f
        rel = 0.1f
        kT = 300f
        len = 1300f
        tip = 1f
        lum = 1f
        lumTo = 0f
        h0 = -1f
        h1 = -1f
        hd = 0f
        land = 9f
        landed = false
        uo = 0f
        us = -1f
        gone = false
        seed = 0f
        tf = 0.42f
        qb = 0.25f
        open = 420f
        sweep = 0.7f
        k0 = 15f
        calm = 1f
        sc = 0f
        l0 = 1300f
        lr = 1300f
        gq = 9f
        ga = 0f
        roll = 0f
        rollA = 0f
        pa.fill(0f)
        wind.reset()
        gusts.reset()
        twist.reset()
        twirl.reset()
        return this
    }

    fun start(): SilkRibbon {
        on = true
        t = 0f
        for (i in 0 until n) {
            ox[i] = 0f; oy[i] = 0f
            vx[i] = 0f; vy[i] = 0f
            w[i] = 0f; wv[i] = 0f
            m[i] = 0f; mv[i] = 0f
            be[i] = 0f
            f[i] = 0.55f; fv[i] = 0f
            goal(i)
            x[i] = gx; tx[i] = gx
            y[i] = gy; ty[i] = gy
            tvx[i] = 0f; tvy[i] = 0f
        }
        return this
    }

    fun si(i: Int): Float = s - (s - sT) * i / (n - 1f)

    fun goal(i: Int) {
        val mi = m[i]
        val r = rest
        if (mi == 1f && r != null) {
            val j = if (rev) n - 1 - i else i
            gx = r.x[j]
            gy = r.y[j]
            return
        }
        line.at(si(i))
        gx = line.gx
        gy = line.gy
        if (mi != 0f && r != null) {
            val j = if (rev) n - 1 - i else i
            gx += (r.x[j] - gx) * mi
            gy += (r.y[j] - gy) * mi
        }
    }

    fun hue(sPos: Float): Float {
        if (h0 < 0f) return hd
        return smooth(h0, h1, if (mode == MODE_HOME) sc - sPos else sPos)
    }

    fun leave(fadeRate: Float) {
        if (!on || gone) return
        gone = true
        rate = fadeRate
        lightTo = 0f
    }

    fun isShown(): Boolean = on && delay <= 0f && light >= 0.004f

    fun isLying(): Boolean = !on || (
        landed &&
            t - land > 1.2f &&
            light > 0.99f &&
            gq >= 1.3f &&
            pa[0] == 0f && pa[1] == 0f && pa[2] == 0f
        )

    private fun drive(dt: Float) {
        val total = line.length
        if (mode == MODE_FLY) {
            val a = g * line.slope(s) - drag * v
            v = max(vmin * smooth(0f, 140f, total - s), v + a * dt)
            val cap = ease * (total - s)
            if (v > cap) v += (cap - v) * min(1f, dt * 60f)
            s = min(total, s + max(0f, v) * dt)
            if (t > rel) {
                val to = max(sT, max(s - len, s * tf))
                vT += ((to - sT) * kT - 2f * 0.95f * sqrt(kT) * vT) * dt
                sT += max(0f, vT) * dt
            }
            if (!landed && t > land) landed = true
        } else if (mode == MODE_HOME) {
            val past = smooth(sc - 60f, sc + 220f, s)
            val vTarget = vmax + (vend - vmax) * past
            val blendRate = ease + (26f - ease) * past
            v += (vTarget - v) * min(1f, dt * blendRate)
            tip = 1f - smooth(sc - 90f, sc + 60f, s)
            val cap = endEase * (total - s)
            if (v > cap) v += (cap - v) * min(1f, dt * 60f)
            s = min(total, s + max(0f, v) * dt)
            val denom = max(total - sc, 1f)
            val p = (s - sc) / denom
            val curLen = (l0 + (lr - l0) * smooth(sc, total, s)) * (1f - 0.42f * smooth(0.05f, 0.4f, p) * smooth(1f, 0.62f, p))
            sT = max(sT, s - curLen)
            if (!landed && t > land) landed = true
        }
    }

    fun step(dt: Float, time: Float, tick: Int, kap: FloatArray, wt: FloatArray, lean: LookLean) {
        if (!on) return
        t += dt
        drive(dt)
        val r = rest
        val curLen = max(1f, s - sT)
        val el = curLen / (n - 1f)
        val home = mode == MODE_HOME

        light += (lightTo - light) * min(1f, dt * rate)
        if (lumTo != 0f) lum += (lumTo - lum) * min(1f, dt * 4f)
        if (gone && light < 0.01f) {
            on = false
            return
        }
        for (k in 0 until 3) {
            if (pa[k] != 0f) {
                pq[k] += pd[k] * dt * 2.3f
                if (pq[k] < -0.3f || pq[k] > 1.3f) pa[k] = 0f
            }
        }
        if (gq < 1.3f) gq += dt * 4.4f

        val fast = if (landed) smooth(300f, 4000f, v) else smooth(300f, 3500f, abs(v))
        val gust = pa[0] != 0f || pa[1] != 0f || pa[2] != 0f
        val sideways = 2f * sqrt(k0) * 0.46f
        val loose = t >= rel

        var po = ox[0]
        var pp = oy[0]
        var pf = f[0]
        for (i in 0 until n) {
            val q = i / (n - 1f)
            if (landed && (m[i] != 1f || mv[i] != 0f)) {
                val k = 92f + (46f - 92f) * q
                val c = 2f * sqrt(k) * 0.80f
                mv[i] += ((1f - m[i]) * k - mv[i] * c) * dt
                m[i] += mv[i] * dt
                if (t > 3f && abs(1f - m[i]) < 2e-5f && abs(mv[i]) < 1e-4f) {
                    m[i] = 1f
                    mv[i] = 0f
                }
            }
            val still = m[i] == 1f
            goal(i)
            val gxNow = gx
            val gyNow = gy
            val gvxNow = (gxNow - tx[i]) / dt
            val gvyNow = (gyNow - ty[i]) / dt
            var ax = (gvxNow - tvx[i]) / dt
            var ay = (gvyNow - tvy[i]) / dt
            tx[i] = gxNow; ty[i] = gyNow
            tvx[i] = gvxNow; tvy[i] = gvyNow
            if (tick < 3 || t < 0.03f) {
                ax = 0f; ay = 0f
            }

            val sPos = si(i)
            val behind = i * el
            val free = smooth(0f, 420f, behind) * (if (loose) 1f else smooth(0f, 260f, sPos)) * (if (home) 0.6f else 1f)
            val aMag = hypot(ax, ay)
            val lim = 0.030f / (1f + aMag * 0.000012f)
            val k = 420f + (k0 - 420f) * free
            val c = 36f + (sideways - 36f) * free
            val j0 = if (i > 0) i - 1 else 0
            val j1 = if (i < n - 1) i + 1 else i
            val curOx = ox[i]
            val curOy = oy[i]
            val lx = po + ox[j1] - 2f * curOx
            val ly = pp + oy[j1] - 2f * curOy
            po = curOx
            pp = curOy

            var nx = y[j0] - y[j1]
            var ny = x[j1] - x[j0]
            val nl = hypot(nx, ny).let { if (it < 1e-4f) 1f else it }
            nx /= nl
            ny /= nl

            val u = i * 0.052f - time * 0.48f + id * 7.1f
            val swell = wind.n2(u, time * 0.27f)
            val fold = swell * m[i]
            var windForce = ((260f + 180f * m[i]) * swell + 130f * gusts.n1(i * 0.13f + time * 0.8f)) * free * (1f + fast) * calm
            var tw = 1.6f * fold + 1.2f * twist.n2(i * 0.05f - time * 0.24f, time * 0.17f) + 0.5f * twirl.n1(i * 0.11f - time * 0.62f)
            windForce += 600f * free * (nx * lean.x + ny * lean.y)
            if (gust) {
                var pl = 0f
                for (p in 0 until 3) {
                    if (pa[p] != 0f) {
                        val dd = (q - pq[p]) / 0.15f
                        pl += pa[p] * exp(-dd * dd)
                    }
                }
                windForce += pl * 3300f
                tw += pl * 30f
            }
            vx[i] += (-k * curOx - c * vx[i] - ax * lim * free + nx * windForce + lx * 640f).coerceIn(-9000f, 9000f) * dt
            vy[i] += (-k * curOy - c * vy[i] - ay * lim * free + ny * windForce + ly * 640f).coerceIn(-9000f, 9000f) * dt
            ox[i] = curOx + vx[i] * dt
            oy[i] = curOy + vy[i] * dt
            x[i] = gxNow + ox[i]
            y[i] = gyNow + oy[i]

            val across = vx[i] * nx + vy[i] * ny
            val rj = if (rev) n - 1 - i else i
            val turnTarget = when {
                still && r != null -> r.turn[rj]
                r != null && (!home || landed) -> {
                    val baseTurn = 0.35f + 0.5f * sin(q * 4f + seed)
                    baseTurn + (r.turn[rj] - baseTurn) * m[i]
                }
                else -> 0.3f + 0.4f * sin(q * 4f + seed)
            }
            val f0 = f[i]
            fv[i] += ((pf + f[j1] - 2f * f0) * 150f - 8f * (f0 - turnTarget) - 3.4f * fv[i] + tw + across * 0.016f) * dt
            f[i] += fv[i] * dt
            pf = f0

            var toW: Float
            if (still && r != null && !home && !gone && loose) {
                toW = r.width * r.prof[rj] * (smooth(18f, open, behind) * smooth(0f, 0.36f, 1f - q)) * smooth(0f, 0.10f, q)
            } else {
                val mi = m[i].coerceIn(0f, 1f)
                val wa = 1f + 0.20f * sin(q * 11f - t * 8f + seed * 6f) * (1f - mi)
                val taper = smooth(18f, open, behind) * smooth(0f, 0.17f + (0.36f - 0.17f) * mi, 1f - q) * wa
                val gg = (q - qb - t * 0.55f) / 0.30f
                val fl = wf * (0.50f + 0.62f * exp(-gg * gg)) * taper
                toW = if (r != null) fl + (r.width * r.prof[rj] * taper * smooth(0f, 0.10f, q) - fl) * mi else fl
                if (home && r != null) {
                    val distPast = sPos - sc
                    val wFly = (230f + 110f * smooth(0f, 260f, distPast)) * smooth(0f, 0.22f, q) * smooth(0f, 0.34f, 1f - q)
                    val wRest = r.width * r.prof[rj] * smooth(0f, 0.12f, q) * smooth(0f, 0.2f, 1f - q)
                    val wBlend = wFly + (wRest - wFly) * mi
                    toW = (wr[i] + (wBlend - wr[i]) * smooth(0f, 520f, distPast)) * (0.10f + 0.90f * smooth(20f, if (distPast > 0f) 360f else 520f, abs(distPast)))
                }
                if (!loose) toW *= smooth(0f, 320f, sPos)
                if (home && mi < 1f) {
                    val l = 400f + (66f - 400f) * (smooth(830f, 985f, y[i]) * (1f - smooth(1560f, 1760f, x[i])))
                    if (toW > l) toW = l + (toW - l) * mi
                } else if (h0 > 0f && mi < 1f) {
                    toW *= 1f + (0.42f - 1f) * (smooth(470f, 700f, y[i]) * (1f - mi))
                }
                if (gone) toW *= 0.55f + 0.45f * light
            }
            wt[i] = toW * (1f + 0.13f * fold)
            val swTarget = sweep * smooth(600f, 7000f, hypot(gvxNow, gvyNow)) + (r?.sw ?: 0.1f)
            be[i] += (swTarget - be[i]) * min(1f, dt * 9f)
        }

        // Cap veil width inside tight bends so cloth never crosses itself.
        for (i in 0 until n) {
            val aIdx = if (i > 1) i - 2 else 0
            val bIdx = if (i < n - 2) i + 2 else n - 1
            val x1 = x[i] - x[aIdx]
            val y1 = y[i] - y[aIdx]
            val x2 = x[bIdx] - x[i]
            val y2 = y[bIdx] - y[i]
            val l = (hypot(x1, y1) + hypot(x2, y2)) * 0.5f
            val cr = x1 * y2 - y1 * x2
            kap[i] = if (l < 2f || aIdx == i || bIdx == i) 0f else max(0f, -cr * side) / (l * l * l)
        }
        for (pass in 0 until 10) {
            var pK = kap[0]
            var pW = wt[0]
            for (i in 1 until n - 1) {
                val cK = kap[i]
                kap[i] = 0.25f * pK + 0.5f * cK + 0.25f * kap[i + 1]
                pK = cK
                if (pass < 4) {
                    val cW = wt[i]
                    wt[i] = 0.25f * pW + 0.5f * cW + 0.25f * wt[i + 1]
                    pW = cW
                }
            }
        }
        val wk = when {
            gone -> 300f
            landed -> 70f
            home -> if (s > sc) 120f else 260f
            else -> 400f
        }
        val wc = 2f * sqrt(wk) * (if (landed) 0.72f else 0.86f)
        for (i in 0 until n) {
            var toW = wt[i]
            val room = 0.62f / max(kap[i], 1e-5f)
            if (toW > room * 0.6f) {
                toW = room * 0.6f + room * 0.4f * (1f - exp(-(toW - room * 0.6f) / (room * 0.4f)))
            }
            wv[i] += ((toW - w[i]) * wk - wv[i] * wc) * dt
            w[i] = max(0f, w[i] + wv[i] * dt)
            if (w[i] > room * 1.15f) {
                w[i] += (room * 1.15f - w[i]) * min(1f, dt * 45f)
                if (wv[i] > 0f) wv[i] *= 0.8f
            }
        }
    }

    /** Packs 3 rows of N RGBA floats into [dst] starting at [id] * 3 * N * 4. */
    fun fill(dst: FloatArray, kc: Float, gc: Float, xf: Float, tintMix: Float) {
        val o0 = id * SilkState.ROWS * n * 4
        val o1 = o0 + n * 4
        val o2 = o1 + n * 4
        val curLen = s - sT
        val home = mode == MODE_HOME
        val restFade = if (landed) smooth(0f, 0.45f, t - land) else if (home) 1f - smooth(0f, 0.10f, t) else 0f
        val past = if (home) smooth(sc - 60f, sc + 240f, s) else 0f
        val off = if (home && !landed) 360f * restFade else 0f

        for (i in 0 until n) {
            val q = i / (n - 1f)
            val o = i * 4
            val sPos = si(i)

            dst[o0 + o] = x[i]
            dst[o0 + o + 1] = y[i]
            dst[o0 + o + 2] = w[i]
            dst[o0 + o + 3] = 1.12f * tanh((f[i] / 1.12f).toDouble()).toFloat()

            var a: Float
            if (home && !landed) {
                val a0 = smooth(0f, 0.26f, q) * smooth(0f, 0.13f, 1f - q)
                val a1 = smooth(0f, 0.40f, 1f - q) * (1f + (smooth(0f, 0.20f, q) * (0.70f + 0.30f * m[i].coerceIn(0f, 1f)) - 1f) * past)
                a = a0 + (a1 - a0) * (1f - restFade)
            } else {
                val tailFade = smooth(0f, 0.40f + (0.26f - 0.40f) * restFade, 1f - q)
                val head0 = if (home) smooth(0f, 0.20f, q) * (0.70f + 0.30f * m[i].coerceIn(0f, 1f)) else 1f
                val head1 = smooth(0f, 0.13f, q) * (if (home) 0.70f + 0.30f * m[i].coerceIn(0f, 1f) else 1f)
                a = tailFade * (head0 + (head1 - head0) * restFade)
            }
            if (t < rel && !home) {
                a = 1f + (a - 1f) * smooth(0f, 0.05f, t - rel + 0.05f)
            }
            if (gc > 0f && home) {
                val yi = y[i]
                a *= 1f - gc * smooth(540f, 600f, yi) * (1f - smooth(965f, 1035f, yi) * smooth(xf, xf + 110f, x[i])) * (1f - smooth(1640f, 1760f, x[i]))
            }
            if (kc > 0f) {
                a *= 1f - kc * (1f - smooth(600f, 880f, x[i]))
            }

            var pl = 0f
            for (p in 0 until 3) {
                if (pa[p] != 0f) {
                    val dd = (q - pq[p]) / 0.12f
                    pl += abs(pa[p]) * exp(-dd * dd)
                }
            }
            var gl = 0f
            if (gq < 1.3f) {
                val dd = ((if (rev) q else 1f - q) - gq) / 0.055f
                gl = ga * exp(-dd * dd)
            }

            val baseHue = hue(sPos)
            val finalHue = max(baseHue, tintMix)

            dst[o1 + o] = be[i]
            dst[o1 + o + 1] = finalHue
            dst[o1 + o + 2] = light * a
            dst[o1 + o + 3] = pl * 0.6f + gl

            dst[o2 + o] = uo + us * q * curLen + id * 900f + seed * 300f
            dst[o2 + o + 1] = q * curLen + off
            dst[o2 + o + 2] = tip * (1f - restFade)
            dst[o2 + o + 3] = gl
        }
    }

    /** Reverses the chain arrays in place for continuous film-back goHome() motion. */
    fun reverseChain() {
        var i = 0
        var j = n - 1
        while (i < j) {
            swapAt(x, i, j); swapAt(y, i, j)
            swapAt(ox, i, j); swapAt(oy, i, j)
            swapAt(vx, i, j); swapAt(vy, i, j)
            swapAt(w, i, j); swapAt(wv, i, j)
            swapAt(f, i, j); swapAt(fv, i, j)
            swapAt(be, i, j)
            i++
            j--
        }
    }

    companion object {
        const val MODE_FLY = 0
        const val MODE_HOME = 1

        private fun swapAt(arr: FloatArray, i: Int, j: Int) {
            val tmp = arr[i]
            arr[i] = arr[j]
            arr[j] = tmp
        }
    }
}

/**
 * Full simulation state for the live Silk background.
 * Owns 4 pooled ribbons, calm-area weights, column panel fade, film tint blend, Live TV rising reflection,
 * and 17-row bloom bounds. Zero allocations in [step] and [pack].
 */
internal class SilkState {
    val lean = LookLean()

    // Shared scratch buffers for spline building and curvature smoothing (used only on LookThread).
    private val tmpTx = FloatArray(1400)
    private val tmpTy = FloatArray(1400)
    private val tmpCx = FloatArray(40)
    private val tmpCy = FloatArray(40)
    private val kap = FloatArray(N)
    private val wt = FloatArray(N)

    val restHome = SilkRestPose(
        id = REST_HOME,
        ctrl = floatArrayOf(2060f, 770f, 1920f, 640f, 1820f, 562f, 1610f, 456f, 1390f, 392f, 1210f, 318f, 1090f, 226f, 1000f, 104f, 935f, -20f, 880f, -180f),
        width = 372f, side = -1f, sw = 0.10f,
        turnFn = { q -> 0.34f + 0.62f * sin(q * 5.2f + 0.5f) },
        profFn = { q -> 0.55f + 0.45f * sin(PI.toFloat() * (q * 1.05f).coerceIn(0f, 1f)) },
        tx = tmpTx, ty = tmpTy, cx = tmpCx, cy = tmpCy,
    )
    val restList = SilkRestPose(
        id = REST_LIST,
        ctrl = floatArrayOf(1180f, 1080f, 1390f, 1026f, 1550f, 952f, 1660f, 838f, 1710f, 706f, 1720f, 562f, 1702f, 418f, 1716f, 270f, 1790f, 116f, 1920f, -60f),
        width = 340f, side = 1f, sw = 0.12f,
        turnFn = { q -> 0.30f + 0.42f * sin(q * 5f + 2.6f) },
        profFn = { q -> 0.28f + 0.82f * exp(-((q - 0.46f) / 0.32f).let { it * it }) },
        tx = tmpTx, ty = tmpTy, cx = tmpCx, cy = tmpCy,
    )
    val restLive = SilkRestPose(
        id = REST_LIVE,
        ctrl = floatArrayOf(1868f, 120f, 1896f, 250f, 1880f, 412f, 1810f, 565f, 1670f, 690f, 1480f, 752f, 1280f, 742f, 1090f, 670f, 910f, 612f, 740f, 630f),
        width = 314f, side = 1f, sw = 0.12f,
        turnFn = { q -> 0.22f + 0.46f * sin(q * 5f + 0.4f) },
        profFn = { q -> 0.24f + 0.86f * exp(-((q - 0.57f) / 0.30f).let { it * it }) },
        tx = tmpTx, ty = tmpTy, cx = tmpCx, cy = tmpCy,
    )
    val restFilm = SilkRestPose(
        id = REST_FILM,
        ctrl = floatArrayOf(1756f, 1160f, 1842f, 1085f, 1888f, 985f, 1850f, 860f, 1790f, 730f, 1740f, 600f, 1720f, 470f, 1690f, 350f, 1610f, 230f, 1460f, 128f),
        width = 294f, side = 1f, sw = 0.10f,
        turnFn = { q -> 0.24f + 0.46f * sin(q * 6.2f + 1.4f) },
        profFn = { q -> 0.13f + 0.90f * exp(-((q - 0.69f) / 0.25f).let { it * it }) },
        tx = tmpTx, ty = tmpTy, cx = tmpCx, cy = tmpCy,
    )

    val ribbons = Array(NR) { SilkRibbon(it) }
    var cur: SilkRibbon = ribbons[0]
        private set

    // Output GPU buffers (written in place, zero allocation).
    val ribbonData = FloatArray(N * ROWS * NR * 4)
    val ribbonDrawn = BooleanArray(NR)
    val calmWeights = FloatArray(4)
    val bloomSpans = FloatArray(BLOOM_ROWS * 2)

    /** Wrapped shader clock in [0, TIME_WRAP) s so fold sin/cos and noise never drift or lose float32 precision. */
    var time = 0f
        private set
    var since = 9f
        private set
    var eventType = EVENT_NONE
        private set
    var eventDir = 0
        private set
    var eventOriginY = 540f
        private set

    var anyShown = false
        private set

    // Column panel alpha state (drawn on the Silk surface so the thread launches cleanly across x=148..596).
    var columnAlpha = 0f
        private set
    private var columnTarget = 0f
    private var columnOld = 0f

    // Film / show tint blend (0 = user hue, 1 = film tint).
    var hasTint = false
        private set
    var tintMix = 0f
        private set
    private var tintTarget = 0f

    // Rising Live TV reflection parameters (repairs the 7.35 s dark gap between fold and first channel row).
    var hazeActive = false
        private set
    var hazeX = 0f
        private set
    var hazeY = 0f
        private set
    var hazeRx = 0f
        private set
    var hazeRy = 0f
        private set
    var hazeAlpha = 0f
        private set

    // Launch glow at menu tile or film poster.
    var launchGlowAlpha = 0f
        private set
    var launchGlowX = 0f
        private set
    var launchGlowY = 0f
        private set
    var launchGlowRx = 150f
        private set
    var launchGlowRy = 120f
        private set
    var launchGlowTint = 0f
        private set

    private var tick = 0
    private var pressCount = 0
    private var activeScreen: LookScreen = LookScreen.HOME
    private var activeIsGuide = false
    private var kc = 0f
    private var gc = 0f
    private var xf = 1075f

    /** True while a transition, fade, column reveal, or tint change is still actively settling. */
    val isChanging: Boolean
        get() = since < 1.35f || !isLying() || abs(tintMix - tintTarget) > 0.003f || abs(columnAlpha - columnTarget) > 0.003f

    /** True when every active ribbon is lying quietly in its rest pose (soft passes can drop to 30 Hz). */
    fun isLying(): Boolean {
        for (i in 0 until NR) {
            if (!ribbons[i].isLying()) return false
        }
        return true
    }

    init {
        reset(LookPage(LookScreen.HOME), hasColumn = false)
    }

    /** Places Silk cleanly at the resting pose of [page], warmed up so cloth folds are immediately settled. */
    fun reset(page: LookPage, hasColumn: Boolean) {
        activeScreen = page.screen
        activeIsGuide = page.isGuide
        time = 0f
        since = 9f
        tick = 0
        pressCount = 0
        eventType = EVENT_NONE
        eventDir = 0
        eventOriginY = page.originY.coerceIn(120f, 960f)
        kc = 0f
        gc = 0f
        xf = 1075f
        hazeActive = false
        hazeAlpha = 0f
        launchGlowAlpha = 0f

        columnTarget = if (hasColumn && page.screen != LookScreen.DETAILS) 1f else 0f
        columnAlpha = columnTarget
        columnOld = columnTarget

        tintTarget = if (hasTint) 1f else 0f
        tintMix = tintTarget

        for (i in 0 until NR) {
            ribbons[i].zero()
            ribbons[i].on = false
        }
        val calmIdx = calmIndexOf(page.screen, page.isGuide)
        for (i in 0 until 4) calmWeights[i] = if (i == calmIdx) 1f else 0f

        val pose = restPoseFor(page.screen, page.isGuide)
        val r = ribbons[0]
        cur = r
        r.rest = pose
        r.side = pose.side
        r.rev = false
        r.line.copyFrom(pose.line)
        r.s = pose.len
        r.sT = 0f
        r.land = 0f
        r.landed = true
        r.delay = 0f
        r.tip = 0f
        r.len = pose.len
        r.hd = if (page.screen == LookScreen.DETAILS) 1f else 0f
        r.start()
        r.m.fill(1f)
        r.light = 1f
        r.t = 2f
        // Pre-settle gently so rest folds have natural cloth volume on frame 0 (matching look-silk.js reset()).
        for (step in 0 until 180) {
            tick++
            r.step(FIXED_DT, -1.5f + step * FIXED_DT, tick, kap, wt, lean)
        }
        time = 0f
        pack()
    }

    fun setColumn(hasColumn: Boolean) {
        columnTarget = if (hasColumn && activeScreen != LookScreen.DETAILS) 1f else 0f
    }

    fun setTint(active: Boolean) {
        hasTint = active
        tintTarget = if (active) 1f else 0f
    }

    /**
     * Triggers an interruptible directional transition from [from] to [to].
     * Existing ribbons fade smoothly via leave() while the new ribbon launches from zero light — never jumps.
     */
    fun transition(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        val prevScreen = from?.screen ?: activeScreen
        activeScreen = to.screen
        activeIsGuide = to.isGuide
        pressCount++
        since = 0f
        eventOriginY = to.originY.coerceIn(120f, 960f)

        columnOld = columnAlpha
        columnTarget = if (hasColumn && to.screen != LookScreen.DETAILS) 1f else 0f

        val seed = silkHash(pressCount * 3.7f + cur.x[N shr 1] * 0.013f + cur.y[N shr 2] * 0.011f)
        val destPose = restPoseFor(to.screen, to.isGuide)

        when {
            to.screen == LookScreen.DETAILS && prevScreen != LookScreen.DETAILS -> {
                eventType = EVENT_FILM
                eventDir = 1
                leaveOthers(null, 10f)
                val r = freeRibbon().zero()
                loadPoints(FLY_FILM, seed * 40f, 18f, 2, 7)
                r.line.make(tmpCx, tmpCy, FLY_FILM.size / 2, 40, tmpTx, tmpTy)
                r.seed = seed
                r.rest = restFilm
                r.side = restFilm.side
                r.rev = false
                r.s = 2f
                r.delay = 0.06f
                r.v = 7600f
                r.g = 52000f
                r.drag = 0.8f
                r.ease = 9f
                r.vmin = 4300f
                r.rel = 0.11f
                r.kT = 620f
                r.len = 1420f
                r.lum = 1.24f
                r.wf = 405f + 40f * seed
                r.qb = 0.24f
                r.tf = 0.44f
                r.land = 0.34f
                r.open = 400f
                r.h0 = 150f
                r.h1 = 560f
                r.sweep = 0.55f
                r.roll = 0.10f
                r.rollA = 1f
                r.start()
                cur = r
            }
            prevScreen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS -> {
                eventType = EVENT_FILM_BACK
                eventDir = -1
                val canReel = cur.isShown() && cur.s > 420f && cur.rest === restFilm && destPose === restList
                leaveOthers(if (canReel) cur else null, 10f)
                if (canReel) {
                    goHome(cur, seed)
                } else {
                    launchPageFlight(down = false, originY = eventOriginY, destPose = destPose, seed = seed)
                }
            }
            else -> {
                eventType = EVENT_PAGE
                val dir = if (from == null) 1 else to.place.compareTo(from.place)
                val down = dir >= 0
                eventDir = if (down) 1 else -1
                leaveOthers(null, 10f)
                launchPageFlight(down = down, originY = eventOriginY, destPose = destPose, seed = seed)
            }
        }
    }

    private fun launchPageFlight(down: Boolean, originY: Float, destPose: SilkRestPose, seed: Float) {
        val r = freeRibbon().zero()
        val ctrl: FloatArray
        val jitAmt: Float
        val jitTo: Int
        val shiftRefY: Float
        val side: Float
        val rev: Boolean

        if (down) {
            when (destPose.id) {
                REST_HOME -> {
                    ctrl = FLY_DOWN_HOME
                    jitAmt = 18f; jitTo = 6; shiftRefY = 300f
                    side = -1f; rev = false
                }
                REST_LIVE -> {
                    ctrl = FLY_DOWN_LIVE
                    jitAmt = 20f; jitTo = 6; shiftRefY = 358f
                    side = -1f; rev = true
                }
                else -> {
                    ctrl = FLY_DOWN
                    jitAmt = 22f; jitTo = 6; shiftRefY = 542f
                    side = 1f; rev = false
                }
            }
        } else {
            when (destPose.id) {
                REST_HOME -> {
                    ctrl = FLY_UP_HOME
                    jitAmt = 18f; jitTo = 7; shiftRefY = 358f
                    side = 1f; rev = true
                }
                REST_LIST -> {
                    ctrl = FLY_UP_LIST
                    jitAmt = 18f; jitTo = 7; shiftRefY = 542f
                    side = -1f; rev = true
                }
                else -> {
                    ctrl = FLY_UP
                    jitAmt = 20f; jitTo = 7; shiftRefY = 358f
                    side = 1f; rev = false
                }
            }
        }

        val count = ctrl.size / 2
        loadPoints(ctrl, seed * 40f, jitAmt, 2, jitTo)
        // Pin point 0 strictly to the pressed menu edge (138, originY) and keep point 1 smooth.
        tmpCx[0] = 138f
        tmpCy[0] = originY
        tmpCy[1] = (ctrl[3] + (originY - shiftRefY) * 0.45f).coerceIn(130f, 950f)

        r.line.make(tmpCx, tmpCy, count, 50, tmpTx, tmpTy)
        r.seed = seed
        r.rest = destPose
        r.side = side
        r.rev = rev
        r.s = 2f
        r.sT = 0f
        r.delay = 0.045f
        if (down) {
            r.v = 10600f
            r.g = 66000f
            r.drag = 0.6f
            r.ease = 9.5f
            r.vmin = 6300f
            r.rel = 0.09f
            r.kT = 650f
            r.tf = 0.30f
            r.len = 1220f
            r.wf = 400f + 40f * seed
            r.qb = 0.26f
            r.land = 0.39f + 0.025f * seed
            r.open = 430f
        } else {
            r.v = 5600f
            r.g = 70000f
            r.drag = 0.8f
            r.ease = 9.5f
            r.vmin = 3300f
            r.rel = 0.09f
            r.kT = 560f
            r.len = 1400f
            r.wf = 430f + 40f * seed
            r.qb = 0.20f
            r.tf = 0.28f
            r.land = 0.34f + 0.025f * seed
            r.open = 460f
        }
        r.start()
        cur = r
    }

    /** Continuous film-return path: reverses the active film ribbon over the top, turning back to user hue. */
    private fun goHome(r: SilkRibbon, seed: Float) {
        r.reverseChain()
        val dest = restList
        var cn = 0
        var i = N - 1
        while (i >= 0 && cn < 40) {
            tmpCx[cn] = r.x[i]
            tmpCy[cn] = r.y[i]
            cn++
            i -= 7
        }
        var hIdx = 0
        while (hIdx < FLY_HOME.size && cn < 40) {
            val j = if (hIdx < 4 || hIdx > 8) 16f else 0f
            tmpCx[cn] = FLY_HOME[hIdx] + j * silkHash(seed * 40f + hIdx)
            tmpCy[cn] = FLY_HOME[hIdx + 1] + j * silkHash(seed * 40f + hIdx + 5f)
            cn++
            hIdx += 2
        }
        var cIdx = 8
        while (cIdx < dest.ctrl.size && cn < 40) {
            tmpCx[cn] = dest.ctrl[cIdx]
            tmpCy[cn] = dest.ctrl[cIdx + 1]
            cn++
            cIdx += 2
        }
        r.line.make(tmpCx, tmpCy, cn, 24, tmpTx, tmpTy)
        r.mode = SilkRibbon.MODE_HOME
        r.t = 0f
        r.us = -r.us
        r.side = -r.side
        r.rev = !r.rev
        r.uo -= r.us * (r.s - r.sT)
        var chainLen = 0f
        for (idx in 0 until N - 1) {
            chainLen += hypot(r.x[idx] - r.x[idx + 1], r.y[idx] - r.y[idx + 1])
        }
        r.rest = dest
        r.delay = 0f
        r.sc = r.line.near(1006f, 350f)
        r.l0 = chainLen
        r.lr = dest.len
        r.s = chainLen
        r.sT = 0f
        r.v = 600f
        r.vmax = 9400f
        r.vend = 6300f
        r.ease = 9f
        r.endEase = 8f
        r.land = 0.44f
        r.landed = false
        r.gone = false
        r.tip = 1f
        r.lumTo = 1f
        r.lightTo = 1f
        r.rate = 12f
        r.h0 = 120f
        r.h1 = 760f
        r.w.copyInto(r.wr)
        for (idx in 0 until N) {
            r.m[idx] = 0f
            r.mv[idx] = 0f
            r.goal(idx)
            r.ox[idx] = r.x[idx] - r.line.gx
            r.oy[idx] = r.y[idx] - r.line.gy
            r.tx[idx] = r.line.gx
            r.ty[idx] = r.line.gy
            r.tvx[idx] = 0f
            r.tvy[idx] = 0f
            // reverseChain kept the cloth velocity. Only the spline reference changed.
            r.vx[idx] *= 0.75f
            r.vy[idx] *= 0.75f
        }
    }

    private fun leaveOthers(keep: SilkRibbon?, fadeRate: Float) {
        for (k in 0 until NR) {
            if (ribbons[k] !== keep) ribbons[k].leave(fadeRate)
        }
    }

    private fun freeRibbon(): SilkRibbon {
        var best = ribbons[0]
        for (i in 0 until NR) {
            val r = ribbons[i]
            if (!r.on) return r
            if (r.light < best.light) best = r
        }
        return best
    }

    private fun loadPoints(src: FloatArray, seed: Float, amt: Float, from: Int, to: Int) {
        val cn = src.size / 2
        for (i in 0 until cn) {
            val j = if (amt != 0f && i in from until to) amt else 0f
            tmpCx[i] = src[2 * i] + if (j != 0f) j * silkHash(seed + i * 3.1f) else 0f
            tmpCy[i] = src[2 * i + 1] + if (j != 0f) j * silkHash(seed + i * 5.7f + 9f) else 0f
        }
    }

    /** Advances simulation by [dtRaw] seconds (clamped and substepped at <= 120 Hz for unconditional stability). */
    fun step(dtRaw: Float) {
        val dt = dtRaw.coerceIn(0f, 0.05f)
        if (dt <= 0f) return
        val steps = max(1, ceil(dt * 120f).toInt())
        val h = dt / steps
        for (s in 0 until steps) {
            stepOnce(h)
        }
    }

    private fun stepOnce(dt: Float) {
        time = (time + dt) % TIME_WRAP
        since = min(since + dt, 100f)
        tick++

        for (i in 0 until NR) {
            val r = ribbons[i]
            if (!r.on) continue
            if (r.delay > 0f) {
                r.delay -= dt
                continue
            }
            r.step(dt, time, tick, kap, wt, lean)
        }

        kc = if (eventType == EVENT_PAGE) smooth(0.18f, 0.29f, since) else 0f
        gc = if (eventType == EVENT_FILM_BACK) smooth(0.220f, 0.258f, since) else 0f
        xf = 1075f + 130f * ((since - 0.267f) / 0.05f).coerceIn(0f, 1f)

        val calmIdx = calmIndexOf(activeScreen, activeIsGuide)
        val ck = 1f - exp(-dt * (if (since < 0.3f) 26f else 7f))
        // Crossfade masks without exposing both pages at full brightness.
        for (i in 0 until 4) {
            val goal = if (i == calmIdx) 1f else 0f
            calmWeights[i] += (goal - calmWeights[i]) * ck
        }

        // Smooth tint transition (matches ~900 ms OwnTV tint pace).
        val tk = 1f - exp(-dt * 4.5f)
        tintMix += (tintTarget - tintMix) * tk
        if (abs(tintMix - tintTarget) < 0.002f) tintMix = tintTarget

        // Column panel fade: clears briefly during page transitions so the launching thread is visible from x=138,
        // then closes smoothly back over x=148..596.
        columnAlpha = if (eventType == EVENT_PAGE && since < 0.45f) {
            val outOld = columnOld * (1f - smooth(0.01f, 0.067f, since))
            val inNew = columnTarget * smooth(0.19f, 0.32f, since)
            max(outOld, inNew)
        } else if (eventType == EVENT_FILM_BACK && since < 0.45f) {
            columnTarget * smooth(0.19f, 0.32f, since)
        } else {
            val colK = 1f - exp(-dt * 24f)
            val next = columnAlpha + (columnTarget - columnAlpha) * colK
            if (abs(next - columnTarget) < 0.002f) columnTarget else next
        }

        updateTransitionLights()
    }

    private fun updateTransitionLights() {
        // 1. Live TV rising reflection (repaired 7.35 s gap): rises from the low sweeping fold all the way to the
        // underside of the first Live TV row (y=218) right as q = 0.14..0.28 s (7.24..7.38 s), using fewer pixels
        // than the original 580x600 octagon.
        val rise = eventType == EVENT_PAGE && eventDir < 0 && activeScreen == LookScreen.LIVE && !activeIsGuide && since < 0.42f
        if (rise) {
            val a = 0.115f * smooth(0.110f, 0.195f, since) * (1f - smooth(0.265f, 0.400f, since))
            if (a > 0.002f) {
                hazeActive = true
                hazeX = mix(640f, 1020f, smooth(0.12f, 0.28f, since))
                hazeY = mix(880f, 520f, smooth(0.11f, 0.25f, since))
                hazeRx = 620f
                hazeRy = mix(280f, 440f, smooth(0.11f, 0.24f, since))
                hazeAlpha = a
            } else {
                hazeActive = false
                hazeAlpha = 0f
            }
        } else {
            hazeActive = false
            hazeAlpha = 0f
        }

        // 2. Launch spark at the menu tile or film poster.
        when (eventType) {
            EVENT_PAGE -> {
                val a = smooth(0.045f, 0.085f, since) * (1f - smooth(0.10f, 0.20f, since)) * 0.55f
                launchGlowAlpha = if (a > 0.004f) a else 0f
                launchGlowX = 142f
                launchGlowY = eventOriginY
                launchGlowRx = 150f
                launchGlowRy = 120f
                launchGlowTint = tintMix
            }
            EVENT_FILM -> {
                val a = 0.8f * smooth(0f, 0.04f, since) * (1f - smooth(0.105f, 0.165f, since))
                launchGlowAlpha = if (a > 0.004f) a else 0f
                launchGlowX = 1000f
                launchGlowY = 330f
                launchGlowRx = 90f
                launchGlowRy = 90f
                launchGlowTint = smooth(0.04f, 0.14f, since)
            }
            else -> launchGlowAlpha = 0f
        }
    }

    /** Packs all shown ribbons into [ribbonData] and tight 17-row [bloomSpans]. Zero allocations. */
    fun pack() {
        anyShown = false
        ribbonDrawn.fill(false)
        for (j in 0 until BLOOM_ROWS) {
            bloomSpans[2 * j] = 9000f
            bloomSpans[2 * j + 1] = -9000f
        }
        // Always include the active ribbon first, then up to MAX_ACTIVE_RIBBONS - 1 fading ribbons,
        // so triangle count stays <= 8,000 even under frantic rapid taps.
        var drawn = 0
        if (cur.isShown()) {
            packRibbon(cur)
            drawn++
        }
        for (k in 0 until NR) {
            if (drawn >= MAX_ACTIVE_RIBBONS) break
            val r = ribbons[k]
            if (r === cur || !r.isShown()) continue
            packRibbon(r)
            drawn++
        }
        for (j in 0 until BLOOM_ROWS) {
            val lo = floor(bloomSpans[2 * j]).coerceIn(0f, 1920f)
            val hi = ceil(bloomSpans[2 * j + 1]).coerceIn(0f, 1920f)
            if (hi <= lo) {
                bloomSpans[2 * j] = 0f
                bloomSpans[2 * j + 1] = 0f
            } else {
                bloomSpans[2 * j] = lo
                bloomSpans[2 * j + 1] = hi
            }
        }
    }

    private fun packRibbon(r: SilkRibbon) {
        anyShown = true
        ribbonDrawn[r.id] = true
        r.fill(ribbonData, kc, gc, xf, tintMix)
        val o1 = (r.id * ROWS + 1) * N * 4
        var i = 0
        while (i < N) {
            val l = ribbonData[o1 + i * 4 + 2]
            if (l > 0.02f) {
                val g = BLOOM_REACH * min(1f, 0.62f + 0.45f * l)
                val rx = r.x[i]
                val ry = r.y[i]
                reach(rx, ry, g)
                val rw = r.w[i] * cos(r.f[i]) * r.side
                if (abs(rw) > 40f) {
                    val aIdx = if (i > 0) i - 1 else 0
                    val bIdx = if (i < N - 1) i + 1 else i
                    val dx = r.x[aIdx] - r.x[bIdx]
                    val dy = r.y[aIdx] - r.y[bIdx]
                    val factor = 0.55f * rw / hypot(dx, dy).let { if (it < 1e-4f) 1f else it }
                    reach(rx - dy * factor, ry + dx * factor, g)
                }
            }
            i += 3
        }
    }

    private fun reach(x: Float, y: Float, gr: Float) {
        val a = max(0, floor((y - gr) / 64f).toInt())
        val b = min(BLOOM_ROWS - 1, floor((y + gr) / 64f).toInt())
        for (j in a..b) {
            val d = max(0f, max(j * 64f - y, y - j * 64f - 64f))
            val hw = sqrt(max(0f, gr * gr - d * d))
            val l = x - hw
            val r = x + hw
            if (l < bloomSpans[2 * j]) bloomSpans[2 * j] = l
            if (r > bloomSpans[2 * j + 1]) bloomSpans[2 * j + 1] = r
        }
    }

    /** Travelling light pool coordinate for Live TV cloth ridges (from look-silk.js poolAt()). */
    fun poolAt(r: SilkRibbon): Float {
        val t = r.t
        return 0.49f * (1f - exp(-max(0f, t - 0.20f) / 0.105f)) +
            0.45f * (1f - smooth(0.10f, 0.30f, t)) +
            0.03f * sin(t * 0.55f) * smooth(1f, 3f, t)
    }

    fun restPoseFor(screen: LookScreen, isGuide: Boolean): SilkRestPose = when (screen) {
        LookScreen.HOME -> restHome
        LookScreen.LIVE -> if (isGuide) restList else restLive
        LookScreen.DETAILS -> restFilm
        else -> restList
    }

    companion object {
        const val N = 72
        const val NR = 4
        const val ROWS = 3
        const val BLOOM_ROWS = 17
        const val BLOOM_REACH = 138f
        const val MAX_ACTIVE_RIBBONS = 3
        const val FIXED_DT = 1f / 120f

        /** Exact multiple of 2*PI / 0.05 and 2*PI / 0.10 so shader fold phases wrap seamlessly. */
        const val TIME_WRAP = 6283.1855f

        const val REST_HOME = 0
        const val REST_LIST = 1
        const val REST_LIVE = 2
        const val REST_FILM = 3

        const val EVENT_NONE = 0
        const val EVENT_PAGE = 1
        const val EVENT_FILM = 2
        const val EVENT_FILM_BACK = 3

        /** Calm-mask channel per screen: 0=Home, 1=Lists/Settings/Profiles, 2=Live, 3=Film details. */
        fun calmIndexOf(screen: LookScreen, isGuide: Boolean): Int = when (screen) {
            LookScreen.HOME -> 0
            LookScreen.DETAILS -> 3
            LookScreen.LIVE -> if (isGuide) 1 else 2
            else -> 1
        }

        /**
         * Builds the 96x54 RGBA8 calm mask texture (one channel per page) matching look-silk.js CA:
         * cloth stays subtle behind text regions so labels keep high contrast.
         */
        fun buildCalmMask(out: ByteArray) {
            val cw = 96
            val ch = 54
            for (y in 0 until ch) {
                val py = (y + 0.5f) * 20f
                for (x in 0 until cw) {
                    val px = (x + 0.5f) * 20f
                    val base = (y * cw + x) * 4
                    for (k in 0 until 4) {
                        var q = 1f
                        val boxes = CALM_BOXES[k]
                        var idx = 0
                        while (idx < boxes.size) {
                            val bx = boxes[idx]
                            val by = boxes[idx + 1]
                            val bw = boxes[idx + 2]
                            val bh = boxes[idx + 3]
                            val amt = boxes[idx + 4]
                            val soft = boxes[idx + 5]
                            val dx = max(bx - px, px - bx - bw)
                            val dy = max(by - py, py - by - bh)
                            val dist = hypot(max(dx, 0f), max(dy, 0f)) + min(max(dx, dy), 0f)
                            q *= 1f - amt * (1f - smooth(-14f, soft, dist))
                            idx += 6
                        }
                        out[base + k] = ((1f - q).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte()
                    }
                }
            }
        }

        private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        // Flight paths (index 0 = pressed menu edge, last = landing tangent).
        private val FLY_DOWN = floatArrayOf(
            138f, 542f, 300f, 396f, 560f, 226f, 900f, 136f, 1240f, 118f, 1560f, 115f,
            1745f, 128f, 1852f, 192f, 1893f, 330f, 1905f, 560f, 1905f, 780f, 1884f, 930f,
            1806f, 1026f, 1660f, 1064f, 1470f, 1070f,
        )
        private val FLY_UP = floatArrayOf(
            138f, 358f, 208f, 500f, 380f, 706f, 660f, 872f, 1010f, 948f, 1360f, 934f,
            1640f, 836f, 1822f, 660f, 1898f, 440f, 1912f, 230f, 1890f, 60f,
        )
        // Menu down -> Live TV (sweeps top -> right -> curls into REST.live reversed with side = -1).
        private val FLY_DOWN_LIVE = floatArrayOf(
            138f, 358f, 320f, 230f, 640f, 130f, 1060f, 105f, 1480f, 112f, 1790f, 145f,
            1886f, 260f, 1905f, 450f, 1884f, 660f, 1785f, 815f, 1600f, 884f, 1360f, 862f, 1090f, 760f,
        )
        // Menu down -> Home (upper-right diagonal landing into REST.home with side = -1).
        private val FLY_DOWN_HOME = floatArrayOf(
            138f, 300f, 360f, 180f, 740f, 70f, 1080f, 30f, 1320f, 145f, 1560f, 330f,
            1790f, 520f, 1940f, 660f, 2060f, 770f,
        )
        // Menu up -> Home (sweeps bottom -> up right side -> curves to top-middle landing REST.home reversed, side = +1).
        private val FLY_UP_HOME = floatArrayOf(
            138f, 358f, 240f, 520f, 480f, 730f, 880f, 860f, 1360f, 850f, 1740f, 710f,
            1895f, 500f, 1850f, 290f, 1640f, 135f, 1340f, 10f, 1080f, -120f,
        )
        // Menu up -> Lists (sweeps bottom -> up right margin landing REST.list reversed, side = -1).
        private val FLY_UP_LIST = floatArrayOf(
            138f, 542f, 260f, 690f, 520f, 880f, 920f, 1005f, 1360f, 1058f, 1680f, 1040f,
            1855f, 935f, 1904f, 740f, 1913f, 480f, 1918f, 210f, 1934f, -40f,
        )
        private val FLY_FILM = floatArrayOf(
            1000f, 330f, 1030f, 166f, 1160f, 62f, 1370f, 36f, 1600f, 104f, 1782f, 262f,
            1878f, 520f, 1901f, 700f, 1904f, 850f, 1888f, 985f, 1842f, 1085f, 1756f, 1160f,
        )
        private val FLY_HOME = floatArrayOf(
            1340f, 82f, 1210f, 114f, 1090f, 206f, 1006f, 350f, 976f, 520f, 990f, 720f,
            1020f, 880f, 1100f, 1000f, 1210f, 1040f, 1350f, 1026f, 1490f, 978f, 1590f, 910f, 1660f, 838f,
        )

        // Flat (x, y, w, h, strength, softEdge) tuples for each calm mask channel (Home, Lists, Live, Film).
        private val CALM_BOXES = arrayOf(
            floatArrayOf(
                1700f, 34f, 190f, 80f, 0.70f, 95f,
                630f, 330f, 520f, 130f, 0.85f, 95f,
                630f, 540f, 1290f, 440f, 0.90f, 95f,
                630f, 985f, 360f, 56f, 0.85f, 95f,
            ),
            floatArrayOf(
                630f, 370f, 1240f, 190f, 0.80f, 95f,
                630f, 905f, 1250f, 74f, 0.86f, 95f,
                630f, 985f, 600f, 56f, 0.95f, 95f,
                630f, 40f, 1240f, 100f, 0.75f, 95f,
            ),
            floatArrayOf(
                1486f, 362f, 376f, 340f, 0.93f, 95f,
                630f, 1000f, 890f, 40f, 0.95f, 45f,
                630f, 140f, 830f, 375f, 0.85f, 95f,
                630f, 40f, 1240f, 66f, 0.75f, 95f,
            ),
            floatArrayOf(
                604f, 244f, 900f, 360f, 0.88f, 95f,
                604f, 660f, 1185f, 330f, 0.74f, 95f,
                604f, 985f, 560f, 56f, 0.95f, 95f,
            ),
        )
    }
}
