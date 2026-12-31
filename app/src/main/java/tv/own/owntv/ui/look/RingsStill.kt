package tv.own.owntv.ui.look

import android.graphics.Bitmap
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * CPU still painter for the Rings background: renders the exact resting seed-0 pose for each LookScreen so
 * still pictures, low-memory boxes, and the handover to the live OpenGL surface match seamlessly.
 */

internal class RingsStill {
    private val params = DoubleArray(RingsIdx.N)
    private val pigments = RingsPigments()
    private val lutFloats = FloatArray(RingsLut.SLOT_SIZE * 3)
    private val sv = DoubleArray(15)
    private val sm = DoubleArray(15)

    fun make(request: LookRequest, small: Boolean, check: () -> Unit): List<Bitmap> {
        val picture = request.picture
        val half = small && picture.width > SMALL_PICTURE
        val shift = if (half) 1 else 0
        val outW = picture.width shr shift
        val outH = picture.height shr shift
        val disc0 = RingsBakeCache.disc0(check)
        val paper = RingsBakeCache.paper(check)
        check()
        val scene = RingsScenes.sceneForPicture(picture)
        val pixels = IntArray(outW * outH)
        paintToPixels(
            scene = scene,
            choice = request.choice,
            tokens = request.tokens,
            left = picture.left,
            top = picture.top + request.lower,
            width = picture.width,
            height = picture.height,
            half = half,
            disc0 = disc0,
            paper = paper,
            outPixels = pixels,
            check = check,
        )
        val soft = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        soft.setHasAlpha(false)
        try {
            soft.setPixels(pixels, 0, outW, 0, 0, outW, outH)
            return listOf(soft.copy(Bitmap.Config.HARDWARE, false) ?: throw IOException("no graphics memory"))
        } finally {
            soft.recycle()
        }
    }

