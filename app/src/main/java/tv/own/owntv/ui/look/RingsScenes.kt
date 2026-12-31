package tv.own.owntv.ui.look

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/*
 * Scene compositions, theme parameters, per-page variation compiler (201 verified seeds), and LookSpot bindings
 * for the Rings background. Ported directly from rings-core.js.
 */

internal object RingsIdx {
    const val X = 0
    const val Y = 1
    const val DIR = 2
    const val SIZE = 3
    const val SQUASH = 4
    const val ROLL = 5
    const val BEFORE = 6
    const val AFTER = 7
    const val FLOOR = 8
    const val LAMP = 9
    const val LAMP_W = 10
    const val START = 11
    const val HOT_AT = 12
    const val HOT_W = 13
    const val HOT = 14
    const val HOT_BEFORE = 15
    const val HOT_AFTER = 16
    const val TRACKS = 17
    const val SHINE = 18
    const val CALM_X = 19
    const val CALM_Y = 20
    const val CALM_W = 21
    const val CALM_H = 22
    const val CALM_FALL = 23
    const val CALM = 24
    const val BITE = 25
    const val SOFT = 26
    const val BODY = 27
    const val LIT = 28
    const val TILT_W = 29
    const val JITTER = 30
    const val GRAIN_HUE = 31
    const val CARVE = 32
    const val COARSE = 33
    const val CALM_MOST = 34
    const val CLOCK = 35
    const val FOOT_X = 36
    const val FOOT = 37
    const val RAIL = 38
    const val TRAIL = 39
    const val RAIL_TO = 40

    const val BANDS = 5
    const val B0 = 41
    const val BN = 10
    const val N = B0 + BANDS * BN

    // Band sub-indices.
    const val JW = 0
    const val JGAP = 1
    const val JWIN = 2
    const val JMUCH = 3
    const val JSOFT_IN = 4
    const val JSOFT_OUT = 5
    const val JFROM = 6
    const val JTO = 7
    const val JSPEED = 8
    const val JASKEW = 9

    const val DENSE = 1.18
}

internal enum class RingsSceneId(val key: String, val hasRail: Boolean) {
    HOME("home", true),
    ROWS("rows", true),
    LIST("list", true),
    LIVE("live", true),
    PROGRAMMES("programmes", false),
    FILM("film", false),
    SERIES("series", false),
    PROFILES("profiles", false),
    SETTINGS("settings", true),
    PLAYER("player", false),
    WHEEL("wheel", false),
}

internal object RingsScenes {
    const val SEEDS = 200
    private const val RAD = PI / 180.0

    // Disc texture radial regions (1024-wide disc).
    private const val PART_CALM = 14.0
    private const val PART_DENSE = 246.0
    private const val PART_MIXED = 452.0
    private const val PART_GROOVE = 668.0
    private const val PART_OPEN = 850.0

    private class BandSpec(
        val w: Double,
        val gap: Double,
        val part: Double,
        val much: Double,
        val softIn: Double,
        val softOut: Double,
        val from: Double,
        val to: Double,
        val speed: Double,
        val askew: Double = 0.0,
    )

    private class VarySpec(
        val x: DoubleArray? = null,
        val y: DoubleArray? = null,
        val dir: DoubleArray? = null,
        val size: DoubleArray? = null,
        val squash: DoubleArray? = null,
        val roll: DoubleArray? = null,
        val mirror: Boolean = false,
    )

    private class ViewSpec(
        val atX: Double,
        val atY: Double,
        val dir: Double,
        val size: Double,
        val squash: Double,
        val roll: Double,
        val reachBefore: Double,
        val reachAfter: Double,
        val floor: Double = 0.0,
        val lamp: Double,
        val lampW: Double,
        val hotAt: Double,
        val hotW: Double,
        val hot: Double,
        val hotBefore: Double,
        val hotAfter: Double,
        val vary: VarySpec? = null,
        val bands: Array<BandSpec>? = null,
        val text: DoubleArray? = null,
        val fall: Double? = null,
        val edgeOut: Boolean? = null,
    )

    private class SceneSpec(
        val text: DoubleArray?,
        val clock: Double = 0.0,
        val foot: Double = 0.0,
        val edgeOut: Boolean = true,
        val fix: Boolean = false,
        val bands: Array<BandSpec>,
        val views: Array<ViewSpec>,
    )

    private class ThemeSpec(
        val bite: Double,
        val soft: Double,
        val body: Double,
        val lit: Double,
        val tiltW: Double,
        val jitter: Double,
        val grainHue: Double,
        val shine: Double,
        val carve: Double,
        val coarse: Double,
        val lap: Double,
        val edge: Double,
    )

    private val DARK_THEME = ThemeSpec(0.66, 0.50, 0.62, 1.0, 230.0, 0.12, 0.10, 0.66, 0.70, 0.24, 14.0, 1.5)
    private val LIGHT_THEME = ThemeSpec(0.74, 0.52, 0.655, 0.95, 230.0, 0.10, 0.14, 1.0, 0.40, 0.26, 26.0, 2.4)

    private fun rngRange(a: Double, b: Double) = doubleArrayOf(a, b)
    private fun box(x: Double, y: Double, w: Double, h: Double) = doubleArrayOf(x, y, w, h)

