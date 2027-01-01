package tv.own.owntv.ui.look

import android.graphics.Bitmap
import java.io.IOException
import java.lang.ref.SoftReference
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

/*
 * Procedural CPU still renderer for Flow.
 * Used when movement is off (LookMovement.STILL), on weak/small-memory devices (LookLevel.STILL), while live Flow
 * warms up, and on screens that always use the still picture (Player HUD, Programmes, Details popup).
 *
 * Rasterizes Catmull-Rom ribbon strips with the exact same (1 - s^2)^4 core and outer page-color wing as
 * look_flow_line_v.vert + look_flow_line_f.frag (top-left triangle fill rule, zero round-cap seams or chord kinks).
 */
internal object FlowStillPainter {
    private var cachedMesh: SoftReference<FlowMesh>? = null

    private fun mesh(): FlowMesh {
        cachedMesh?.get()?.let { return it }
        return FlowCore.buildMesh(11).also { cachedMesh = SoftReference(it) }
    }

    /** Maps a Flow [LookPicture.dark] marker to its resting [FlowScene]. */
    fun sceneOf(picture: LookPicture): FlowScene = when (picture.dark) {
        "flow-home" -> FlowScene.HOME
        "flow-live" -> FlowScene.LIVE
        "flow-film" -> FlowScene.FILM
        "flow-profiles" -> FlowScene.PROFILES
        "flow-player" -> FlowScene.PLAYER
        else -> FlowScene.LIST
    }

    /**
     * Renders a still Flow [Bitmap] (HARDWARE-backed) for [request] off the main thread.
     * [step]: one pixel for every square of this size, for a small preview.
     */
    fun make(
        request: LookRequest, small: Boolean, check: () -> Unit,
        step: Int = if (small && request.picture.width > 960) 2 else 1,
    ): List<Bitmap> {
        val picture = request.picture
        val outW = picture.width / step
        val outH = picture.height / step
        val pixels = IntArray(outW * outH)
        paintToPixels(
            scene = sceneOf(picture),
            choice = request.choice,
            tokens = request.tokens,
            left = picture.left,
            top = picture.top + request.lower,
            width = picture.width,
            height = picture.height,
            half = step > 1,
            outPixels = pixels,
            check = check,
            step = step,
        )
        val soft = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        soft.setHasAlpha(false)
        try {
            soft.setPixels(pixels, 0, outW, 0, 0, outW, outH)
            val hard = soft.copy(Bitmap.Config.HARDWARE, false) ?: throw IOException("no graphics memory")
            return listOf(hard)
        } finally {
            soft.recycle()
        }
    }