    /**
     * Evaluates the resting seed-0 Rings shader analytically into [outPixels] (opaque ARGB).
     * Pure Kotlin (no Android classes) so unit tests can verify exact colors, contrast, and opacity.
     */
    fun paintToPixels(
        scene: RingsSceneId,
        choice: LookChoice,
        tokens: LookTokens,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        half: Boolean,
        disc0: ByteArray,
        paper: ByteArray,
        outPixels: IntArray,
        check: () -> Unit = {},
    ) {
        RingsScenes.compile(params, scene, tokens.isLight, seed = 0, strength = choice.strength)
        RingsLut.pigments(choice, tokens, pigments)
        RingsLut.fillRows(pigments, tokens.page, null, lutFloats, 0, RingsLut.HEIGHT, sv, sm)

        val x = params
        val step = if (half) 2 else 1
        val outW = width / step
        val outH = height / step
        val dev = step.toDouble()

        val pageArgb = tokens.page or (0xFF shl 24)
        val pgR = (tokens.page shr 16 and 255) / 255.0
        val pgG = (tokens.page shr 8 and 255) / 255.0
        val pgB = (tokens.page and 255) / 255.0

        val standX = x[RingsIdx.X]
        val standY = x[RingsIdx.Y]
        val rad = exp(x[RingsIdx.SIZE])
        val squash = x[RingsIdx.SQUASH]
        val invSquash = 1.0 / squash
        val roll = x[RingsIdx.ROLL]
        val cosRoll = cos(roll)
        val sinRoll = sin(roll)
        val dir = x[RingsIdx.DIR]

        val exDir = cos(dir) * rad
        val eyDir = sin(dir) * squash * rad
        val cx = standX - (exDir * cosRoll - eyDir * sinRoll)
        val cy = standY - (exDir * sinRoll + eyDir * cosRoll)

        val before = max(1.0, x[RingsIdx.BEFORE])
        val after = max(1.0, x[RingsIdx.AFTER])
        val invBefore = 1.0 / before
        val invAfter = 1.0 / after
        val floorVal = x[RingsIdx.FLOOR]
        val zAng = min(PI, after * 1.12 / rad)
        val aAng = if (floorVal > 0.004) TAU - zAng else min(TAU - zAng, before * 1.12 / rad)
        val thMin = dir - aAng
        val thSpan = aAng + zAng

        val bR0 = DoubleArray(RingsIdx.BANDS)
        val bW = DoubleArray(RingsIdx.BANDS)
        val bWin = DoubleArray(RingsIdx.BANDS)
        val bTurn = DoubleArray(RingsIdx.BANDS)
        val bMuch = DoubleArray(RingsIdx.BANDS)
        val bInvIn = DoubleArray(RingsIdx.BANDS)
        val bInvOut = DoubleArray(RingsIdx.BANDS)
        val bAskew = DoubleArray(RingsIdx.BANDS)
        val bFrom = DoubleArray(RingsIdx.BANDS)
        val bTo = DoubleArray(RingsIdx.BANDS)
        val bAskPhase = DoubleArray(RingsIdx.BANDS)
        val bLagBase = DoubleArray(RingsIdx.BANDS)

        var rAcc = rad + x[RingsIdx.START]
        val inside = rAcc
        var minBandR = Double.POSITIVE_INFINITY
        var maxBandR = Double.NEGATIVE_INFINITY
        for (b in 0 until RingsIdx.BANDS) {
            val p = RingsIdx.B0 + b * RingsIdx.BN
            val wide = x[p] > 0.5 && x[p + RingsIdx.JMUCH] > 0.004
            val g = x[p + RingsIdx.JGAP]
            val w = max(0.0, x[p])
            rAcc += g
            val rStart = max(1.0, rAcc)
            bR0[b] = rStart
            bW[b] = if (wide) w else 0.0
            bWin[b] = x[p + RingsIdx.JWIN]
            val turn = (RingsDisc.hash(1, 9.1 + b) + 1.0) * 0.5
            bTurn[b] = turn
            bMuch[b] = x[p + RingsIdx.JMUCH]
            bInvIn[b] = 1.0 / max(1.2, x[p + RingsIdx.JSOFT_IN])
            bInvOut[b] = 1.0 / max(1.2, x[p + RingsIdx.JSOFT_OUT])
            val askew = x[p + RingsIdx.JASKEW]
            bAskew[b] = askew
            bFrom[b] = x[p + RingsIdx.JFROM].coerceIn(0.0, 1.0)
            bTo[b] = x[p + RingsIdx.JTO].coerceIn(0.0, 1.0)
            bAskPhase[b] = turn * TAU / RingsTextures.REPEAT * -4.0 + b
            val f = (b * 0.4 + 0.2) - floor(b * 0.4 + 0.2)
            bLagBase[b] = 1.0 + 0.16 * (f * 2.0 - 1.0)
            rAcc += w
            if (wide) {
                val absAsk = kotlin.math.abs(askew)
                if (rStart - absAsk < minBandR) minBandR = rStart - absAsk
                if (rStart + w + absAsk > maxBandR) maxBandR = rStart + w + absAsk
            }
        }

        val lamp = x[RingsIdx.LAMP]
        val invLampW = 1.0 / max(1.0, x[RingsIdx.LAMP_W])
        val hotR = inside + x[RingsIdx.HOT_AT]
        val hotW = x[RingsIdx.HOT_W]
        val hot = x[RingsIdx.HOT]
        val hasHot = hot >= 0.001
        val invHotBefore = 1.0 / max(1.0, x[RingsIdx.HOT_BEFORE])
        val invHotAfter = 1.0 / max(1.0, x[RingsIdx.HOT_AFTER])
        val tracks = x[RingsIdx.TRACKS]

        val calmX = x[RingsIdx.CALM_X]
        val calmY = x[RingsIdx.CALM_Y]
        val calmX2 = calmX + x[RingsIdx.CALM_W]
        val calmY2 = calmY + x[RingsIdx.CALM_H]
        val calmAmt = x[RingsIdx.CALM]
        val invCalmFall = 1.0 / max(1.0, x[RingsIdx.CALM_FALL])
        val clockAmt = x[RingsIdx.CLOCK]
        val footX = x[RingsIdx.FOOT_X]
        val footAmt = x[RingsIdx.FOOT]
        val railAmt = x[RingsIdx.RAIL]
        val railTo = max(1.0, x[RingsIdx.RAIL_TO])
        val railFrom = railTo * 0.385
        val invRailSpan = 1.0 / max(1.0, railTo - railFrom)

        val bite = x[RingsIdx.BITE]
        val soft = x[RingsIdx.SOFT]
        val invTwoSoft = 1.0 / max(1e-6, 2.0 * soft)
        val body = x[RingsIdx.BODY]
        val lit = x[RingsIdx.LIT]
        val fineX = x[RingsIdx.TILT_W] / max(1.0, x[RingsIdx.LAMP_W])
        val fineY = x[RingsIdx.JITTER]
        val fineZ = x[RingsIdx.GRAIN_HUE]
        val fineW = x[RingsIdx.SHINE]
        val carve = x[RingsIdx.CARVE]
        val coarse = x[RingsIdx.COARSE]
        val invCover = 1.0 / COVER

        val dSample = DoubleArray(4)
        val pSample = DoubleArray(4)
        val cSample = DoubleArray(3)

        for (sy in 0 until outH) {
            if ((sy and 15) == 0) check()
            val py = top + (sy + 0.5) * step
            val fragY = (1080.0 - py) / step
            val rowOff = sy * outW

            for (sx in 0 until outW) {
                val px = left + (sx + 0.5) * step
                val dx = px - cx
                val dy = py - cy
                val ux = dx * cosRoll + dy * sinRoll
                val uy = (-dx * sinRoll + dy * cosRoll) * invSquash
                val rr = hypot(ux, uy)
                if (rr < minBandR || rr > maxBandR) {
                    outPixels[rowOff + sx] = pageArgb
                    continue
                }

                val thBase = kotlin.math.atan2(uy, ux)
                var dTh = (thBase - thMin) % TAU
                if (dTh < 0.0) dTh += TAU
                if (dTh > thSpan) {
                    outPixels[rowOff + sx] = pageArgb
                    continue
                }
                val th = thMin + dTh

                var hitAny = false
                var accR = pgR
                var accG = pgG
                var accB = pgB

                // Lazily evaluated per-pixel values (computed once if any band hits).
                var hasPixelState = false
                var still = 1.0
                var along = 0.0
                var pxScale = 1.0
                var hHot = 0.0
                var halfAng = 0.0
                var nXBase = 0.0
                var fastY = 1.0
                var hotWNow = hotW
                var hotV = hotW
                var hotGain = 0.0

                for (b in 0 until RingsIdx.BANDS) {
                    val w = bW[b]
                    if (w <= 0.0) continue
                    val askew = bAskew[b]
                    val r = if (askew != 0.0) rr - askew * cos(th - bAskPhase[b]) else rr
                    val r0 = bR0[b]
                    if (r < r0 || r > r0 + w) continue

                    if (!hasPixelState) {
                        hasPixelState = true
                        still = evalStill(
                            px, py,
                            calmX, calmY, calmX2, calmY2, calmAmt, invCalmFall,
                            clockAmt, footX, footAmt, railAmt, railFrom, invRailSpan,
                        )
                        along = (th - dir) * rad
                        pxScale = hypot(cos(th), sin(th) * invSquash) * dev
                        hHot = if (hasHot) fall(if (along < 0.0) -along * invHotBefore else along * invHotAfter) else 0.0
                        halfAng = (along - lamp) * 0.5 / rad
                        nXBase = 2.0 * rad * sin(halfAng) * invLampW
                        fastY = cos(halfAng)
                        hotWNow = hotW * (0.35 + 0.65 * hHot)
                        hotV = max(hotWNow, 0.8 * pxScale)
                        val still2 = still * still
                        hotGain = hHot * hot * still2 * (1.0 + (hotWNow / hotV - 1.0) * 0.5)
                        sampleRgbaRepeat(paper, RingsTextures.PAPER_N, RingsTextures.PAPER_N, px / step - 0.5, fragY - 0.5, pSample)
                    }

                    val atY = (r - r0) / w
                    val lag = bLagBase[b] + 0.05 * atY
                    val sEnv = (if (along < 0.0) -along * invBefore else along * invAfter) * lag
                    val env = floorVal + (1.0 - floorVal) * fall(sEnv)
                    val out1 = 1.0 - env
                    val trim = out1 * out1 * 0.14 * w

                    val a1 = ((w * atY - trim) * bInvIn[b]).coerceIn(0.0, 1.0)
                    val a2 = ((w * (1.0 - atY) - trim) * bInvOut[b]).coerceIn(0.0, 1.0)
                    val e = a1 * (2.0 - a1) * a2 * (2.0 - a2)
                    if (e <= 1e-6) continue

                    val uTex = (bWin[b] + w * atY * RingsIdx.DENSE) - 0.5
                    val vTex = (th * 0.6366197723675814 + bTurn[b]) * RingsTextures.DISC_H - 0.5
                    sampleRgbaRepeat(disc0, RingsTextures.DISC_W, RingsTextures.DISC_H, uTex, vTex, dSample)

                    val mX = bMuch[b] * still
                    var q = mX * e * (0.90 + 0.20 * pSample[1]) * (env * 1.26 - dSample[3] * 0.26).coerceIn(0.0, 1.0)
                    q *= 1.0 - (1.0 - dSample[0]) * carve * min(1.0, q * 1.25)
                    val full = min(1.0, q * 1.12)
                    val tooth = pSample[0] + (pSample[2] - pSample[0]) * coarse
                    val dryRaw = ((q * (1.0 + soft) - soft * 0.5 - tooth) + soft) * invTwoSoft
                    val dryT = dryRaw.coerceIn(0.0, 1.0)
                    val dry = dryT * dryT * (3.0 - 2.0 * dryT) * min(1.0, q * 14.0)
                    val load = full + (dry * (0.46 + 0.54 * full) - full) * bite * (1.0 - 0.88 * full * full)

                    val xLamp = nXBase + (dSample[3] - 0.5) * fineX * fastY
                    var sLamp = 1.0 / (1.0 + xLamp * xLamp)
                    sLamp *= sLamp
                    var tone = load * (body + (pSample[0] - 0.5) * 0.085 + (pSample[2] - 0.5) * 0.03) +
                        sLamp * lit * load * load * (0.09 + 0.27 * dSample[3])

                    val nW = tracks * sqrt(max(env, 0.0)) * still * still
                    val hair = dSample[1] * (fineW + sLamp) * nW * min(1.0, e * 3.0) * (0.30 + 0.70 * min(1.0, q * 3.0))
                    val nY = (r - hotR) / hotV
                    val c = 1.0 / (1.0 + nY * nY)
                    val c2 = c * c
                    val hotv = hotGain * e * (c * (0.12 + 0.30 * dSample[2]) + c2 * (0.12 + 0.90 * dSample[2]) + c2 * c2 * 0.70)
                    tone += (1.0 - tone) * min((hair + hotv) * (0.74 + 0.38 * pSample[0]), 1.0)

                    var a = min(1.0, tone * invCover)
                    a *= a * (3.0 - 2.0 * a)
                    if (a <= 1e-6) continue

                    val mW = bFrom[b] + (bTo[b] - bFrom[b]) * atY
                    val place = (mW + (dSample[3] - 0.5) * fineY + (tooth - 0.5) * fineZ).coerceIn(0.0, 1.0)
                    sampleLut(lutFloats, min(tone, 1.0) * (RingsLut.WIDTH - 1), place * (RingsLut.HEIGHT - 1), cSample)
                    val dither = (pSample[3] - 0.5) * 0.0039
                    val invA = 1.0 - a
                    accR = (cSample[0] + dither) * a + accR * invA
                    accG = (cSample[1] + dither) * a + accG * invA
                    accB = (cSample[2] + dither) * a + accB * invA
                    hitAny = true
                }

                outPixels[rowOff + sx] = if (!hitAny) {
                    pageArgb
                } else {
                    val ri = (accR * 255.0 + 0.5).toInt().coerceIn(0, 255)
                    val gi = (accG * 255.0 + 0.5).toInt().coerceIn(0, 255)
                    val bi = (accB * 255.0 + 0.5).toInt().coerceIn(0, 255)
                    (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }
    }

    private fun evalStill(
        px: Double,
        py: Double,
        calmX: Double,
        calmY: Double,
        calmX2: Double,
        calmY2: Double,
        calmAmt: Double,
        invCalmFall: Double,
        clockAmt: Double,
        footX: Double,
        footAmt: Double,
        railAmt: Double,
        railFrom: Double,
        invRailSpan: Double,
    ): Double {
        var still = 1.0
        if (calmAmt > 0.0) {
            val qx = max(max(calmX - px, px - calmX2), 0.0)
            val qy = max(max(calmY - py, py - calmY2), 0.0)
            val s = smooth01(hypot(qx, qy) * invCalmFall)
            still *= 1.0 - calmAmt * (1.0 - s)
        }
        if (clockAmt > 0.0) {
            val qx = max(max(1692.0 - px, px - 1880.0), 0.0)
            val qy = max(max(48.0 - py, py - 106.0), 0.0)
            val s = smooth01(hypot(qx, qy) / 170.0)
            still *= 1.0 - clockAmt * (1.0 - s)
        }
        if (footAmt > 0.0) {
            val qx = max(max(600.0 - px, px - footX), 0.0)
            val qy = max(max(990.0 - py, py - 1030.0), 0.0)
            val s = smooth01(hypot(qx, qy) / 130.0)
            still *= 1.0 - footAmt * (1.0 - s)
        }
        if (railAmt > 0.0) {
            val s = smooth01((px - railFrom) * invRailSpan)
            still *= 1.0 - railAmt * (1.0 - s)
        }
        return still
    }

    private fun sampleRgbaRepeat(tex: ByteArray, w: Int, h: Int, x: Double, y: Double, out: DoubleArray) {
        val wMask = w - 1
        val hMask = h - 1
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        val ix0 = x0 and wMask
        val ix1 = (x0 + 1) and wMask
        val iy0 = (y0 and hMask) * w
        val iy1 = ((y0 + 1) and hMask) * w
        val o00 = (iy0 + ix0) shl 2
        val o10 = (iy0 + ix1) shl 2
        val o01 = (iy1 + ix0) shl 2
        val o11 = (iy1 + ix1) shl 2
        val w00 = (1.0 - fx) * (1.0 - fy) * INV_255
        val w10 = fx * (1.0 - fy) * INV_255
        val w01 = (1.0 - fx) * fy * INV_255
        val w11 = fx * fy * INV_255
        for (c in 0 until 4) {
            out[c] = (tex[o00 + c].toInt() and 0xFF) * w00 +
                (tex[o10 + c].toInt() and 0xFF) * w10 +
                (tex[o01 + c].toInt() and 0xFF) * w01 +
                (tex[o11 + c].toInt() and 0xFF) * w11
        }
    }

    private fun sampleLut(lut: FloatArray, x: Double, y: Double, out: DoubleArray) {
        val xc = x.coerceIn(0.0, (RingsLut.WIDTH - 1).toDouble())
        val yc = y.coerceIn(0.0, (RingsLut.HEIGHT - 1).toDouble())
        val x0 = floor(xc).toInt()
        val y0 = floor(yc).toInt()
        val x1 = min(x0 + 1, RingsLut.WIDTH - 1)
        val y1 = min(y0 + 1, RingsLut.HEIGHT - 1)
        val fx = xc - x0
        val fy = yc - y0
        val o00 = (y0 * RingsLut.WIDTH + x0) * 3
        val o10 = (y0 * RingsLut.WIDTH + x1) * 3
        val o01 = (y1 * RingsLut.WIDTH + x0) * 3
        val o11 = (y1 * RingsLut.WIDTH + x1) * 3
        val w00 = (1.0 - fx) * (1.0 - fy)
        val w10 = fx * (1.0 - fy)
        val w01 = (1.0 - fx) * fy
        val w11 = fx * fy
        for (c in 0 until 3) {
            out[c] = lut[o00 + c] * w00 + lut[o10 + c] * w10 + lut[o01 + c] * w01 + lut[o11 + c] * w11
        }
    }

    private companion object {
        const val TAU = PI * 2.0
        const val INV_255 = 1.0 / 255.0
        const val COVER = 0.42
        const val SMALL_PICTURE = 960

        fun smooth01(t: Double): Double {
            val c = t.coerceIn(0.0, 1.0)
            return c * c * (3.0 - 2.0 * c)
        }

        fun fall(s: Double): Double {
            val c = s.coerceIn(0.0, 1.0)
            return 1.0 - c * c * (3.0 - 2.0 * c)
        }
    }
}
