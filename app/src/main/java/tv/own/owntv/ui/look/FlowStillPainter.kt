package tv.own.owntv.ui.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.IOException
import java.lang.ref.SoftReference
import kotlin.math.abs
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
 * Evaluates the exact same resting FlowCore geometry and FlowColors OKLab table as the GPU shaders.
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

    /** Renders a still Flow [Bitmap] (HARDWARE-backed) for [request] off the main thread. */
    fun make(request: LookRequest, small: Boolean, check: () -> Unit): List<Bitmap> {
        val picture = request.picture
        val half = small && picture.width > 960
        val width = if (half) picture.width / 2 else picture.width
        val height = if (half) picture.height / 2 else picture.height
        val scale = width.toFloat() / SCREEN_WIDTH
        val px = SCREEN_WIDTH.toFloat() / width

        val scene = sceneOf(picture)
        val params = FloatArray(FlowCore.NF)
        FlowCore.numbersOf(scene, seed = 1, isLight = request.tokens.isLight, strength = request.choice.strength, linesKnob = 1f, out = params)
        check()

        val table = IntArray(FlowColors.TABLE_SIZE)
        FlowColors.packTable(request.choice, tintHue = null, tokens = request.tokens, out = table)
        check()

        val mesh = mesh()
        val calc = mesh.calc
        val show = mesh.show
        val nPts = mesh.points

        val soft = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        soft.setHasAlpha(false)
        try {
            val canvas = Canvas(soft)
            canvas.drawColor(request.tokens.page)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }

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
            val phaseAngle = 0.15f * FlowCore.TAU
            val h0x = cos(phaseAngle)
            val h0y = sin(phaseAngle)
            val avgW = max(1f, (wx + wy + wz) * 0.3333333f)

            val ptX = FloatArray(96)
            val ptY = FloatArray(96)
            val ptAl = FloatArray(96)
            val ptW = FloatArray(96)
            val ptV = FloatArray(96)
            val ptTwo = FloatArray(96)
            val ptSh = FloatArray(96)

            var idx = 0
            var linesDone = 0
            while (idx < nPts) {
                if ((linesDone++ and 63) == 0) check()
                // Collect one line from start marker (bit 0) to end marker (bit 1).
                var count = 0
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
                    run {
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
                    }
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

                    // Text-box soft ceiling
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
                        ptX[count] = (px0 - picture.left) * scale
                        ptY[count] = (py0 - picture.top - request.lower) * scale
                        ptAl[count] = al
                        ptW[count] = wide
                        ptV[count] = (v * 1.12f / (1.2f + 0.5f * sh)).coerceIn(0f, 1f)
                        ptTwo[count] = ((0.13f + 0.74f * two) + (rnd - 0.5f) * 0.26f).coerceIn(0.04f, 0.96f)
                        ptSh[count] = sh
                        count++
                    }
                    idx++
                    if ((flags and 2) != 0) break
                }

                // Draw visible spans along this line.
                var maxAl = 0f
                for (k in 0 until count) if (ptAl[k] > maxAl) maxAl = ptAl[k]
                if (maxAl < 0.01f || count < 2) continue

                for (k in 0 until count - 1) {
                    val al = (ptAl[k] + ptAl[k + 1]) * 0.5f
                    if (al < 0.01f) continue
                    val x0 = ptX[k]; val y0 = ptY[k]
                    val x1 = ptX[k + 1]; val y1 = ptY[k + 1]
                    if ((x0 < -40f && x1 < -40f) || (x0 > width + 40f && x1 > width + 40f) ||
                        (y0 < -40f && y1 < -40f) || (y0 > height + 40f && y1 > height + 40f)
                    ) continue

                    val w = max((ptW[k] + ptW[k + 1]) * 0.5f * min(1f, 0.35f + al * 4f), 0.8f * px) * scale
                    val sh = (ptSh[k] + ptSh[k + 1]) * 0.5f * al
                    if (sh > 0.02f) {
                        edgePaint.color = (request.tokens.page and 0x00FFFFFF) or ((sh * 140f).toInt().coerceIn(0, 255) shl 24)
                        edgePaint.strokeWidth = w * 2.6f
                        canvas.drawLine(x0, y0, x1, y1, edgePaint)
                    }
                    val vMid = ((ptV[k] + ptV[k + 1]) * 0.5f * al).coerceIn(0f, 1f)
                    val rowMid = (ptTwo[k] + ptTwo[k + 1]) * 0.5f
                    val rgb = FlowColors.sampleArgb(table, vMid, rowMid) and 0x00FFFFFF
                    paint.color = rgb or ((al * 245f).toInt().coerceIn(0, 255) shl 24)
                    paint.strokeWidth = max(w * 1.35f, 0.9f)
                    canvas.drawLine(x0, y0, x1, y1, paint)
                }
            }

            val hard = soft.copy(Bitmap.Config.HARDWARE, false) ?: throw IOException("no graphics memory")
            return listOf(hard)
        } finally {
            soft.recycle()
        }
    }
}
