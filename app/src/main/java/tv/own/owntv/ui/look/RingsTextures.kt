package tv.own.owntv.ui.look

import java.lang.ref.SoftReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Deterministic procedural texture bakers for the Rings background:
 * - disc (1024x1024 RGBA8 + custom mip chain preserving hair-thin tracks and threads)
 * - paper (512x512 RGBA8: fine tooth with curling hairs, low-frequency clouds, coarse hairs, dither alpha)
 * Ported directly from rings-core.js with zero bundled binary assets.
 */

internal class RingsRng(private var state: Int) {
    fun next(): Double {
        state += 0x6D2B79F5
        var t = (state xor (state ushr 15)) * (1 or state)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        val u = (t xor (t ushr 14)).toLong() and 0xFFFF_FFFFL
        return u.toDouble() / 4294967296.0
    }
}

internal object RingsTextures {
    const val DISC_W = 1024
    const val DISC_H = 1024
    const val PAPER_N = 512
    const val REPEAT = 4
    private const val TAU = PI * 2.0

    private class YearRing(
        val at: Double,
        val w: Double,
        val hard: Double,
        val bend: Double,
        val much: Double,
        val fine: Boolean,
        val tilt: Double,
        val wvK: IntArray,
        val wvP: DoubleArray,
        val pale: Boolean,
    )

    private fun clamp(x: Double, a: Double = 0.0, b: Double = 1.0): Double = min(b, max(a, x))
    private fun mix(a: Double, b: Double, t: Double): Double = a + (b - a) * t
    private fun sm(a: Double, b: Double, x: Double): Double {
        val t = clamp((x - a) / (b - a))
        return t * t * (3.0 - 2.0 * t)
    }

    private fun jsRound(x: Double): Int = floor(x + 0.5).toInt()
    private fun toByte(v: Double): Byte = clamp(v * 255.0 + 0.5, 0.0, 255.0).toInt().toByte()