    private val SPECS: Map<RingsSceneId, SceneSpec> = mapOf(
        RingsSceneId.HOME to SceneSpec(
            text = box(600.0, 120.0, 830.0, 890.0),
            clock = 0.92,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(190.0, 0.0, PART_MIXED, 0.95, 90.0, 16.0, 0.0, 0.10, 5.0),
                BandSpec(52.0, -6.0, PART_DENSE, 0.88, 10.0, 8.0, 0.40, 0.60, -4.0),
                BandSpec(120.0, -4.0, PART_CALM, 0.97, 12.0, 3.0, 0.92, 1.0, 3.0),
                BandSpec(8.0, 22.0, PART_DENSE, 0.75, 2.0, 2.0, 0.95, 1.0, -7.0, 5.0),
                BandSpec(60.0, 12.0, PART_OPEN, 0.55, 4.0, 46.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1890.0, 360.0, -80.0, 1240.0, 0.60, -20.0, 660.0, 900.0, 0.0, -60.0, 460.0,
                    112.0, 8.0, 1.15, 420.0, 560.0,
                    vary = VarySpec(rngRange(-20.0, 40.0), rngRange(-46.0, 20.0), rngRange(-4.0, 5.0), rngRange(0.80, 1.2), rngRange(-0.08, 0.07), rngRange(-5.0, 5.0)),
                ),
                ViewSpec(
                    1690.0, 466.0, -88.0, 352.0, 0.40, -19.0, 900.0, 900.0, 0.50, -70.0, 430.0,
                    92.0, 5.5, 1.15, 420.0, 380.0,
                    vary = VarySpec(rngRange(-10.0, 70.0), rngRange(-46.0, 20.0), null, rngRange(0.86, 1.04), rngRange(-0.05, 0.10), rngRange(-8.0, 12.0)),
                    bands = arrayOf(
                        BandSpec(108.0, 0.0, PART_MIXED, 0.96, 40.0, 8.0, 0.0, 0.10, 6.0),
                        BandSpec(30.0, -4.0, PART_GROOVE, 0.88, 8.0, 4.0, 0.42, 0.6, -5.0),
                        BandSpec(62.0, 2.0, PART_CALM, 0.96, 6.0, 2.0, 0.94, 1.0, 4.0),
                        BandSpec(5.0, 13.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(26.0, 8.0, PART_OPEN, 0.5, 3.0, 22.0, 1.0, 1.0, 4.0),
                    ),
                ),
                ViewSpec(
                    1448.0, 206.0, 158.0, 760.0, 0.92, 0.0, 1500.0, 900.0, 0.0, -180.0, 430.0,
                    62.0, 6.0, 1.15, 300.0, 520.0,
                    vary = VarySpec(rngRange(-6.0, 40.0), rngRange(-50.0, 40.0), rngRange(-6.0, 6.0), rngRange(0.94, 1.2), rngRange(-0.08, 0.08), rngRange(-6.0, 6.0)),
                    bands = arrayOf(
                        BandSpec(92.0, 0.0, PART_MIXED, 0.95, 48.0, 12.0, 0.0, 0.10, 5.0),
                        BandSpec(30.0, -6.0, PART_DENSE, 0.86, 8.0, 6.0, 0.42, 0.6, -4.0),
                        BandSpec(52.0, -2.0, PART_CALM, 0.95, 8.0, 3.0, 0.94, 1.0, 3.0),
                        BandSpec(5.0, 13.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(30.0, 8.0, PART_OPEN, 0.5, 3.0, 28.0, 1.0, 1.0, 4.0),
                    ),
                ),
            ),
        ),
        RingsSceneId.ROWS to SceneSpec(
            text = box(600.0, 60.0, 1320.0, 780.0),
            foot = 1360.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(92.0, 0.0, PART_MIXED, 0.95, 46.0, 8.0, 0.0, 0.12, 5.0),
                BandSpec(24.0, -3.0, PART_GROOVE, 0.84, 6.0, 6.0, 0.45, 0.6, -4.0),
                BandSpec(48.0, 0.0, PART_CALM, 0.92, 6.0, 3.0, 0.95, 1.0, 3.0),
                BandSpec(5.0, 11.0, PART_DENSE, 0.6, 2.0, 2.0, 1.0, 1.0, -6.0, 3.0),
                BandSpec(20.0, 8.0, PART_OPEN, 0.4, 3.0, 16.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1680.0, 926.0, -100.0, 1100.0, 0.60, -9.0, 400.0, 620.0, 0.0, 210.0, 420.0,
                    52.0, 4.5, 1.0, 220.0, 420.0,
                    vary = VarySpec(rngRange(-10.0, 60.0), rngRange(-8.0, 20.0), rngRange(-6.0, 6.0), rngRange(0.85, 1.3), rngRange(-0.08, 0.06), rngRange(-1.0, 6.0)),
                ),
                ViewSpec(
                    1760.0, 866.0, -90.0, 2300.0, 0.34, -3.4, 480.0, 500.0, 0.0, 60.0, 460.0,
                    52.0, 4.5, 1.0, 360.0, 300.0,
                    vary = VarySpec(rngRange(-60.0, 60.0), rngRange(0.0, 24.0), null, rngRange(0.8, 1.3), rngRange(-0.05, 0.06), rngRange(-1.4, 1.4)),
                ),
            ),
        ),
        RingsSceneId.LIST to SceneSpec(
            text = box(600.0, 60.0, 1130.0, 920.0),
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(0.0, 0.0, PART_OPEN, 0.0, 2.0, 2.0, 1.0, 1.0, 4.0),
                BandSpec(5.0, 0.0, PART_DENSE, 0.7, 2.0, 2.0, 1.0, 1.0, -5.0, 2.0),
                BandSpec(17.0, 4.0, PART_CALM, 0.97, 3.0, 3.0, 0.90, 1.0, -4.0),
                BandSpec(7.0, 4.0, PART_GROOVE, 0.9, 2.0, 2.0, 0.45, 0.62, 5.0),
                BandSpec(27.0, 3.0, PART_DENSE, 1.0, 4.0, 3.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1862.0, 732.0, 180.0, 1020.0, 1.0, 0.0, 560.0, 520.0, 0.0, -60.0, 420.0,
                    46.0, 3.2, 1.15, 300.0, 340.0,
                    vary = VarySpec(rngRange(0.0, 3.0), rngRange(-36.0, 30.0), null, rngRange(0.86, 1.2), null, rngRange(-1.5, 1.5)),
                ),
                ViewSpec(
                    1740.0, 987.0, -90.0, 640.0, 0.42, -3.0, 900.0, 700.0, 0.0, -40.0, 430.0,
                    70.0, 5.0, 1.15, 360.0, 260.0,
                    vary = VarySpec(rngRange(-40.0, 60.0), rngRange(0.0, 6.0), rngRange(-3.0, 3.0), rngRange(0.86, 1.2), rngRange(-0.05, 0.07), rngRange(-2.5, 0.5)),
                    bands = arrayOf(
                        BandSpec(20.0, 0.0, PART_OPEN, 0.5, 16.0, 3.0, 1.0, 1.0, 4.0),
                        BandSpec(7.0, 9.0, PART_DENSE, 0.7, 2.0, 2.0, 1.0, 1.0, -5.0, 3.0),
                        BandSpec(52.0, 14.0, PART_CALM, 0.97, 6.0, 5.0, 0.92, 1.0, -4.0),
                        BandSpec(20.0, 8.0, PART_GROOVE, 0.9, 4.0, 4.0, 0.45, 0.62, 5.0),
                        BandSpec(96.0, 2.0, PART_MIXED, 1.0, 10.0, 6.0, 0.12, 0.0, 4.0),
                    ),
                    text = box(600.0, 60.0, 1130.0, 896.0),
                    fall = 30.0,
                ),
                ViewSpec(
                    1846.0, 1029.0, -37.0, 356.0, 0.24, -2.0, 900.0, 900.0, 0.5, -60.0, 330.0,
                    54.0, 6.0, 1.2, 330.0, 240.0,
                    vary = VarySpec(rngRange(-10.0, 16.0), rngRange(0.0, 7.0), null, rngRange(0.92, 1.04), rngRange(-0.03, 0.02), rngRange(-2.0, 1.0)),
                    bands = arrayOf(
                        BandSpec(22.0, 0.0, PART_OPEN, 0.5, 18.0, 3.0, 1.0, 1.0, 4.0),
                        BandSpec(5.0, 8.0, PART_DENSE, 0.7, 2.0, 2.0, 1.0, 1.0, -5.0, 2.0),
                        BandSpec(34.0, 10.0, PART_CALM, 0.97, 5.0, 3.0, 0.92, 1.0, -4.0),
                        BandSpec(14.0, 6.0, PART_GROOVE, 0.9, 3.0, 3.0, 0.45, 0.62, 5.0),
                        BandSpec(62.0, 2.0, PART_MIXED, 1.0, 8.0, 5.0, 0.12, 0.0, 4.0),
                    ),
                    text = box(600.0, 60.0, 1130.0, 896.0),
                    fall = 30.0,
                ),
            ),
        ),
        RingsSceneId.LIVE to SceneSpec(
            text = box(600.0, 60.0, 1260.0, 648.0),
            foot = 1606.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(90.0, 0.0, PART_MIXED, 0.96, 30.0, 6.0, 0.0, 0.10, 6.0),
                BandSpec(22.0, -2.0, PART_GROOVE, 0.9, 6.0, 3.0, 0.46, 0.62, -5.0),
                BandSpec(44.0, 2.0, PART_CALM, 0.96, 5.0, 2.0, 0.95, 1.0, 4.0),
                BandSpec(4.0, 13.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                BandSpec(18.0, 7.0, PART_OPEN, 0.45, 3.0, 16.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1752.0, 742.0, -100.0, 362.0, 0.36, -10.0, 760.0, 760.0, 0.46, 60.0, 430.0,
                    60.0, 4.4, 1.15, 330.0, 380.0,
                    vary = VarySpec(rngRange(-6.0, 40.0), rngRange(-8.0, 4.0), null, rngRange(0.88, 1.03), rngRange(-0.05, 0.02), rngRange(-2.0, 12.0)),
                ),
                ViewSpec(
                    1744.0, 836.0, -126.0, 430.0, 1.0, 0.0, 420.0, 560.0, 0.0, 60.0, 330.0,
                    66.0, 5.5, 1.15, 240.0, 300.0,
                    vary = VarySpec(rngRange(-6.0, 40.0), rngRange(0.0, 44.0), rngRange(-6.0, 8.0), rngRange(0.92, 1.2), rngRange(-0.14, 0.0), rngRange(-8.0, 8.0)),
                    bands = arrayOf(
                        BandSpec(112.0, 0.0, PART_MIXED, 0.96, 60.0, 12.0, 0.0, 0.10, 5.0),
                        BandSpec(34.0, -6.0, PART_DENSE, 0.88, 8.0, 6.0, 0.44, 0.6, -4.0),
                        BandSpec(62.0, -2.0, PART_CALM, 0.96, 8.0, 3.0, 0.94, 1.0, 3.0),
                        BandSpec(5.0, 13.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(24.0, 8.0, PART_OPEN, 0.5, 3.0, 22.0, 1.0, 1.0, 4.0),
                    ),
                ),
                ViewSpec(
                    1830.0, 778.0, -92.0, 450.0, 0.22, -9.0, 900.0, 900.0, 0.42, -120.0, 420.0,
                    70.0, 4.4, 1.15, 360.0, 360.0,
                    vary = VarySpec(rngRange(10.0, 60.0), rngRange(-20.0, 30.0), null, rngRange(0.84, 0.96), rngRange(-0.02, 0.05), rngRange(-6.0, 8.0)),
                ),
            ),
        ),
        RingsSceneId.PROGRAMMES to SceneSpec(
            text = box(600.0, 40.0, 1080.0, 960.0),
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(0.0, 0.0, PART_OPEN, 0.0, 2.0, 2.0, 1.0, 1.0, 4.0),
                BandSpec(6.0, 0.0, PART_DENSE, 0.7, 2.0, 2.0, 1.0, 1.0, -5.0, 2.0),
                BandSpec(26.0, 9.0, PART_CALM, 0.95, 3.0, 3.0, 0.90, 1.0, -4.0),
                BandSpec(11.0, 8.0, PART_GROOVE, 0.85, 2.0, 2.0, 0.45, 0.62, 5.0),
                BandSpec(58.0, 3.0, PART_MIXED, 0.96, 6.0, 14.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1806.0, 560.0, 180.0, 2300.0, 1.0, 1.4, 620.0, 620.0, 0.0, 120.0, 520.0,
                    82.0, 4.0, 1.05, 360.0, 420.0,
                    vary = VarySpec(rngRange(0.0, 8.0), rngRange(-160.0, 160.0), null, rngRange(0.75, 1.3), null, rngRange(-1.0, 1.0)),
                ),
                ViewSpec(
                    330.0, 760.0, -66.0, 640.0, 0.86, -6.0, 1000.0, 420.0, 0.0, -140.0, 400.0,
                    60.0, 4.5, 1.1, 360.0, 200.0,
                    vary = VarySpec(rngRange(-50.0, 30.0), rngRange(-20.0, 50.0), null, rngRange(0.85, 1.2), rngRange(-0.1, 0.1), rngRange(-6.0, 6.0)),
                ),
            ),
        ),
        RingsSceneId.FILM to SceneSpec(
            text = box(590.0, 238.0, 1330.0, 800.0),
            edgeOut = true,
            bands = arrayOf(
                BandSpec(92.0, 0.0, PART_CALM, 0.96, 40.0, 8.0, 1.0, 0.92, 5.0),
                BandSpec(36.0, -4.0, PART_DENSE, 0.88, 8.0, 6.0, 0.60, 0.42, -5.0),
                BandSpec(150.0, -4.0, PART_MIXED, 0.97, 10.0, 3.0, 0.10, 0.0, 4.0),
                BandSpec(7.0, 22.0, PART_DENSE, 0.75, 2.0, 2.0, 0.0, 0.0, -7.0, 5.0),
                BandSpec(44.0, 12.0, PART_OPEN, 0.6, 3.0, 34.0, 0.0, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    90.0, 0.0, -120.0, 578.0, 1.0, 0.0, 1420.0, 640.0, 0.0, 120.0, 520.0,
                    168.0, 7.0, 1.15, 760.0, 520.0,
                    vary = VarySpec(rngRange(-30.0, 30.0), rngRange(-34.0, 30.0), rngRange(-10.0, 8.0), rngRange(0.92, 1.12), rngRange(-0.12, 0.0), rngRange(-12.0, 12.0)),
                ),
                ViewSpec(
                    330.0, 52.0, -90.0, 790.0, 0.52, -22.0, 1500.0, 560.0, 0.0, -240.0, 560.0,
                    150.0, 7.0, 1.15, 800.0, 420.0,
                    vary = VarySpec(rngRange(-30.0, 20.0), rngRange(-16.0, 26.0), rngRange(-6.0, 4.0), rngRange(0.92, 1.1), rngRange(-0.06, 0.08), rngRange(-5.0, 6.0)),
                ),
                ViewSpec(
                    118.0, 588.0, -128.0, 470.0, 1.0, 0.0, 1200.0, 760.0, 0.0, -160.0, 460.0,
                    150.0, 7.0, 1.15, 520.0, 320.0,
                    vary = VarySpec(rngRange(-34.0, 16.0), rngRange(-30.0, 30.0), rngRange(-8.0, 8.0), rngRange(0.94, 1.16), rngRange(-0.12, 0.0), rngRange(-10.0, 10.0)),
                ),
            ),
        ),
        RingsSceneId.SERIES to SceneSpec(
            text = box(600.0, 40.0, 1320.0, 660.0),
            edgeOut = true,
            bands = arrayOf(
                BandSpec(210.0, 0.0, PART_CALM, 0.95, 90.0, 12.0, 0.0, 0.12, 5.0),
                BandSpec(32.0, -6.0, PART_GROOVE, 0.9, 8.0, 6.0, 0.42, 0.58, -5.0),
                BandSpec(76.0, -3.0, PART_DENSE, 0.97, 8.0, 3.0, 0.95, 1.0, 4.0),
                BandSpec(5.0, 16.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                BandSpec(40.0, 10.0, PART_OPEN, 0.5, 3.0, 34.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    300.0, 724.0, -66.0, 720.0, 0.80, -4.0, 900.0, 360.0, 0.0, -120.0, 430.0,
                    140.0, 6.5, 1.1, 520.0, 260.0,
                    vary = VarySpec(rngRange(-50.0, 0.0), rngRange(0.0, 40.0), rngRange(-8.0, 8.0), rngRange(0.85, 1.30), rngRange(-0.12, 0.08), rngRange(-6.0, 6.0)),
                ),
                ViewSpec(
                    1560.0, 800.0, -90.0, 1300.0, 0.46, -12.0, 620.0, 700.0, 0.0, 60.0, 520.0,
                    104.0, 6.5, 1.1, 420.0, 420.0,
                    vary = VarySpec(rngRange(-40.0, 60.0), rngRange(-10.0, 46.0), null, rngRange(0.8, 1.2), rngRange(-0.08, 0.08), rngRange(-4.0, 4.0)),
                    bands = arrayOf(
                        BandSpec(150.0, 0.0, PART_MIXED, 0.95, 80.0, 12.0, 0.0, 0.12, 5.0),
                        BandSpec(38.0, -6.0, PART_DENSE, 0.9, 8.0, 6.0, 0.42, 0.58, -5.0),
                        BandSpec(86.0, -3.0, PART_CALM, 0.97, 8.0, 3.0, 0.95, 1.0, 4.0),
                        BandSpec(6.0, 17.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(44.0, 10.0, PART_OPEN, 0.5, 3.0, 36.0, 1.0, 1.0, 4.0),
                    ),
                ),
                ViewSpec(
                    1640.0, 172.0, 110.0, 500.0, 0.42, -6.0, 680.0, 620.0, 0.0, 80.0, 430.0,
                    60.0, 5.5, 1.1, 360.0, 380.0,
                    vary = VarySpec(rngRange(-50.0, 50.0), rngRange(-14.0, 14.0), rngRange(-6.0, 8.0), rngRange(0.85, 1.25), rngRange(-0.07, 0.05), rngRange(-6.0, 4.0)),
                    bands = arrayOf(
                        BandSpec(98.0, 0.0, PART_MIXED, 0.95, 50.0, 10.0, 0.0, 0.12, 5.0),
                        BandSpec(28.0, -5.0, PART_DENSE, 0.9, 6.0, 5.0, 0.42, 0.58, -5.0),
                        BandSpec(50.0, -2.0, PART_CALM, 0.97, 6.0, 3.0, 0.95, 1.0, 4.0),
                        BandSpec(5.0, 13.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(28.0, 8.0, PART_OPEN, 0.5, 3.0, 26.0, 1.0, 1.0, 4.0),
                    ),
                    text = box(600.0, 316.0, 1320.0, 390.0),
                ),
            ),
        ),
        RingsSceneId.PROFILES to SceneSpec(
            text = box(560.0, 300.0, 760.0, 452.0),
            edgeOut = false,
            bands = arrayOf(
                BandSpec(196.0, 0.0, PART_MIXED, 0.97, 120.0, 16.0, 0.0, 0.10, 5.0),
                BandSpec(62.0, -6.0, PART_GROOVE, 0.90, 10.0, 8.0, 0.40, 0.60, -4.0),
                BandSpec(150.0, -4.0, PART_CALM, 0.98, 14.0, 70.0, 0.90, 1.0, 4.0),
                BandSpec(8.0, 18.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 7.0),
                BandSpec(70.0, 18.0, PART_OPEN, 0.5, 3.0, 40.0, 1.0, 1.0, 3.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1130.0, 868.0, 82.0, 1500.0, 0.80, -7.0, 1700.0, 1700.0, 0.0, -330.0, 760.0,
                    104.0, 10.0, 1.2, 1000.0, 900.0,
                    vary = VarySpec(rngRange(-60.0, 50.0), rngRange(4.0, 46.0), rngRange(-6.0, 6.0), rngRange(0.92, 1.3), rngRange(-0.12, 0.06), rngRange(-4.0, 5.0), mirror = true),
                ),
                ViewSpec(
                    960.0, 880.0, 90.0, 1010.0, 0.50, -6.0, 2600.0, 2600.0, 0.55, -520.0, 900.0,
                    96.0, 8.0, 1.2, 1200.0, 900.0,
                    vary = VarySpec(rngRange(-30.0, 30.0), rngRange(0.0, 26.0), rngRange(-8.0, 8.0), rngRange(0.98, 1.12), rngRange(-0.02, 0.05), rngRange(-4.0, 5.0), mirror = true),
                    bands = arrayOf(
                        BandSpec(168.0, 0.0, PART_MIXED, 0.97, 80.0, 14.0, 0.0, 0.10, 5.0),
                        BandSpec(52.0, -6.0, PART_GROOVE, 0.90, 10.0, 8.0, 0.40, 0.60, -4.0),
                        BandSpec(120.0, -4.0, PART_CALM, 0.98, 12.0, 6.0, 0.90, 1.0, 4.0),
                        BandSpec(8.0, 20.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 7.0),
                        BandSpec(70.0, 18.0, PART_OPEN, 0.5, 3.0, 44.0, 1.0, 1.0, 3.0),
                    ),
                ),
                ViewSpec(
                    960.0, 806.0, -90.0, 1700.0, 0.86, 0.0, 1500.0, 1500.0, 0.0, -260.0, 700.0,
                    96.0, 8.0, 1.2, 760.0, 760.0,
                    vary = VarySpec(rngRange(-160.0, 160.0), rngRange(0.0, 36.0), null, rngRange(0.8, 1.25), rngRange(-0.1, 0.1), rngRange(-5.0, 5.0)),
                    bands = arrayOf(
                        BandSpec(150.0, 0.0, PART_MIXED, 0.97, 90.0, 14.0, 0.0, 0.10, 5.0),
                        BandSpec(40.0, -6.0, PART_GROOVE, 0.90, 10.0, 8.0, 0.40, 0.60, -4.0),
                        BandSpec(84.0, -4.0, PART_CALM, 0.98, 12.0, 4.0, 0.90, 1.0, 4.0),
                        BandSpec(7.0, 14.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 5.0),
                        BandSpec(46.0, 12.0, PART_OPEN, 0.5, 3.0, 40.0, 1.0, 1.0, 3.0),
                    ),
                    edgeOut = true,
                ),
            ),
        ),
        RingsSceneId.SETTINGS to SceneSpec(
            text = box(600.0, 40.0, 1260.0, 540.0),
            edgeOut = true,
            bands = arrayOf(
                BandSpec(170.0, 0.0, PART_MIXED, 0.96, 90.0, 14.0, 0.0, 0.10, 5.0),
                BandSpec(46.0, -6.0, PART_GROOVE, 0.88, 8.0, 6.0, 0.42, 0.6, -4.0),
                BandSpec(92.0, -3.0, PART_CALM, 0.96, 10.0, 3.0, 0.94, 1.0, 3.0),
                BandSpec(6.0, 18.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 5.0),
                BandSpec(44.0, 11.0, PART_OPEN, 0.5, 3.0, 38.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1600.0, 760.0, -140.0, 640.0, 1.0, 0.0, 640.0, 760.0, 0.0, 80.0, 440.0,
                    108.0, 7.0, 1.15, 360.0, 420.0,
                    vary = VarySpec(rngRange(-20.0, 60.0), rngRange(-50.0, 60.0), rngRange(-8.0, 8.0), rngRange(0.9, 1.2), rngRange(-0.14, 0.0), rngRange(-8.0, 8.0)),
                ),
                ViewSpec(
                    1790.0, 672.0, -90.0, 340.0, 0.46, 20.0, 900.0, 900.0, 0.5, 60.0, 430.0,
                    84.0, 5.5, 1.15, 400.0, 400.0,
                    vary = VarySpec(rngRange(-20.0, 50.0), rngRange(-10.0, 50.0), null, rngRange(0.9, 1.04), rngRange(-0.1, 0.08), rngRange(-10.0, 8.0)),
                    bands = arrayOf(
                        BandSpec(102.0, 0.0, PART_MIXED, 0.96, 40.0, 8.0, 0.0, 0.10, 6.0),
                        BandSpec(28.0, -4.0, PART_GROOVE, 0.88, 8.0, 4.0, 0.42, 0.6, -5.0),
                        BandSpec(56.0, 2.0, PART_CALM, 0.96, 6.0, 2.0, 0.94, 1.0, 4.0),
                        BandSpec(5.0, 13.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                        BandSpec(24.0, 8.0, PART_OPEN, 0.5, 3.0, 22.0, 1.0, 1.0, 4.0),
                    ),
                ),
            ),
        ),
        RingsSceneId.PLAYER to SceneSpec(
            text = box(150.0, 760.0, 1200.0, 320.0),
            edgeOut = true,
            bands = arrayOf(
                BandSpec(46.0, 0.0, PART_OPEN, 0.60, 22.0, 3.0, 0.0, 0.05, 5.0),
                BandSpec(36.0, 10.0, PART_DENSE, 0.84, 4.0, 3.0, 0.0, 0.10, -5.0),
                BandSpec(20.0, 12.0, PART_DENSE, 0.9, 2.0, 2.0, 0.9, 1.0, 4.0),
                BandSpec(4.0, 11.0, PART_DENSE, 0.85, 1.5, 1.5, 1.0, 1.0, -6.0, 3.0),
                BandSpec(14.0, 8.0, PART_OPEN, 0.4, 2.0, 12.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1560.0, 1026.0, -118.0, 1900.0, 0.5, -10.0, 430.0, 900.0, 0.0, 260.0, 420.0,
                    76.0, 3.0, 1.0, 160.0, 460.0,
                    vary = VarySpec(rngRange(-30.0, 60.0), rngRange(-4.0, 16.0), null, rngRange(0.75, 1.3), rngRange(-0.08, 0.08), rngRange(-3.0, 3.0)),
                ),
                ViewSpec(
                    1800.0, 962.0, -150.0, 290.0, 1.0, 0.0, 300.0, 420.0, 0.0, 60.0, 260.0,
                    60.0, 3.4, 1.0, 200.0, 240.0,
                    vary = VarySpec(rngRange(0.0, 20.0), rngRange(0.0, 36.0), rngRange(-6.0, 10.0), rngRange(0.9, 1.25), rngRange(-0.2, 0.0), null),
                ),
            ),
        ),
        RingsSceneId.WHEEL to SceneSpec(
            text = box(0.0, 0.0, 0.0, 0.0),
            edgeOut = true,
            bands = arrayOf(
                BandSpec(176.0, 0.0, PART_MIXED, 0.95, 70.0, 8.0, 0.0, 0.10, 5.0),
                BandSpec(42.0, 3.0, PART_DENSE, 0.88, 4.0, 3.0, 0.42, 0.58, -5.0),
                BandSpec(112.0, 3.0, PART_CALM, 0.96, 3.0, 3.0, 0.92, 1.0, 4.0),
                BandSpec(8.0, 22.0, PART_DENSE, 0.75, 2.0, 2.0, 0.95, 1.0, -7.0, 5.0),
                BandSpec(44.0, 16.0, PART_OPEN, 0.6, 3.0, 26.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(960.0, 540.0, -90.0, 900.0, 1.0, 0.0, 900.0, 900.0, 0.0, 40.0, 500.0, 110.0, 7.0, 1.2, 500.0, 500.0),
            ),
        ),
    )

    fun seedOf(seed: Int): Int = if (seed == 0) 0 else 1 + (abs(seed) - 1) % SEEDS

    fun viewIndex(scene: RingsSceneId, seed: Int): Int {
        val views = (SPECS[scene] ?: SPECS.getValue(RingsSceneId.HOME)).views
        return seedOf(seed) % views.size
    }

    fun viewCount(scene: RingsSceneId): Int = (SPECS[scene] ?: SPECS.getValue(RingsSceneId.HOME)).views.size

    fun sceneFor(page: LookPage): RingsSceneId = when (page.screen) {
        LookScreen.HOME -> RingsSceneId.HOME
        LookScreen.LIVE -> if (page.isGuide) RingsSceneId.LIST else RingsSceneId.LIVE
        LookScreen.LISTS -> RingsSceneId.LIST
        LookScreen.PROGRAMMES -> RingsSceneId.PROGRAMMES
        LookScreen.DETAILS -> RingsSceneId.FILM
        LookScreen.PROFILES -> RingsSceneId.PROFILES
        LookScreen.SETTINGS -> RingsSceneId.SETTINGS
        LookScreen.PLAYER -> RingsSceneId.PLAYER
    }

    fun sceneFor(screen: LookScreen): RingsSceneId = when (screen) {
        LookScreen.HOME -> RingsSceneId.HOME
        LookScreen.LIVE -> RingsSceneId.LIVE
        LookScreen.LISTS -> RingsSceneId.LIST
        LookScreen.PROGRAMMES -> RingsSceneId.PROGRAMMES
        LookScreen.DETAILS -> RingsSceneId.FILM
        LookScreen.PROFILES -> RingsSceneId.PROFILES
        LookScreen.SETTINGS -> RingsSceneId.SETTINGS
        LookScreen.PLAYER -> RingsSceneId.PLAYER
    }

    /** Compiles the 91-parameter vector of [scene] for [isLight], [seed], and [strength] into [out] without allocating. */
    fun compile(
        out: DoubleArray,
        scene: RingsSceneId,
        isLight: Boolean,
        seed: Int,
        strength: LookStrength,
    ): DoubleArray {
        val sd = seedOf(seed)
        val base = SPECS[scene] ?: SPECS.getValue(RingsSceneId.HOME)
        val view = base.views[sd % base.views.size]
        val bands = view.bands ?: base.bands
        val text = view.text ?: base.text
        val edgeOut = view.edgeOut ?: base.edgeOut
        val fall = view.fall ?: 110.0
        val theme = if (isLight) LIGHT_THEME else DARK_THEME
        val r = RingsRng(sd * 7919 + scene.key.length * 31 + (scene.key[0].code shl 4))
        repeat(8) { r.next() }

        fun one(n: Double): Double = if (sd != 0) (r.next() * 2.0 - 1.0) * n else { r.next(); 0.0 }
        val v = if (sd != 0) view.vary else null
        fun between(range: DoubleArray?, default: Double): Double {
            val x = r.next()
            return if (range != null) range[0] + (range[1] - range[0]) * x else default
        }

        out.fill(0.0)
        val flipX = if (v != null && v.mirror && (((sd * 5 + 3) shr 1) and 1) != 0) -1.0 else 1.0

        out[RingsIdx.X] = 960.0 + flipX * (view.atX + between(v?.x, 0.0) - 960.0)
        out[RingsIdx.Y] = view.atY + between(v?.y, 0.0)
        var dir = (view.dir + between(v?.dir, 0.0)) * RAD
        if (flipX < 0.0) dir = PI - dir
        out[RingsIdx.DIR] = dir
        out[RingsIdx.SIZE] = ln(view.size * between(v?.size, 1.0))
        out[RingsIdx.SQUASH] = (view.squash + between(v?.squash, 0.0)).coerceIn(0.18, 1.0)
        out[RingsIdx.ROLL] = flipX * (view.roll + between(v?.roll, 0.0)) * RAD

        val pReach = view.reachBefore * (1.0 + min(0.0, one(0.14)))
        val qReach = view.reachAfter * (1.0 + min(0.0, one(0.14)))
        out[RingsIdx.BEFORE] = if (flipX < 0.0) qReach else pReach
        out[RingsIdx.AFTER] = if (flipX < 0.0) pReach else qReach
        out[RingsIdx.FLOOR] = view.floor
        out[RingsIdx.LAMP] = flipX * (view.lamp + one(0.34) * view.lampW)
        out[RingsIdx.LAMP_W] = view.lampW * (1.0 + one(0.18))

        // Band rhythms: 0 = original, 1 = open lane, 2 = swapped lead, 3 = narrow tracks.
        var rhythm = if (sd != 0) (sd * 5 + (sd / 3) + scene.key.length) % 4 else 0
        if (base.fix && rhythm == 2) rhythm = 1
        var lead = 0
        for (i in 1 until RingsIdx.BANDS) if (bands[i].w > bands[lead].w) lead = i
        val other = if (lead > 2) 2 else if (lead == 0) 2 else 0
        val mid = if (lead > 2) 3 else 1

        var was = 0.0
        var now = 0.0
        for (i in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + i * RingsIdx.BN
            val q = bands[i]
            var w = q.w * (1.0 + one(0.18))
            var g = q.gap * (1.0 + one(0.5))
            if (theme.lap > 0.0 && i > 0 && q.gap < 9.0 && q.w > 9.0 && bands[i - 1].w > 9.0) g -= theme.lap
            when (rhythm) {
                1 -> {
                    if (i == max(lead, other)) {
                        g = max(0.0, g) * 0.5 + (q.w + bands[min(lead, other)].w) * 0.20
                    }
                    if (i == lead) w *= 0.84 else if (i == other) w *= 0.68
                }
                2 -> {
                    if (i == lead) w *= 0.50 else if (i == other) w = bands[lead].w * 0.88 * (1.0 + one(0.10))
                }
                3 -> {
                    if (i == lead) w *= 0.70
                    else if (i == mid) { w *= 1.8; g = g * 0.6 + 6.0 }
                    else if (i == other) w *= 0.80
                    if (i == mid + 1) g = g * 0.6 + 8.0
                    if (i == 3 && mid != 3) { w *= 1.7; g *= 0.6 }
                }
            }
            if (q.w == 0.0) { w = 0.0; g = 0.0 }
            was += q.w + q.gap
            now += w + g
            out[o + RingsIdx.JW] = w
            out[o + RingsIdx.JGAP] = g
        }

        val scale = if (now > 1e-6) was / now else 1.0
        val swap = rhythm == 2
        val main = if (swap) other else lead
        var sum = 0.0
        var hotAt = 0.0
        for (i in 0 until RingsIdx.BANDS) {
            val o = RingsIdx.B0 + i * RingsIdx.BN
            val q = bands[i]
            out[o + RingsIdx.JW] *= scale
            out[o + RingsIdx.JGAP] *= scale
            if (i == main) hotAt = sum + out[o + RingsIdx.JGAP] + out[o + RingsIdx.JW] * (0.30 + 0.40 * r.next())
            sum += out[o + RingsIdx.JW] + out[o + RingsIdx.JGAP]

            val partBase = if (sd != 0 && i < 4 && q.w > 9.0) {
                when (i) {
                    mid -> when (floor(r.next() * 3.0).toInt()) {
                        0 -> PART_GROOVE
                        1 -> PART_DENSE
                        else -> PART_MIXED
                    }
                    main -> when (floor(r.next() * 4.0).toInt()) {
                        0 -> PART_MIXED
                        1 -> PART_DENSE
                        2 -> PART_MIXED
                        else -> PART_CALM
                    }
                    else -> when (floor(r.next() * 4.0).toInt()) {
                        0 -> PART_CALM
                        1 -> if (out[o + RingsIdx.JW] > 90.0 && rhythm != 1) PART_OPEN else PART_DENSE
                        2 -> PART_MIXED
                        else -> PART_CALM
                    }
                }
            } else {
                q.part
            }
            out[o + RingsIdx.JWIN] = partBase + (if (sd != 0) r.next() * 60.0 - 30.0 else 0.0)
            out[o + RingsIdx.JMUCH] = q.much
            var softIn = q.softIn * (1.0 + one(0.3))
            var softOut = q.softOut * (1.0 + one(0.3))
            if (q.w > 40.0 && i != 0) {
                softIn *= theme.edge
                softOut *= theme.edge
            }
            out[o + RingsIdx.JSOFT_IN] = softIn
            out[o + RingsIdx.JSOFT_OUT] = softOut

            val cOff = one(0.05)
            val c0 = if (swap) 1.0 - q.to else q.from
            val c1 = if (swap) 1.0 - q.from else q.to
            out[o + RingsIdx.JFROM] = (c0 + cOff).coerceIn(0.0, 1.0)
            out[o + RingsIdx.JTO] = (c1 + cOff).coerceIn(0.0, 1.0)
            val dirSign = if (sd != 0 && (((sd * 13) shr 1) and 1) != 0) -1.0 else 1.0
            out[o + RingsIdx.JSPEED] = q.speed * (1.0 + one(0.35)) * dirSign
            out[o + RingsIdx.JASKEW] = q.askew * (1.0 + one(0.4))
        }

        out[RingsIdx.START] = if (edgeOut) -sum else 0.0
        out[RingsIdx.HOT_AT] = if (sd != 0) hotAt else view.hotAt
        out[RingsIdx.HOT_W] = view.hotW * (1.0 + one(0.3))
        out[RingsIdx.HOT] = view.hot * (if (strength == LookStrength.CALM) 0.8 else 1.0)
        val hr = when (strength) {
            LookStrength.STRONG -> 1.12
            LookStrength.CALM -> 0.8
            LookStrength.NORMAL -> 1.0
        }
        val h0 = view.hotBefore * hr * (1.0 + one(0.30))
        val h1 = view.hotAfter * hr * (1.0 + one(0.30))
        out[RingsIdx.HOT_BEFORE] = if (flipX < 0.0) h1 else h0
        out[RingsIdx.HOT_AFTER] = if (flipX < 0.0) h0 else h1
        out[RingsIdx.TRACKS] = RingsLut.strengthFine(strength)
        out[RingsIdx.SHINE] = theme.shine

        if (text != null) {
            out[RingsIdx.CALM_X] = text[0]
            out[RingsIdx.CALM_Y] = text[1]
            out[RingsIdx.CALM_W] = text[2]
            out[RingsIdx.CALM_H] = text[3]
            out[RingsIdx.CALM] = 0.86
        } else {
            out[RingsIdx.CALM] = 0.0
        }
        out[RingsIdx.CALM_FALL] = fall
        out[RingsIdx.CALM_MOST] = main.toDouble()
        out[RingsIdx.CLOCK] = base.clock
        out[RingsIdx.FOOT_X] = if (base.foot > 0.0) base.foot else 600.0
        out[RingsIdx.FOOT] = if (base.foot > 0.0) 0.9 else 0.0
        out[RingsIdx.RAIL] = if (scene.hasRail) 0.94 else 0.0
        out[RingsIdx.RAIL_TO] = 390.0

        out[RingsIdx.BITE] = theme.bite
        out[RingsIdx.SOFT] = theme.soft
        out[RingsIdx.BODY] = theme.body
        out[RingsIdx.LIT] = theme.lit
        out[RingsIdx.TILT_W] = theme.tiltW
        out[RingsIdx.JITTER] = theme.jitter
        out[RingsIdx.GRAIN_HUE] = theme.grainHue
        out[RingsIdx.CARVE] = theme.carve
        out[RingsIdx.COARSE] = theme.coarse
        return out
    }

    // Tight resting seed-0 bounding boxes (all multiples of 4) for CPU still pictures in RingsStill.
    private val PIC_HOME = LookPicture("rings-home", "rings-home", left = 1160, top = 228, width = 760, height = 632, column = 0f)
    private val PIC_LIST = LookPicture("rings-list", "rings-list", left = 1836, top = 156, width = 84, height = 924, column = 0f)
    private val PIC_LIVE = LookPicture("rings-live", "rings-live", left = 1380, top = 656, width = 540, height = 404, column = 0f)
    private val PIC_PROGRAMMES = LookPicture("rings-programmes", "rings-programmes", left = 1708, top = 0, width = 212, height = 1080, column = 0f)
    private val PIC_DETAILS = LookPicture("rings-film", "rings-film", left = 0, top = 0, width = 836, height = 1080, column = 0f)
    private val PIC_PROFILES = LookPicture("rings-profiles", "rings-profiles", left = 0, top = 0, width = 1920, height = 1080, column = 0f)
    private val PIC_SETTINGS = LookPicture("rings-settings", "rings-settings", left = 1348, top = 428, width = 572, height = 652, column = 0f)
    private val PIC_PLAYER = LookPicture("rings-player", "rings-player", left = 1168, top = 732, width = 752, height = 348, column = 0f)

    private val SPOT_HOME = LookSpot(PIC_HOME)
    private val SPOT_LIST = LookSpot(PIC_LIST)
    private val SPOT_LIVE = LookSpot(PIC_LIVE)
    private val SPOT_PROGRAMMES = LookSpot(PIC_PROGRAMMES)
    private val SPOT_DETAILS = LookSpot(PIC_DETAILS)
    private val SPOT_PROFILES = LookSpot(PIC_PROFILES)
    private val SPOT_SETTINGS = LookSpot(PIC_SETTINGS)
    private val SPOT_PLAYER = LookSpot(PIC_PLAYER)

    fun spotOn(screen: LookScreen): LookSpot = when (screen) {
        LookScreen.HOME -> SPOT_HOME
        LookScreen.LISTS -> SPOT_LIST
        LookScreen.LIVE -> SPOT_LIVE
        LookScreen.PROGRAMMES -> SPOT_PROGRAMMES
        LookScreen.DETAILS -> SPOT_DETAILS
        LookScreen.PROFILES -> SPOT_PROFILES
        LookScreen.SETTINGS -> SPOT_SETTINGS
        LookScreen.PLAYER -> SPOT_PLAYER
    }

    fun sceneForPicture(picture: LookPicture): RingsSceneId = when (picture.dark) {
        "rings-home" -> RingsSceneId.HOME
        "rings-list" -> RingsSceneId.LIST
        "rings-live" -> RingsSceneId.LIVE
        "rings-programmes" -> RingsSceneId.PROGRAMMES
        "rings-film" -> RingsSceneId.FILM
        "rings-profiles" -> RingsSceneId.PROFILES
        "rings-settings" -> RingsSceneId.SETTINGS
        "rings-player" -> RingsSceneId.PLAYER
        else -> RingsSceneId.HOME
    }
}