    /**
     * Pure Kotlin (no Android classes) Catmull-Rom ribbon rasterizer matching the resting Flow GPU shaders.
     * Writes opaque ARGB pixels into [outPixels] (length `outW * outH`).
     */
    internal fun paintToPixels(
        scene: FlowScene,
        choice: LookChoice,
        tokens: LookTokens,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        half: Boolean,
        outPixels: IntArray,
        check: () -> Unit = {},
        step: Int = if (half) 2 else 1,
    ) {
        val outW = width / step
        val outH = height / step
        val scale = outW.toFloat() / SCREEN_WIDTH
        val px = SCREEN_WIDTH.toFloat() / outW

        val pageOpaque = tokens.page or (0xFF shl 24)
        outPixels.fill(pageOpaque, 0, outW * outH)

        val pR = (tokens.page ushr 16 and 255) / 255f
        val pG = (tokens.page ushr 8 and 255) / 255f
        val pB = (tokens.page and 255) / 255f
        val pR255 = pR * 255f
        val pG255 = pG * 255f
        val pB255 = pB * 255f
        val invPR = 1f / max(pR, 1e-4f)
        val invPG = 1f / max(pG, 1e-4f)
        val invPB = 1f / max(pB, 1e-4f)

        val params = FloatArray(FlowCore.NF)
        FlowCore.numbersOf(scene, seed = REST_SEED, isLight = tokens.isLight, strength = choice.strength, linesKnob = 1f, out = params)
        check()

        val table = IntArray(FlowColors.TABLE_SIZE)
        FlowColors.packTable(choice, tintHue = null, tokens = tokens, out = table)
        check()

        val mesh = mesh()
        val calc = mesh.calc
        val show = mesh.show
        val nPts = mesh.points

        // Precompute scene constants matching look_flow_calc_rest.vert.
        val ax = params[0]; val ay = params[1]
        val cx = params[2]; val cy = params[3]
        val dx = params[4]; val dy = params[5]
        val ex = params[6]; val ey = params[7]
        val wx = params[8]; val wy = params[9]; val wz = params[10]; val ww = params[11]
        val swayA = params[12]; val swayP = params[13]
        val b0a = params[14]; val b0p = params[15]
        val b1a = params[16]; val b1p = params[17]
        val b2a = params[18]; val b2p = params[19]
        val partA = params[20]; val partU = params[21]; val partL = max(params[22], 0.01f); val partC = params[23]

        val s0k = FlowCore.TAU / params[FlowCore.I_SHEAR_0 + 2]
        val s0kx = cos(params[FlowCore.I_SHEAR_0 + 1]) * s0k
        val s0ky = sin(params[FlowCore.I_SHEAR_0 + 1]) * s0k
        val s0p = params[FlowCore.I_SHEAR_0 + 3]
        val s0w = params[FlowCore.I_SHEAR_0] / s0k

        val s1k = FlowCore.TAU / params[FlowCore.I_SHEAR_1 + 2]
        val s1kx = cos(params[FlowCore.I_SHEAR_1 + 1]) * s1k
        val s1ky = sin(params[FlowCore.I_SHEAR_1 + 1]) * s1k
        val s1p = params[FlowCore.I_SHEAR_1 + 3]
        val s1w = params[FlowCore.I_SHEAR_1] / s1k

        val lX = FloatArray(3); val lY = FloatArray(3)
        val lC = FloatArray(3); val lS = FloatArray(3)
        val lRx = FloatArray(3); val lRy = FloatArray(3); val lA = FloatArray(3)
        for (i in 0 until 3) {
            val q = FlowCore.I_LIGHT_0 + i * 6
            lX[i] = params[q]; lY[i] = params[q + 1]
            val rx = max(params[q + 2], 1f); val ry = max(params[q + 3], 1f)
            lC[i] = cos(params[q + 4]); lS[i] = sin(params[q + 4])
            lRx[i] = 1f / rx; lRy[i] = 1f / ry
            lA[i] = min(params[q + 5], 1f)
        }

        val lane0 = params[FlowCore.I_LANE]; val laneW0 = max(params[FlowCore.I_LANE + 1], 1e-4f)
        val lane1 = params[FlowCore.I_LANE + 2]; val laneW1 = max(params[FlowCore.I_LANE + 3], 1e-4f)
        val twoC = params[FlowCore.I_TWO]; val twoW = params[FlowCore.I_TWO + 1]
        val brightOff = params[FlowCore.I_BRIGHT]
        val softDist = params[FlowCore.I_SOFT]
        val linesMul = params[FlowCore.I_LINES]
        val thickMul = params[FlowCore.I_THICK]
        val gain = params[FlowCore.I_GAIN]
        val shadeBase = params[FlowCore.I_SHADE]
        val gather = params[FlowCore.I_GATHER]
        val deepMul = params[FlowCore.I_DEEP]

        val k0 = FlowCore.TAU * 1.15f
        val k1 = FlowCore.TAU * 2.45f
        val k2 = FlowCore.TAU * 4.6f
        val phaseAngle = FlowCore.REST_PHASE * FlowCore.TAU
        val h0x = cos(phaseAngle)
        val h0y = sin(phaseAngle)
        val avgW = max(1f, (wx + wy + wz) * 0.3333333f)

        val ptX = FloatArray(96)
        val ptY = FloatArray(96)
        val ptW = FloatArray(96)
        val ptAl = FloatArray(96)
        val ptR = FloatArray(96)
        val ptG = FloatArray(96)
        val ptB = FloatArray(96)
        val ptSh = FloatArray(96)
        val rgbTmp = FloatArray(3)

        var idx = 0
        var linesDone = 0
        while (idx < nPts) {
            if ((linesDone++ and 31) == 0) check()
            var count = 0
            var maxAl = 0f
            while (idx < nPts) {
                val flags = show[idx].toInt()
                val off = idx * 14
                val u = calc[off]
                val c = calc[off + 1]
                val strand = calc[off + 2]
                val light = calc[off + 4]
                val wBase = calc[off + 5]
                val rank = calc[off + 6]
                val rnd = calc[off + 7]
                val op = calc[off + 8]
                val softEnd = calc[off + 9]
                val s3x = calc[off + 12]
                val s3y = calc[off + 13]

                val v1 = 1f - u
                var px0 = v1 * v1 * v1 * ax + 3f * v1 * v1 * u * cx + 3f * v1 * u * u * dx + u * u * u * ex
                var py0 = v1 * v1 * v1 * ay + 3f * v1 * v1 * u * cy + 3f * v1 * u * u * dy + u * u * u * ey
                var tx = v1 * v1 * (cx - ax) + 2f * v1 * u * (dx - cx) + u * u * (ex - dx)
                var ty = v1 * v1 * (cy - ay) + 2f * v1 * u * (dy - cy) + u * u * (ey - dy)
                val tl = max(hypot(tx, ty), 1f)
                tx /= tl; ty /= tl
                val nx = -ty; val ny = tx

                val q0 = u - ww
                val side = smooth(-0.12f, 0.12f, q0)
                val qq = q0 * q0 / (q0 * q0 + 0.075f)
                val rw = wy + ((wx + (wz - wx) * side) - wy) * qq * 1.24f

                val ph0 = k0 * c + FlowCore.TAU * 0.62f * u + b0p
                val ph1 = k1 * c + FlowCore.TAU * -0.85f * u + b1p
                val ph2 = k2 * c + FlowCore.TAU * 1.35f * u + b2p
                var o = rw * (c + b0a / k0 * sin(ph0) + b1a / k1 * sin(ph1) + b2a / k2 * sin(ph2))
                var rv = rw * (1f + b0a * cos(ph0) + b1a * cos(ph1) + b2a * cos(ph2))

                val hp = (u - partU) / partL
                val h2 = hp * hp
                val he = exp(-h2 * h2) * partA
                val xc = (c - partC) / 0.075f
                val mc = 1f / sqrt(1f + xc * xc)
                o += he * xc * mc
                rv += he * mc * mc * mc / 0.075f
                o += swayA * sin(FlowCore.TAU * 1.1f * u + swayP)
                px0 += nx * o
                py0 += ny * o

                // Shear wave 0 & 1
                val f0 = px0 * s0kx + py0 * s0ky + s0p
                val d0x = -s0ky * s0w; val d0y = s0kx * s0w
                px0 += d0x * sin(f0); py0 += d0y * sin(f0)
                val dt0 = cos(f0) * (s0kx * tx + s0ky * ty)
                tx += d0x * dt0; ty += d0y * dt0

                val f1 = px0 * s1kx + py0 * s1ky + s1p
                val d1x = -s1ky * s1w; val d1y = s1kx * s1w
                px0 += d1x * sin(f1); py0 += d1y * sin(f1)
                val dt1 = cos(f1) * (s1kx * tx + s1ky * ty)
                tx += d1x * dt1; ty += d1y * dt1
                rv /= max(hypot(tx, ty), 0.3f)

                val deep = op < 0f
                var keep = smooth(-0.06f, 0.16f, rv / 500f * linesMul / (3.5f * px) - rank)
                keep *= min(
                    smooth(0.55f, 1.15f, abs((c - lane0) / laneW0)),
                    smooth(0.55f, 1.15f, abs((c - lane1) / laneW1)),
                )
                val close = rv / avgW
                val meet = 1f - smooth(0.22f, 0.95f, close)
                val far = smooth(1.2f, 2.6f, close)

                var prod = 1f
                for (hi in 0 until 3) {
                    val ddx = px0 - lX[hi]; val ddy = py0 - lY[hi]
                    val rxv = (ddx * lC[hi] + ddy * lS[hi]) * lRx[hi]
                    val ryv = (-ddx * lS[hi] + ddy * lC[hi]) * lRy[hi]
                    val r2 = rxv * rxv + ryv * ryv
                    val hVal = lA[hi] * exp(-r2 * (0.45f + 0.45f * r2))
                    prod *= 1f - hVal
                }
                val eLight = max(0f, (1f - prod - 0.05f) / 0.95f)

                val fz = (strand + brightOff) - floor(strand + brightOff)
                val zt = abs(fz * 2f - 1f)
                val turn = if (deep) 1f else 0.58f + 0.74f * zt * zt * (3f - 2f * zt)
                val own = 0.76f * rnd * (0.55f + 0.45f * min(1f, light * 1.7f))
                val here = smooth(own, own + 0.22f, eLight)

                var v = light * turn * (1f - 0.4f * far) * (1f - 0.30f * gather) +
                    (if (deep) 0.10f else 0.62f) * gather * meet * (0.30f + light) * turn
                v *= gain * (0.30f + 0.70f * smooth(0f, 0.8f, eLight))
                v = v * 1.75f / (1f + v * 1.15f)

                var two = abs(c + (rnd - 0.5f) * 0.15f - twoC)
                two = 1f - smooth(twoW - 0.006f, twoW + 0.006f, two)
                v *= 1f + (abs(two * 2f - 1f) - 1f) * 0.9f

                val fso = (rnd * 7.3f + strand) - floor(rnd * 7.3f + strand)
                val so = softDist * (0.45f + 1.7f * fso)
                var lim = Float.MAX_VALUE
                for (bi in 0 until 4) {
                    val tb = FlowCore.I_TEXT_0 + bi * 4
                    val bdx = max(max(params[tb] - px0, px0 - params[tb + 2]), 0f)
                    val bdy = max(max(params[tb + 1] - py0, py0 - params[tb + 3]), 0f)
                    val qBox = 1f - smooth(0f, so, max(0f, hypot(bdx, bdy) - 12f))
                    val limitVal = params[FlowCore.I_LIMIT + bi]
                    val bLim = 1f / (0.7f + (1f / limitVal - 0.7f) * qBox * qBox)
                    if (bLim < lim) lim = bLim
                }
                var yv = v / lim
                yv *= yv; yv *= yv
                v /= sqrt(sqrt(1f + yv))

                val sh = shadeBase * (1f - 0.7f * meet)
                val lc = s3x * h0x + s3y * h0y
                val ls = s3y * h0x - s3x * h0y
                var lw = (0.5f + 0.5f * lc).coerceIn(0f, 1f)
                lw = lw * lw * (1f + 0.35f * ls) * 0.88f
                v *= min(1f + 0.341f * (lw * 1.12f - 0.42f), 1.30f)

                val wide = wBase * thickMul * (0.7f + 0.3f * softEnd) * (if (deep) 1f else (0.92f + 0.20f * meet))
                var al = abs(op) * softEnd * here * keep * (if (deep) deepMul else 1f)
                al *= min(1f, wide / (0.8f * px))

                if (count < ptX.size) {
                    ptX[count] = (px0 - left) * scale
                    ptY[count] = (py0 - top) * scale
                    ptW[count] = wide
                    if (al > 0f) {
                        val uCol = ((v * 1.12f / (1.2f + 0.5f * sh)).coerceIn(0f, 1f) * al).coerceIn(0f, 1f)
                        val vRow = ((0.13f + 0.74f * two) + (rnd - 0.5f) * 0.26f).coerceIn(0.04f, 0.96f)
                        FlowColors.sampleRgb(table, uCol, vRow, rgbTmp)
                        val needR = max(0f, 1f - rgbTmp[0] * invPR)
                        val needG = max(0f, 1f - rgbTmp[1] * invPG)
                        val needB = max(0f, 1f - rgbTmp[2] * invPB)
                        val alEff = max(al, max(needR, max(needG, needB))).coerceIn(0f, 1f)
                        val keepBg = 1f - alEff
                        ptAl[count] = alEff
                        ptR[count] = max(0f, rgbTmp[0] - pR * keepBg) * 255f
                        ptG[count] = max(0f, rgbTmp[1] - pG * keepBg) * 255f
                        ptB[count] = max(0f, rgbTmp[2] - pB * keepBg) * 255f
                        ptSh[count] = if (alEff > 1e-4f) sh * (al / alEff) else 0f
                        if (alEff > maxAl) maxAl = alEff
                    } else {
                        ptAl[count] = 0f
                        ptR[count] = 0f
                        ptG[count] = 0f
                        ptB[count] = 0f
                        ptSh[count] = 0f
                    }
                    count++
                }
                idx++
                if ((flags and 2) != 0) break
            }

            if (maxAl < 0.006f || count < 2) continue

            for (k in 0 until count - 1) {
                val al0 = ptAl[k]; val al1 = ptAl[k + 1]
                if (max(al0, al1) < 0.006f) continue
                val x1 = ptX[k]; val y1 = ptY[k]
                val x2 = ptX[k + 1]; val y2 = ptY[k + 1]
                if ((x1 < -64f && x2 < -64f) || (x1 > outW + 64f && x2 > outW + 64f) ||
                    (y1 < -64f && y2 < -64f) || (y1 > outH + 64f && y2 > outH + 64f)
                ) continue

                val m1x = if (k == 0) x2 - x1 else (x2 - ptX[k - 1]) * 0.5f
                val m1y = if (k == 0) y2 - y1 else (y2 - ptY[k - 1]) * 0.5f
                val m2x = if (k + 1 == count - 1) x2 - x1 else (ptX[k + 2] - x1) * 0.5f
                val m2y = if (k + 1 == count - 1) y2 - y1 else (ptY[k + 2] - y1) * 0.5f

                val w0 = ptW[k]; val w1 = ptW[k + 1]
                val r0 = ptR[k]; val r1 = ptR[k + 1]
                val g0 = ptG[k]; val g1 = ptG[k + 1]
                val b0 = ptB[k]; val b1 = ptB[k + 1]
                val sh0 = ptSh[k]; val sh1 = ptSh[k + 1]

                var prevLx = 0f; var prevLy = 0f
                var prevRx = 0f; var prevRy = 0f
                var prevR = 0f; var prevG = 0f; var prevB = 0f
                var prevAl = 0f; var prevDy = 0f

                for (step in 0..FlowCore.SUB_FULL) {
                    val t = step * INV_SUB
                    val t2 = t * t
                    val t3 = t2 * t
                    val h00 = 2f * t3 - 3f * t2 + 1f
                    val h10 = t3 - 2f * t2 + t
                    val h01 = 3f * t2 - 2f * t3
                    val h11 = t3 - t2
                    val pxCur = h00 * x1 + h10 * m1x + h01 * x2 + h11 * m2x
                    val pyCur = h00 * y1 + h10 * m1y + h01 * y2 + h11 * m2y

                    val d0 = 6f * (t2 - t)
                    val d1 = 3f * t2 - 4f * t + 1f
                    val d2 = 3f * t2 - 2f * t
                    val ddx = d0 * (x1 - x2) + d1 * m1x + d2 * m2x
                    val ddy = d0 * (y1 - y2) + d1 * m1y + d2 * m2y
                    val invD = 1f / sqrt(max(ddx * ddx + ddy * ddy, 1e-6f))
                    val nnx = -ddy * invD
                    val nny = ddx * invD

                    val wa = w0 + (w1 - w0) * t
                    val al = al0 + (al1 - al0) * t
                    val curR = r0 + (r1 - r0) * t
                    val curG = g0 + (g1 - g0) * t
                    val curB = b0 + (b1 - b0) * t
                    val curSh = sh0 + (sh1 - sh0) * t
                    val curDy = al * curSh

                    val wPx = max(wa * min(1f, 0.35f + al * 4f), 0.8f * px) * scale
                    val rad = wPx * 2.10f
                    val curLx = pxCur - nnx * rad
                    val curLy = pyCur - nny * rad
                    val curRx = pxCur + nnx * rad
                    val curRy = pyCur + nny * rad

                    if (step > 0) {
                        rasterizeRibbonTri(
                            outPixels, outW, outH, pR255, pG255, pB255,
                            prevLx, prevLy, prevR, prevG, prevB, prevAl, prevDy, -1f,
                            prevRx, prevRy, prevR, prevG, prevB, prevAl, prevDy, 1f,
                            curLx, curLy, curR, curG, curB, al, curDy, -1f,
                        )
                        rasterizeRibbonTri(
                            outPixels, outW, outH, pR255, pG255, pB255,
                            prevRx, prevRy, prevR, prevG, prevB, prevAl, prevDy, 1f,
                            curRx, curRy, curR, curG, curB, al, curDy, 1f,
                            curLx, curLy, curR, curG, curB, al, curDy, -1f,
                        )
                    }
                    prevLx = curLx; prevLy = curLy
                    prevRx = curRx; prevRy = curRy
                    prevR = curR; prevG = curG; prevB = curB
                    prevAl = al; prevDy = curDy
                }
            }
        }
    }