    /**
     * Generates the base 1024x1024 RGBA8 disc texture:
     * R = pigment year rings, G = hair-thin tracks/blades/sparks, B = hot-line threads, A = per-ring cut tilt.
     */
    fun bakeDisc(check: () -> Unit = {}): ByteArray {
        val r = RingsRng(20267)
        val out = ByteArray(DISC_W * DISC_H * 4)

        fun kind(x: Double): Int = when {
            x < 232.0 -> 0
            x < 438.0 -> 1
            x < 654.0 -> 2
            x < 836.0 -> 3
            else -> 4
        }

        val meanArr = doubleArrayOf(27.0, 7.5, 12.5, 5.2, 15.0)
        val spreadArr = doubleArrayOf(0.35, 0.42, 0.8, 0.22, 0.6)
        val leastArr = doubleArrayOf(13.0, 3.6, 3.4, 3.8, 5.0)
        val gapProb = doubleArrayOf(0.05, 0.05, 0.12, 0.04, 0.46)
        val hardArr = doubleArrayOf(0.30, 0.42, 0.55, 0.60, 0.80)
        val bendArr = doubleArrayOf(1.7, 1.3, 1.6, 1.0, 1.5)

        val years = ArrayList<YearRing>(96)
        var at = 0.0
        var slow = 0.0
        while (at < DISC_W) {
            val k = kind(at)
            slow = slow * 0.75 + (r.next() - 0.5) * 0.9
            var w = max(leastArr[k], meanArr[k] * exp((slow + (r.next() - 0.5) * 1.3) * spreadArr[k]))
            if (at + w > DISC_W - 4.0) w = DISC_W - at
            val gap = r.next() < gapProb[k]
            val hard = hardArr[k] * (0.55 + 0.45 * r.next())
            val bend = bendArr[k] + 1.6 * r.next()
            val much = if (gap) (if (k == 4) 0.06 + 0.10 * r.next() else 0.50) else 0.86 + 0.14 * r.next()
            val fine = k == 0 || (k == 2 && r.next() < 0.4)
            val tilt = r.next()
            val wvK = IntArray(3)
            val wvP = DoubleArray(3)
            for (i in 0 until 3) {
                wvK[i] = 1 + floor(r.next() * 3.0).toInt()
                wvP[i] = r.next() * TAU
            }
            years.add(YearRing(at, w, hard, bend, much, fine, tilt, wvK, wvP, gap))
            at += w
        }
        val y0 = years[0]
        years.add(YearRing(DISC_W.toDouble(), y0.w, y0.hard, y0.bend, y0.much, y0.fine, y0.tilt, y0.wvK, y0.wvP, y0.pale))

        // Gentle coherent wobble so no ring looks compass-drawn.
        val leanK = intArrayOf(1, 2, 3)
        val leanA = doubleArrayOf(2.6, 1.3, 0.55)
        val leanM = doubleArrayOf(1.0, -2.0, 3.0)
        val leanP = doubleArrayOf(r.next() * TAU, r.next() * TAU, r.next() * TAU)

        fun off(x: Double, th: Double): Double {
            var s = 0.0
            for (i in 0 until 3) {
                s += leanA[i] * cos(leanK[i] * th * TAU + leanM[i] * x / DISC_W * TAU + leanP[i])
            }
            return s
        }

        val crowd = doubleArrayOf(0.45, 1.5, 1.0, 1.15, 0.75)
        fun place(): Double {
            while (true) {
                val x = r.next() * DISC_W
                if (r.next() * 1.5 < crowd[kind(x)]) return x
            }
        }

        val tr = FloatArray(DISC_W * DISC_H)
        val th = FloatArray(DISC_W * DISC_H)

        fun lay(
            buf: FloatArray,
            x: Double,
            w: Double,
            from: Double,
            len: Double,
            peak: Double,
            shape: (Double, Int) -> Double,
        ) {
            val n = max(8, jsRound(len * DISC_H))
            val a0 = jsRound(from * DISC_H)
            val rad = ceil(w * 2.6).toInt()
            val invN = 1.0 / (n - 1)
            for (s in 0 until n) {
                val e = peak * shape(s * invN, s)
                if (e < 0.004) continue
                val j = (a0 + s) and (DISC_H - 1)
                val c = x + off(x, j.toDouble() / DISC_H)
                val xi = jsRound(c)
                val rowOff = j * DISC_W
                for (i in -rad..rad) {
                    val q = (xi + i - c) / w
                    val p = rowOff + ((xi + i) and (DISC_W - 1))
                    val v = (e * exp(-q * q)).toFloat()
                    if (v > buf[p]) buf[p] = v
                }
            }
        }

        val longShape: (Double, Int) -> Double = { u, _ ->
            min(1.0, min(u, 1.0 - u) * 7.0).pow(1.3)
        }

        fun makeTail(flip: Boolean): (Double, Int) -> Double = { u0, _ ->
            val u = if (flip) 1.0 - u0 else u0
            min(1.0, u * 90.0) * (0.06 + 0.94 * (1.0 - u).pow(2.6)) * min(1.0, (1.0 - u) * 12.0)
        }

        fun makeDash(beat: Int, duty: Double): (Double, Int) -> Double {
            val each = DoubleArray(64) { if (r.next() < 0.22) 0.0 else 0.4 + 0.6 * r.next() }
            return { u, s ->
                val f = s.toDouble() / beat
                val k = f.toInt()
                val q = f - k
                each[k and 63] * sm(0.0, 0.16, q) * (1.0 - sm(duty, duty + 0.16, q)) * min(1.0, min(u, 1.0 - u) * 9.0)
            }
        }

        fun makeBlade(flip: Boolean): (Double, Int) -> Double = { u0, _ ->
            val u = if (flip) 1.0 - u0 else u0
            if (u < 0.10) sm(0.0, 0.10, u).let { it * it } else (1.0 - (u - 0.10) / 0.90).pow(2.2)
        }

        check()
        for (i in 0 until 170) {
            val p = 0.20 + 0.60 * r.next().pow(1.8)
            val px = place()
            val pw = 0.80 + 0.35 * r.next()
            val pf = r.next()
            val pl = 0.18 + 0.6 * r.next()
            val shape = if (r.next() < 0.42) {
                makeDash(12 + (r.next() * 30.0).toInt(), 0.3 + 0.45 * r.next())
            } else if (r.next() < 0.45) {
                makeTail(r.next() < 0.5)
            } else {
                longShape
            }
            lay(tr, px, pw, pf, pl, p, shape)
        }
        check()
        for (i in 0 until 56) {
            val px = place()
            val pw = 0.85 + 0.35 * r.next()
            val pf = r.next()
            val pl = 0.12 + 0.30 * r.next()
            val peak = 0.62 + 0.38 * r.next()
            val shape = if (r.next() < 0.62) makeTail(r.next() < 0.5) else makeDash(9 + (r.next() * 16.0).toInt(), 0.4)
            lay(tr, px, pw, pf, pl, peak, shape)
        }
        // Stitched tracks.
        for (i in 0 until 26) {
            val x = place()
            val n = 1 + (r.next() * 2.4).toInt()
            for (k in 0 until n) {
                lay(
                    tr, x + k * (3.0 + 2.0 * r.next()), 0.8 + 0.25 * r.next(), r.next(),
                    0.45 + 0.5 * r.next(), 0.42 + 0.45 * r.next(),
                    makeDash(6 + (r.next() * 9.0).toInt(), 0.34 + 0.2 * r.next()),
                )
            }
        }
        // Blades.
        for (i in 0 until 15) {
            val x = (i + 0.2 + 0.6 * r.next()) / 15.0 * DISC_W
            val f = r.next() < 0.5
            val a = (i * 0.382) % 1.0
            val l = 0.20 + 0.16 * r.next()
            val blade = makeBlade(f)
            lay(tr, x, 1.25, a, l, 1.0, blade)
            lay(tr, x + 2.6, 0.8, a + 0.01, l * 0.8, 0.30, blade)
        }
        check()
        // Short sparks.
        val sparkShape: (Double, Int) -> Double = { u, _ ->
            val s = sin(PI * clamp(u * 0.8 + 0.1))
            s * s
        }
        for (i in 0 until 1150) {
            val x = place()
            val l = (1.5 + 5.0 * r.next().pow(3.0)) / DISC_H
            val w = 0.78 + 0.45 * r.next().pow(3.0)
            val from = r.next()
            val peak = 0.30 + 0.70 * r.next().pow(2.2)
            lay(tr, x, w, from, max(l, 2.6 / DISC_H), peak, sparkShape)
        }
        check()

        // Threads for the hot line.
        var tx = 0.0
        val thK = IntArray(3)
        val thP = DoubleArray(3)
        while (tx < DISC_W) {
            val b = 0.35 + 0.65 * r.next().pow(1.4)
            for (k in 0 until 3) {
                thK[k] = 1 + floor(r.next() * 5.0).toInt()
                thP[k] = r.next() * TAU
            }
            val w = 0.75 + 0.55 * r.next()
            for (j in 0 until DISC_H) {
                val u = j.toDouble() / DISC_H
                var n = 0.5
                for (k in 0 until 3) n += cos(thK[k] * u * TAU + thP[k]) / 5.0
                val e = b * clamp(n * 1.15)
                val c = tx + off(tx, u)
                val xi = jsRound(c)
                val rowOff = j * DISC_W
                for (i in -2..2) {
                    val q = (xi + i - c) / w
                    val p = rowOff + ((xi + i) and (DISC_W - 1))
                    val v = (e * exp(-q * q)).toFloat()
                    if (v > th[p]) th[p] = v
                }
            }
            tx += 1.7 + 2.4 * r.next()
        }
        check()

        // Year rings + combine all 4 channels.
        val eArr = FloatArray(years.size)
        val mArr = FloatArray(years.size)
        val pOut = DoubleArray(2)
        val qOut = DoubleArray(2)
        val lastYear = years.size - 2

        fun evalYear(idx: Int, radVal: Double, dst: DoubleArray) {
            val y = years[idx]
            val w = max(1e-4, (eArr[idx + 1] - eArr[idx]).toDouble())
            val t = clamp((radVal - eArr[idx]) / w)
            var v = mArr[idx] * mix(1.0 - 0.72 * y.hard, 1.0, t.pow(y.bend))
            if (y.fine && w > 9.0) {
                v *= 1.0 - 0.10 * (0.5 + 0.5 * cos((radVal - eArr[idx]) * TAU / 4.6)) * (1.0 - t)
            }
            dst[0] = v
            dst[1] = y.tilt
        }

        for (j in 0 until DISC_H) {
            if ((j and 63) == 0) check()
            val a = j.toDouble() / DISC_H
            for (idx in years.indices) {
                val yr = years[idx]
                eArr[idx] = (yr.at + off(yr.at, a)).toFloat()
                var n = 0.0
                for (k in 0 until 3) n += cos(yr.wvK[k] * a * TAU + yr.wvP[k]) / 3.0
                mArr[idx] = clamp(yr.much * (1.0 + (if (yr.pale) 0.8 else 0.20) * n)).toFloat()
            }
            eArr[years.size - 1] = eArr[0] + DISC_W

            var idx = 0
            val rowOff = j * DISC_W
            for (x in 0 until DISC_W) {
                var radVal = x + 0.5
                if (radVal < eArr[0]) radVal += DISC_W
                if (radVal < eArr[idx]) idx = 0
                while (idx < lastYear && radVal >= eArr[idx + 1]) idx++
                evalYear(idx, radVal, pOut)
                val d = eArr[idx + 1] - radVal
                val b = radVal - eArr[idx]
                if (d < 0.8) {
                    val nxt = if (idx == lastYear) 0 else idx + 1
                    val rNxt = if (idx == lastYear) radVal - DISC_W else radVal
                    evalYear(nxt, rNxt, qOut)
                    val k = 0.5 - d / 1.6
                    pOut[0] = mix(pOut[0], qOut[0], k)
                    pOut[1] = mix(pOut[1], qOut[1], k)
                } else if (b < 0.8) {
                    val prv = if (idx > 0) idx - 1 else lastYear
                    val rPrv = if (idx > 0) radVal else radVal + DISC_W
                    evalYear(prv, rPrv, qOut)
                    val k = 0.5 - b / 1.6
                    pOut[0] = mix(pOut[0], qOut[0], k)
                    pOut[1] = mix(pOut[1], qOut[1], k)
                }
                val z = rowOff + x
                val o = z * 4
                out[o] = toByte(pOut[0])
                out[o + 1] = toByte(clamp(tr[z].toDouble()))
                out[o + 2] = toByte(clamp(th[z].toDouble()))
                out[o + 3] = toByte(pOut[1])
            }
        }
        return out
    }

    /**
     * Builds the full mipmap pyramid for the 1024x1024 disc texture (11 levels: 1024 down to 1).
     * In levels 1..3, hair tracks (G) and hot threads (B) keep 75% of the brighter radial neighbour so thin lines survive.
     */
    fun shrinkDisc(full: ByteArray): Array<ByteArray> {
        val levels = ArrayList<ByteArray>(11)
        levels.add(full)
        var a = full
        var w = DISC_W
        var h = DISC_H
        var n = 1
        while (w > 1 || h > 1) {
            val nw = max(1, w shr 1)
            val nh = max(1, h shr 1)
            val b = ByteArray(nw * nh * 4)
            for (y in 0 until nh) {
                for (x in 0 until nw) {
                    val p = (y * 2 * w + x * 2) * 4
                    val q = p + 4
                    val r = p + w * 4
                    val s = r + 4
                    val o = (y * nw + x) * 4
                    for (k in 0 until 4) {
                        val ap = a[p + k].toInt() and 0xFF
                        val aq = a[q + k].toInt() and 0xFF
                        val ar = a[r + k].toInt() and 0xFF
                        val av = a[s + k].toInt() and 0xFF
                        val m = (ap + aq + ar + av) * 0.25
                        val v = if ((k == 1 || k == 2) && n < 4) {
                            0.25 * m + 0.75 * (max(ap, aq) + max(ar, av)) * 0.5 + 0.5
                        } else {
                            m + 0.5
                        }
                        b[o + k] = v.toInt().coerceIn(0, 255).toByte()
                    }
                }
            }
            levels.add(b)
            a = b
            w = nw
            h = nh
            n++
        }
        return levels.toTypedArray()
    }