    /**
     * Exact top-left-rule triangle rasterizer evaluating the Flow ribbon fragment kernel `(1 - s^2)^4`
     * with premultiplied alpha over-blending onto [outPixels]. Zero heap allocations.
     */
    private fun rasterizeRibbonTri(
        outPixels: IntArray,
        outW: Int,
        outH: Int,
        pR255: Float,
        pG255: Float,
        pB255: Float,
        x0: Float, y0: Float, r0: Float, g0: Float, b0: Float, al0: Float, dy0: Float, s0: Float,
        x1: Float, y1: Float, r1: Float, g1: Float, b1: Float, al1: Float, dy1: Float, s1: Float,
        x2: Float, y2: Float, r2: Float, g2: Float, b2: Float, al2: Float, dy2: Float, s2: Float,
    ) {
        var ax = x0; var ay = y0; var rA = r0; var gA = g0; var bA = b0; var alA = al0; var dYA = dy0; var sA = s0
        var bx = x1; var by = y1; var rB = r1; var gB = g1; var bB = b1; var alB = al1; var dYB = dy1; var sB = s1
        var cx = x2; var cy = y2; var rC = r2; var gC = g2; var bC = b2; var alC = al2; var dYC = dy2; var sC = s2

        var area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        if (abs(area) < 1e-4f) return
        if (area < 0f) {
            area = -area
            var t: Float
            t = bx; bx = cx; cx = t
            t = by; by = cy; cy = t
            t = rB; rB = rC; rC = t
            t = gB; gB = gC; gC = t
            t = bB; bB = bC; bC = t
            t = alB; alB = alC; alC = t
            t = dYB; dYB = dYC; dYC = t
            t = sB; sB = sC; sC = t
        }

        val minXf = min(ax, min(bx, cx))
        val maxXf = max(ax, max(bx, cx))
        val minYf = min(ay, min(by, cy))
        val maxYf = max(ay, max(by, cy))
        val xMin = max(0, ceil(minXf - 0.5f).toInt())
        val xMax = min(outW - 1, floor(maxXf - 0.5f).toInt())
        val yMin = max(0, ceil(minYf - 0.5f).toInt())
        val yMax = min(outH - 1, floor(maxYf - 0.5f).toInt())
        if (xMin > xMax || yMin > yMax) return

        val invArea = 1f / area
        val dx0 = cx - bx; val dyE0 = cy - by
        val dx1 = ax - cx; val dyE1 = ay - cy
        val dx2 = bx - ax; val dyE2 = by - ay
        val tl0 = dyE0 < 0f || (dyE0 == 0f && dx0 > 0f)
        val tl1 = dyE1 < 0f || (dyE1 == 0f && dx1 > 0f)
        val tl2 = dyE2 < 0f || (dyE2 == 0f && dx2 > 0f)

        val pxStart = xMin + 0.5f
        val pyStart = yMin + 0.5f
        var rowE0 = dx0 * (pyStart - by) - dyE0 * (pxStart - bx)
        var rowE1 = dx1 * (pyStart - cy) - dyE1 * (pxStart - cx)
        var rowE2 = dx2 * (pyStart - ay) - dyE2 * (pxStart - ax)

        for (y in yMin..yMax) {
            var e0 = rowE0
            var e1 = rowE1
            var e2 = rowE2
            val rowOff = y * outW
            for (x in xMin..xMax) {
                if ((e0 > 0f || (e0 == 0f && tl0)) &&
                    (e1 > 0f || (e1 == 0f && tl1)) &&
                    (e2 > 0f || (e2 == 0f && tl2))
                ) {
                    val w0 = e0 * invArea
                    val w1 = e1 * invArea
                    val w2 = 1f - w0 - w1
                    val s = sA * w0 + sB * w1 + sC * w2
                    val f = 1f - s * s
                    if (f > 0f) {
                        val f2 = f * f
                        val c = f2 * f2
                        val al = alA * w0 + alB * w1 + alC * w2
                        val dY = dYA * w0 + dYB * w1 + dYC * w2
                        val edge = dY * (f - c)
                        val srcA = (al * c + edge).coerceIn(0f, 1f)
                        if (srcA > 0.001f) {
                            val invA = 1f - srcA
                            val r = rA * w0 + rB * w1 + rC * w2
                            val g = gA * w0 + gB * w1 + gC * w2
                            val b = bA * w0 + bB * w1 + bC * w2
                            val dst = outPixels[rowOff + x]
                            val outR = (r * c + pR255 * edge + (dst ushr 16 and 255) * invA + 0.5f).toInt().coerceIn(0, 255)
                            val outG = (g * c + pG255 * edge + (dst ushr 8 and 255) * invA + 0.5f).toInt().coerceIn(0, 255)
                            val outB = (b * c + pB255 * edge + (dst and 255) * invA + 0.5f).toInt().coerceIn(0, 255)
                            outPixels[rowOff + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
                        }
                    }
                }
                e0 -= dyE0
                e1 -= dyE1
                e2 -= dyE2
            }
            rowE0 += dx0
            rowE1 += dx1
            rowE2 += dx2
        }
    }

    internal const val REST_SEED = 1
    private const val INV_SUB = 1f / FlowCore.SUB_FULL
}