    /**
     * Generates the 512x512 RGBA8 repeating paper texture:
     * R = equalized tooth with curling hairs, G = smooth clouds, B = coarse curls, A = uniform dither noise.
     */
    fun bakePaper(check: () -> Unit = {}): ByteArray {
        val n = PAPER_N
        val count = n * n
        val rng = RingsRng(20261230)

        fun white(): FloatArray = FloatArray(count) { (rng.next() + rng.next() + rng.next() - 1.5).toFloat() }

        fun blur(src: FloatArray, sigma: Double): FloatArray {
            val rad = ceil(sigma * 2.6).toInt()
            val kernel = FloatArray(rad * 2 + 1)
            var sum = 0.0
            for (i in -rad..rad) {
                val kv = exp(-(i * i) / (2.0 * sigma * sigma))
                kernel[i + rad] = kv.toFloat()
                sum += kv
            }
            val invSum = (1.0 / sum).toFloat()
            val tmp = FloatArray(count)
            val mask = n - 1
            for (y in 0 until n) {
                val rowOff = y * n
                for (x in 0 until n) {
                    var v = 0f
                    for (i in -rad..rad) v += kernel[i + rad] * src[rowOff + ((x + i) and mask)]
                    tmp[rowOff + x] = v * invSum
                }
            }
            val dst = FloatArray(count)
            for (y in 0 until n) {
                val rowOff = y * n
                for (x in 0 until n) {
                    var v = 0f
                    for (i in -rad..rad) v += kernel[i + rad] * tmp[((y + i) and mask) * n + x]
                    dst[rowOff + x] = v * invSum
                }
            }
            return dst
        }

        fun unit(a: FloatArray): FloatArray {
            var mean = 0.0
            for (v in a) mean += v
            mean /= a.size
            var variance = 0.0
            for (v in a) {
                val d = v - mean
                variance += d * d
            }
            val std = sqrt(variance / a.size).let { if (it == 0.0) 1.0 else it }
            val invStd = (1.0 / std).toFloat()
            val mf = mean.toFloat()
            for (i in a.indices) a[i] = (a[i] - mf) * invStd
            return a
        }

        // O(N) 16-bit histogram equalization matching uniform rank CDF to < 0.0005 without boxing.
        val hist = IntArray(65536)
        fun even(a: FloatArray): FloatArray {
            var lo = Float.POSITIVE_INFINITY
            var hi = Float.NEGATIVE_INFINITY
            for (v in a) {
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            val span = (hi - lo).let { if (it < 1e-12f) 1f else it }
            val scale = 65535f / span
            hist.fill(0)
            for (v in a) {
                val b = ((v - lo) * scale).toInt().coerceIn(0, 65535)
                hist[b]++
            }
            var acc = 0
            for (i in hist.indices) {
                val c = hist[i]
                hist[i] = acc + (c shr 1)
                acc += c
            }
            val invN = 1f / (a.size - 1).coerceAtLeast(1)
            val out = FloatArray(a.size)
            for (i in a.indices) {
                val b = ((a[i] - lo) * scale).toInt().coerceIn(0, 65535)
                out[i] = (hist[b] * invN).coerceIn(0f, 1f)
            }
            return out
        }

        fun smallCloud(steps: Int): FloatArray {
            val m = 64
            var b = FloatArray(m * m) { (rng.next() - 0.5).toFloat() }
            var c = FloatArray(m * m)
            for (step in 0 until steps) {
                for (y in 0 until m) {
                    val ym = ((y + 1) and 63) * m
                    val yp = ((y + 63) and 63) * m
                    val y0 = y * m
                    for (x in 0 until m) {
                        val xm = (x + 1) and 63
                        val xp = (x + 63) and 63
                        c[y0 + x] = (b[y0 + xm] + b[y0 + xp] + b[ym + x] + b[yp + x] + 2f * b[y0 + x]) / 6f
                    }
                }
                val tmp = b; b = c; c = tmp
            }
            val out = FloatArray(count)
            for (y in 0 until n) {
                val vf = y / 8.0
                val j = vf.toInt()
                val g = (vf - j).toFloat()
                val j0 = j * m
                val j1 = ((j + 1) and 63) * m
                val rowOff = y * n
                for (x in 0 until n) {
                    val uf = x / 8.0
                    val i = uf.toInt()
                    val f = (uf - i).toFloat()
                    val i1 = (i + 1) and 63
                    val top = b[j0 + i] + (b[j0 + i1] - b[j0 + i]) * f
                    val bot = b[j1 + i] + (b[j1 + i1] - b[j1 + i]) * f
                    out[rowOff + x] = top + (bot - top) * g
                }
            }
            return even(out)
        }

        check()
        val fine = unit(blur(white(), 0.55))
        check()
        val mid = unit(blur(white(), 1.25))
        check()
        val soft = unit(blur(white(), 4.5))
        check()
        val cloud = smallCloud(14)

        val hair = FloatArray(count)
        val big = FloatArray(count)
        val mask = n - 1

        fun dot(a: FloatArray, x: Double, y: Double, w: Double, v: Double) {
            val xi = jsRound(x)
            val yi = jsRound(y)
            val invW2 = 1.0 / (w * w * 0.9)
            for (j in -2..2) {
                val dy = yi + j - y
                val rowOff = ((yi + j) and mask) * n
                for (i in -2..2) {
                    val dx = xi + i - x
                    val q = (v * exp(-(dx * dx + dy * dy) * invW2)).toFloat()
                    val p = rowOff + ((xi + i) and mask)
                    if (abs(q) > abs(a[p])) a[p] = q
                }
            }
        }

        fun lay(a: FloatArray, strokes: Int, l0: Double, l1: Double, bend: Double, w: Double, v: Double) {
            for (k in 0 until strokes) {
                var x = rng.next() * n
                var y = rng.next() * n
                var t = rng.next() * TAU
                var b = (rng.next() - 0.5) * bend
                val len = mix(l0, l1, rng.next().let { it * it })
                val vv = v * mix(0.45, 1.0, rng.next())
                var s = 0.0
                while (s < len) {
                    dot(a, x, y, w, vv * min(1.0, min(s / 3.0, (len - s) / 3.0)))
                    x += cos(t) * 0.5
                    y += sin(t) * 0.5
                    t += b * 0.5
                    b += (rng.next() - 0.5) * bend * 0.22
                    s += 0.5
                }
            }
        }

        check()
        lay(hair, 1300, 6.0, 18.0, 0.46, 0.56, 1.7)
        lay(hair, 1500, 5.0, 16.0, 0.48, 0.56, -1.7)
        lay(hair, 150, 30.0, 90.0, 0.07, 0.60, 1.8)
        lay(hair, 90, 30.0, 80.0, 0.08, 0.58, -1.6)
        check()
        lay(big, 1500, 9.0, 24.0, 0.34, 1.15, 2.1)
        lay(big, 1700, 8.0, 22.0, 0.36, 1.15, -2.1)
        lay(big, 150, 30.0, 90.0, 0.07, 0.9, 2.0)
        check()

        val h = FloatArray(count)
        for (i in 0 until count) h[i] = fine[i] + mid[i] * 0.22f + soft[i] * 0.10f + hair[i]
        val tooth = even(h)
        val wide = unit(blur(white(), 1.9))
        for (i in 0 until count) h[i] = wide[i] * 0.9f + soft[i] * 0.25f + big[i]
        val coarse = even(h)

        val out = ByteArray(count * 4)
        for (i in 0 until count) {
            val o = i * 4
            out[o] = toByte(tooth[i].toDouble())
            out[o + 1] = toByte(cloud[i].toDouble())
            out[o + 2] = toByte(coarse[i].toDouble())
            out[o + 3] = (rng.next() * 255.99).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }
}

/** Soft-referenced cache so RingsStill and RingsLive never bake the same static textures twice back-to-back. */
internal object RingsBakeCache {
    @Volatile
    private var discRef: SoftReference<ByteArray>? = null

    @Volatile
    private var paperRef: SoftReference<ByteArray>? = null

    fun disc0(check: () -> Unit = {}): ByteArray {
        discRef?.get()?.let { return it }
        val baked = RingsTextures.bakeDisc(check)
        synchronized(this) {
            discRef?.get()?.let { return it }
            discRef = SoftReference(baked)
            return baked
        }
    }

    fun paper(check: () -> Unit = {}): ByteArray {
        paperRef?.get()?.let { return it }
        val baked = RingsTextures.bakePaper(check)
        synchronized(this) {
            paperRef?.get()?.let { return it }
            paperRef = SoftReference(baked)
            return baked
        }
    }

    @Synchronized
    fun clear() {
        discRef = null
        paperRef = null
    }
}
