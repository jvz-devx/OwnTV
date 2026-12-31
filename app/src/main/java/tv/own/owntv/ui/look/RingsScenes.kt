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

/** A rectangle in 1920x1080 LTR design coordinates holding text or controls that resting rings stay clear of. */
internal data class RingsZone(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val label: String,
)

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
        val fall: Double = 44.0,
        val clock: Double = 0.0,
        val foot: Double = 0.0,
        val railTo: Double = 390.0,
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
            // Keeps nav, column, header+hero (left), rows (from y=540 across full width), clock, and hints clear.
            text = box(596.0, 514.0, 1324.0, 470.0),
            fall = 44.0,
            clock = 1.0,
            foot = 1388.0,
            railTo = 1428.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(126.0, 0.0, PART_MIXED, 0.96, 58.0, 10.0, 0.0, 0.10, 5.0),
                BandSpec(36.0, -4.0, PART_DENSE, 0.88, 8.0, 6.0, 0.40, 0.60, -4.0),
                BandSpec(82.0, -3.0, PART_CALM, 0.97, 10.0, 3.0, 0.92, 1.0, 3.0),
                BandSpec(6.0, 14.0, PART_DENSE, 0.75, 2.0, 2.0, 0.95, 1.0, -7.0, 4.0),
                BandSpec(36.0, 9.0, PART_OPEN, 0.55, 3.0, 28.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1880.0, 214.0, -104.0, 880.0, 0.64, -14.0, 460.0, 420.0, 0.0, -60.0, 380.0,
                    74.0, 6.0, 1.15, 300.0, 320.0,
                    vary = VarySpec(rngRange(-18.0, 30.0), rngRange(-16.0, 28.0), rngRange(-5.0, 5.0), rngRange(0.86, 1.16), rngRange(-0.06, 0.06), rngRange(-4.0, 4.0)),
                ),
                ViewSpec(
                    1816.0, 240.0, -118.0, 620.0, 0.72, -10.0, 440.0, 380.0, 0.0, -40.0, 360.0,
                    66.0, 5.5, 1.15, 280.0, 260.0,
                    vary = VarySpec(rngRange(-14.0, 36.0), rngRange(-14.0, 26.0), rngRange(-6.0, 6.0), rngRange(0.88, 1.14), rngRange(-0.06, 0.08), rngRange(-5.0, 5.0)),
                    bands = arrayOf(
                        BandSpec(108.0, 0.0, PART_MIXED, 0.96, 48.0, 8.0, 0.0, 0.10, 6.0),
                        BandSpec(30.0, -4.0, PART_GROOVE, 0.88, 7.0, 4.0, 0.42, 0.60, -5.0),
                        BandSpec(66.0, 1.0, PART_CALM, 0.96, 6.0, 2.5, 0.94, 1.0, 4.0),
                        BandSpec(5.0, 12.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 3.5),
                        BandSpec(28.0, 7.0, PART_OPEN, 0.50, 3.0, 22.0, 1.0, 1.0, 4.0),
                    ),
                ),
                ViewSpec(
                    1856.0, 258.0, -96.0, 1120.0, 0.56, -12.0, 480.0, 420.0, 0.0, -90.0, 380.0,
                    64.0, 5.5, 1.15, 280.0, 300.0,
                    vary = VarySpec(rngRange(-20.0, 30.0), rngRange(-16.0, 26.0), rngRange(-5.0, 5.0), rngRange(0.86, 1.16), rngRange(-0.06, 0.06), rngRange(-4.0, 4.0)),
                    bands = arrayOf(
                        BandSpec(104.0, 0.0, PART_MIXED, 0.95, 48.0, 10.0, 0.0, 0.10, 5.0),
                        BandSpec(30.0, -5.0, PART_DENSE, 0.86, 7.0, 5.0, 0.42, 0.60, -4.0),
                        BandSpec(62.0, -2.0, PART_CALM, 0.95, 7.0, 3.0, 0.94, 1.0, 3.0),
                        BandSpec(5.0, 12.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 3.5),
                        BandSpec(30.0, 7.0, PART_OPEN, 0.50, 3.0, 24.0, 1.0, 1.0, 4.0),
                    ),
                ),
            ),
        ),
        RingsSceneId.ROWS to SceneSpec(
            text = box(596.0, 40.0, 1266.0, 942.0),
            fall = 16.0,
            clock = 1.0,
            foot = 1618.0,
            railTo = 596.0,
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
                    1836.0, 994.0, -98.0, 1180.0, 0.46, -1.5, 420.0, 320.0, 0.0, -30.0, 320.0,
                    52.0, 4.5, 1.0, 220.0, 240.0,
                    vary = VarySpec(rngRange(-14.0, 26.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.86, 1.22), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
                ViewSpec(
                    1870.0, 994.0, -104.0, 920.0, 0.50, -2.0, 420.0, 340.0, 0.0, 20.0, 300.0,
                    50.0, 4.5, 1.0, 240.0, 240.0,
                    vary = VarySpec(rngRange(-12.0, 20.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.88, 1.20), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
            ),
        ),
        RingsSceneId.LIST to SceneSpec(
            // Clears Library hearts (x=1790..1850), EPG guide grid, poster titles, Search, Sport, clock, and hints.
            text = box(148.0, 40.0, 1714.0, 942.0),
            fall = 16.0,
            clock = 1.0,
            foot = 1668.0,
            railTo = 150.0,
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(0.0, 0.0, PART_OPEN, 0.0, 2.0, 2.0, 1.0, 1.0, 4.0),
                BandSpec(5.0, 0.0, PART_DENSE, 0.74, 2.0, 2.0, 1.0, 1.0, -5.0, 1.4),
                BandSpec(17.0, 4.0, PART_CALM, 0.97, 3.0, 3.0, 0.90, 1.0, -4.0),
                BandSpec(7.0, 3.0, PART_GROOVE, 0.90, 2.0, 2.0, 0.45, 0.62, 5.0),
                BandSpec(27.0, 2.0, PART_DENSE, 1.0, 4.0, 3.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1872.0, 680.0, 180.0, 1180.0, 1.0, 0.0, 560.0, 520.0, 0.0, -50.0, 420.0,
                    44.0, 3.2, 1.15, 300.0, 320.0,
                    vary = VarySpec(rngRange(0.0, 4.0), rngRange(-50.0, 50.0), null, rngRange(0.86, 1.22), null, rngRange(-0.5, 0.5)),
                ),
                ViewSpec(
                    1872.0, 540.0, 180.0, 1520.0, 1.0, 0.0, 540.0, 560.0, 0.0, 40.0, 420.0,
                    44.0, 3.2, 1.15, 320.0, 300.0,
                    vary = VarySpec(rngRange(0.0, 4.0), rngRange(-60.0, 70.0), null, rngRange(0.84, 1.20), null, rngRange(-0.4, 0.4)),
                ),
                ViewSpec(
                    1872.0, 780.0, 179.0, 1020.0, 1.0, 0.0, 560.0, 480.0, 0.0, -80.0, 380.0,
                    44.0, 3.4, 1.15, 300.0, 280.0,
                    vary = VarySpec(rngRange(0.0, 4.0), rngRange(-50.0, 40.0), rngRange(-1.0, 1.5), rngRange(0.88, 1.18), null, rngRange(-0.5, 0.5)),
                ),
            ),
        ),
        RingsSceneId.LIVE to SceneSpec(
            // Clears channel list + hearts and right preview pane (including up to 9-line descriptions and upcoming rows).
            text = box(596.0, 40.0, 1266.0, 942.0),
            fall = 16.0,
            clock = 1.0,
            foot = 1638.0,
            railTo = 596.0,
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(18.0, 0.0, PART_OPEN, 0.52, 10.0, 3.0, 1.0, 1.0, 4.0),
                BandSpec(6.0, 4.0, PART_DENSE, 0.76, 2.0, 2.0, 1.0, 1.0, -5.0, 1.6),
                BandSpec(32.0, 7.0, PART_CALM, 0.97, 5.0, 4.0, 0.92, 1.0, -4.0),
                BandSpec(13.0, 4.0, PART_GROOVE, 0.90, 3.0, 3.0, 0.45, 0.62, 5.0),
                BandSpec(56.0, 2.0, PART_MIXED, 1.0, 7.0, 5.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1856.0, 992.0, -98.0, 1040.0, 0.46, -1.2, 340.0, 300.0, 0.0, -20.0, 280.0,
                    48.0, 4.4, 1.15, 220.0, 220.0,
                    vary = VarySpec(rngRange(-10.0, 22.0), rngRange(0.0, 6.0), rngRange(-3.0, 3.0), rngRange(0.88, 1.20), rngRange(-0.05, 0.06), rngRange(-1.0, 1.0)),
                ),
                ViewSpec(
                    1874.0, 992.0, -106.0, 840.0, 0.50, -1.6, 340.0, 320.0, 0.0, 20.0, 280.0,
                    48.0, 4.4, 1.15, 220.0, 240.0,
                    vary = VarySpec(rngRange(-8.0, 18.0), rngRange(0.0, 6.0), rngRange(-3.0, 3.0), rngRange(0.88, 1.20), rngRange(-0.05, 0.06), rngRange(-1.0, 1.0)),
                ),
                ViewSpec(
                    1842.0, 994.0, -93.0, 1260.0, 0.44, -0.8, 320.0, 280.0, 0.0, -30.0, 280.0,
                    48.0, 4.4, 1.15, 220.0, 220.0,
                    vary = VarySpec(rngRange(-8.0, 22.0), rngRange(0.0, 6.0), rngRange(-2.5, 2.5), rngRange(0.88, 1.18), rngRange(-0.04, 0.05), rngRange(-1.0, 1.0)),
                ),
            ),
        ),
        RingsSceneId.PROGRAMMES to SceneSpec(
            // Clears both ProgrammeDayPage (120..1800, 56..1040) and WatchbackOverPlayer (0..1856, 44..980 + hints).
            text = box(0.0, 40.0, 1862.0, 942.0),
            fall = 16.0,
            foot = 1824.0,
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(0.0, 0.0, PART_OPEN, 0.0, 2.0, 2.0, 1.0, 1.0, 4.0),
                BandSpec(5.0, 0.0, PART_DENSE, 0.74, 2.0, 2.0, 1.0, 1.0, -5.0, 1.4),
                BandSpec(17.0, 4.0, PART_CALM, 0.96, 3.0, 3.0, 0.90, 1.0, -4.0),
                BandSpec(8.0, 3.0, PART_GROOVE, 0.88, 2.0, 2.0, 0.45, 0.62, 5.0),
                BandSpec(28.0, 2.0, PART_MIXED, 0.98, 5.0, 4.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1872.0, 540.0, 180.0, 1820.0, 1.0, 0.0, 600.0, 600.0, 0.0, 80.0, 460.0,
                    44.0, 3.4, 1.10, 340.0, 360.0,
                    vary = VarySpec(rngRange(0.0, 4.0), rngRange(-100.0, 100.0), null, rngRange(0.78, 1.25), null, rngRange(-0.4, 0.4)),
                ),
                ViewSpec(
                    1872.0, 660.0, 180.0, 1280.0, 1.0, 0.0, 580.0, 540.0, 0.0, -60.0, 420.0,
                    44.0, 3.4, 1.10, 320.0, 320.0,
                    vary = VarySpec(rngRange(0.0, 4.0), rngRange(-90.0, 80.0), null, rngRange(0.82, 1.22), null, rngRange(-0.4, 0.4)),
                ),
            ),
        ),
        RingsSceneId.FILM to SceneSpec(
            // Frames the poster on the left (x=0..556) and keeps all right-side text, buttons, cast, and hints clear.
            text = box(556.0, 16.0, 1368.0, 982.0),
            fall = 42.0,
            foot = 1288.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(86.0, 0.0, PART_CALM, 0.96, 38.0, 8.0, 1.0, 0.92, 5.0),
                BandSpec(32.0, -4.0, PART_DENSE, 0.88, 8.0, 6.0, 0.60, 0.42, -5.0),
                BandSpec(132.0, -4.0, PART_MIXED, 0.97, 10.0, 3.0, 0.10, 0.0, 4.0),
                BandSpec(6.0, 18.0, PART_DENSE, 0.75, 2.0, 2.0, 0.0, 0.0, -7.0, 4.0),
                BandSpec(38.0, 10.0, PART_OPEN, 0.60, 3.0, 30.0, 0.0, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    76.0, 36.0, -120.0, 520.0, 1.0, 0.0, 1240.0, 520.0, 0.0, 100.0, 460.0,
                    144.0, 6.5, 1.15, 640.0, 420.0,
                    vary = VarySpec(rngRange(-30.0, 16.0), rngRange(-26.0, 26.0), rngRange(-8.0, 8.0), rngRange(0.90, 1.08), rngRange(-0.10, 0.0), rngRange(-10.0, 10.0)),
                ),
                ViewSpec(
                    218.0, 74.0, -96.0, 620.0, 0.62, -18.0, 1480.0, 480.0, 0.0, -160.0, 480.0,
                    132.0, 6.5, 1.15, 720.0, 380.0,
                    vary = VarySpec(rngRange(-28.0, 14.0), rngRange(-16.0, 24.0), rngRange(-5.0, 4.0), rngRange(0.90, 1.08), rngRange(-0.06, 0.06), rngRange(-4.0, 5.0)),
                ),
                ViewSpec(
                    98.0, 620.0, -128.0, 440.0, 1.0, 0.0, 1120.0, 620.0, 0.0, -140.0, 420.0,
                    132.0, 6.5, 1.15, 500.0, 280.0,
                    vary = VarySpec(rngRange(-34.0, 10.0), rngRange(-26.0, 26.0), rngRange(-8.0, 6.0), rngRange(0.92, 1.10), rngRange(-0.10, 0.0), rngRange(-8.0, 8.0)),
                ),
            ),
        ),
        RingsSceneId.SERIES to SceneSpec(
            text = box(556.0, 16.0, 1368.0, 982.0),
            fall = 42.0,
            foot = 1288.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(86.0, 0.0, PART_CALM, 0.96, 38.0, 8.0, 0.0, 0.12, 5.0),
                BandSpec(32.0, -4.0, PART_GROOVE, 0.90, 8.0, 6.0, 0.42, 0.58, -5.0),
                BandSpec(120.0, -3.0, PART_DENSE, 0.97, 8.0, 3.0, 0.95, 1.0, 4.0),
                BandSpec(6.0, 16.0, PART_DENSE, 0.75, 1.5, 1.5, 1.0, 1.0, -7.0, 4.0),
                BandSpec(36.0, 10.0, PART_OPEN, 0.50, 3.0, 30.0, 1.0, 1.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    76.0, 36.0, -120.0, 520.0, 1.0, 0.0, 1240.0, 520.0, 0.0, 100.0, 460.0,
                    140.0, 6.5, 1.10, 520.0, 260.0,
                    vary = VarySpec(rngRange(-30.0, 16.0), rngRange(-26.0, 26.0), rngRange(-8.0, 8.0), rngRange(0.90, 1.08), rngRange(-0.10, 0.0), rngRange(-10.0, 10.0)),
                ),
            ),
        ),
        RingsSceneId.PROFILES to SceneSpec(
            // Clears centered title and full-width row of profile tiles, 2-line names, and kids badges.
            text = box(36.0, 274.0, 1848.0, 546.0),
            fall = 44.0,
            edgeOut = true,
            bands = arrayOf(
                BandSpec(110.0, 0.0, PART_MIXED, 0.97, 62.0, 12.0, 0.0, 0.10, 5.0),
                BandSpec(34.0, -4.0, PART_GROOVE, 0.90, 8.0, 6.0, 0.40, 0.60, -4.0),
                BandSpec(76.0, -3.0, PART_CALM, 0.98, 10.0, 4.0, 0.90, 1.0, 4.0),
                BandSpec(6.0, 12.0, PART_DENSE, 0.75, 2.0, 2.0, 1.0, 1.0, -7.0, 5.0),
                BandSpec(38.0, 10.0, PART_OPEN, 0.50, 3.0, 28.0, 1.0, 1.0, 3.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1040.0, 852.0, -90.0, 1820.0, 0.76, -3.5, 1360.0, 1360.0, 0.0, -240.0, 620.0,
                    76.0, 7.0, 1.20, 720.0, 720.0,
                    vary = VarySpec(rngRange(-120.0, 120.0), rngRange(0.0, 24.0), rngRange(-4.0, 4.0), rngRange(0.84, 1.22), rngRange(-0.08, 0.08), rngRange(-2.5, 2.5), mirror = true),
                ),
                ViewSpec(
                    960.0, 868.0, -90.0, 1460.0, 0.64, 3.0, 1280.0, 1280.0, 0.0, 180.0, 580.0,
                    72.0, 7.0, 1.20, 660.0, 660.0,
                    vary = VarySpec(rngRange(-140.0, 140.0), rngRange(0.0, 22.0), rngRange(-4.0, 4.0), rngRange(0.86, 1.20), rngRange(-0.06, 0.08), rngRange(-3.0, 3.0), mirror = true),
                ),
                ViewSpec(
                    960.0, 848.0, -90.0, 2360.0, 0.84, 0.0, 1440.0, 1440.0, 0.0, -180.0, 660.0,
                    74.0, 7.0, 1.20, 760.0, 760.0,
                    vary = VarySpec(rngRange(-160.0, 160.0), rngRange(0.0, 26.0), null, rngRange(0.82, 1.24), rngRange(-0.08, 0.08), rngRange(-2.0, 2.0)),
                ),
            ),
        ),
        RingsSceneId.SETTINGS to SceneSpec(
            // Clears rows (y=140..905), values/switches (x=1500..1870), help text (y=880..980), clock, and hints.
            text = box(596.0, 40.0, 1278.0, 942.0),
            fall = 16.0,
            clock = 1.0,
            foot = 1528.0,
            railTo = 596.0,
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(20.0, 0.0, PART_OPEN, 0.52, 10.0, 3.0, 1.0, 1.0, 4.0),
                BandSpec(6.0, 4.0, PART_DENSE, 0.76, 2.0, 2.0, 1.0, 1.0, -5.0, 1.8),
                BandSpec(32.0, 7.0, PART_CALM, 0.97, 5.0, 4.0, 0.92, 1.0, -4.0),
                BandSpec(14.0, 4.0, PART_GROOVE, 0.90, 3.0, 3.0, 0.44, 0.62, 5.0),
                BandSpec(58.0, 2.0, PART_MIXED, 1.0, 7.0, 5.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1836.0, 994.0, -98.0, 1180.0, 0.46, -1.5, 420.0, 320.0, 0.0, -30.0, 320.0,
                    52.0, 4.5, 1.15, 240.0, 220.0,
                    vary = VarySpec(rngRange(-14.0, 26.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.86, 1.22), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
                ViewSpec(
                    1870.0, 994.0, -104.0, 920.0, 0.50, -2.0, 420.0, 340.0, 0.0, 20.0, 300.0,
                    50.0, 4.5, 1.15, 240.0, 240.0,
                    vary = VarySpec(rngRange(-12.0, 20.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.88, 1.20), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
            ),
        ),
        RingsSceneId.PLAYER to SceneSpec(
            // Clears HudWho, title, clock, timeline, action buttons (y=744..976), and HUD hints (x=632..1460).
            text = box(170.0, 740.0, 1692.0, 238.0),
            fall = 16.0,
            foot = 1484.0,
            edgeOut = true,
            fix = true,
            bands = arrayOf(
                BandSpec(18.0, 0.0, PART_OPEN, 0.52, 10.0, 3.0, 1.0, 1.0, 4.0),
                BandSpec(6.0, 4.0, PART_DENSE, 0.76, 2.0, 2.0, 1.0, 1.0, -5.0, 1.6),
                BandSpec(30.0, 7.0, PART_CALM, 0.97, 4.0, 4.0, 0.92, 1.0, -4.0),
                BandSpec(13.0, 4.0, PART_GROOVE, 0.90, 3.0, 3.0, 0.44, 0.62, 5.0),
                BandSpec(54.0, 2.0, PART_MIXED, 1.0, 7.0, 5.0, 0.12, 0.0, 4.0),
            ),
            views = arrayOf(
                ViewSpec(
                    1816.0, 992.0, -96.0, 1340.0, 0.46, -1.4, 460.0, 340.0, 0.0, -30.0, 320.0,
                    48.0, 4.0, 1.10, 240.0, 240.0,
                    vary = VarySpec(rngRange(-18.0, 28.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.86, 1.22), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
                ViewSpec(
                    1854.0, 992.0, -104.0, 980.0, 0.50, -1.8, 440.0, 340.0, 0.0, 20.0, 300.0,
                    48.0, 4.0, 1.10, 240.0, 240.0,
                    vary = VarySpec(rngRange(-14.0, 22.0), rngRange(0.0, 7.0), rngRange(-3.0, 3.0), rngRange(0.88, 1.20), rngRange(-0.05, 0.06), rngRange(-1.2, 1.2)),
                ),
            ),
        ),
        RingsSceneId.WHEEL to SceneSpec(
            text = box(0.0, 0.0, 0.0, 0.0),
            fall = 110.0,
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

    /**
     * Authoritative text and control zones (1920x1080 LTR; RTL mirrors both UI and backdrop identically)
     * derived from the real page composables. Resting rings must put no visible pigment inside these zones.
     */
    private val TEXT_ZONES: Map<LookScreen, List<RingsZone>> = mapOf(
        LookScreen.HOME to listOf(
            RingsZone(0, 0, 596, 1080, "nav+column"),
            RingsZone(596, 40, 1404, 540, "header+hero"),
            RingsZone(1692, 44, 1880, 108, "clock"),
            RingsZone(596, 540, 1920, 980, "rows+titles"),
            RingsZone(624, 988, 1364, 1036, "hints"),
        ),
        LookScreen.LIVE to listOf(
            RingsZone(0, 0, 596, 1080, "nav+column"),
            RingsZone(596, 40, 1880, 108, "header+clock"),
            RingsZone(596, 136, 1860, 980, "channels+hearts+preview"),
            RingsZone(624, 988, 1612, 1036, "hints"),
        ),
        LookScreen.LISTS to listOf(
            RingsZone(0, 0, 148, 1080, "nav"),
            RingsZone(172, 40, 1880, 108, "header+clock"),
            RingsZone(148, 110, 1860, 980, "grid+posters+hearts+search+sport"),
            RingsZone(176, 988, 1644, 1036, "hints"),
        ),
        LookScreen.SETTINGS to listOf(
            RingsZone(0, 0, 596, 1080, "nav+column"),
            RingsZone(596, 40, 1880, 108, "header+clock"),
            RingsZone(596, 136, 1872, 980, "rows+values+switches+help"),
            RingsZone(624, 988, 1500, 1036, "hints"),
        ),
        LookScreen.PROGRAMMES to listOf(
            RingsZone(0, 40, 1860, 980, "days+programmes+watchback"),
            RingsZone(116, 980, 1804, 1042, "bottom-rows+hints"),
        ),
        LookScreen.DETAILS to listOf(
            RingsZone(608, 40, 1864, 980, "title+meta+buttons+plot+cast"),
            RingsZone(608, 988, 1264, 1036, "hints"),
        ),
        LookScreen.PROFILES to listOf(
            RingsZone(64, 296, 1856, 798, "title+tiles+names+kids"),
        ),
        LookScreen.PLAYER to listOf(
            RingsZone(172, 744, 572, 1040, "hud-who"),
            RingsZone(632, 744, 1860, 976, "title+clock+timeline+buttons"),
            RingsZone(632, 988, 1460, 1036, "hints"),
        ),
    )

    fun textZonesFor(screen: LookScreen): List<RingsZone> = TEXT_ZONES.getValue(screen)

    /** Top y of the visible backdrop surface for [screen] (the player HUD covers only the bottom 336 px). */
    fun viewportTopFor(screen: LookScreen): Int = if (screen == LookScreen.PLAYER) 744 else 0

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
        val fall = view.fall ?: base.fall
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
            out[RingsIdx.CALM] = 1.0
        } else {
            out[RingsIdx.CALM] = 0.0
        }
        out[RingsIdx.CALM_FALL] = fall
        out[RingsIdx.CALM_MOST] = main.toDouble()
        out[RingsIdx.CLOCK] = base.clock
        out[RingsIdx.FOOT_X] = if (base.foot > 0.0) base.foot else 600.0
        out[RingsIdx.FOOT] = if (base.foot > 0.0) 1.0 else 0.0
        out[RingsIdx.RAIL] = if (scene.hasRail) 1.0 else 0.0
        out[RingsIdx.RAIL_TO] = base.railTo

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
    private val PIC_HOME = LookPicture("rings-home", "rings-home", left = 1492, top = 188, width = 428, height = 332, column = 0f)
    private val PIC_LIST = LookPicture("rings-list", "rings-list", left = 1864, top = 352, width = 56, height = 660, column = 0f)
    private val PIC_LIVE = LookPicture("rings-live", "rings-live", left = 1616, top = 980, width = 304, height = 100, column = 0f)
    private val PIC_PROGRAMMES = LookPicture("rings-programmes", "rings-programmes", left = 1864, top = 132, width = 56, height = 816, column = 0f)
    private val PIC_DETAILS = LookPicture("rings-film", "rings-film", left = 0, top = 0, width = 560, height = 1012, column = 0f)
    private val PIC_PROFILES = LookPicture("rings-profiles", "rings-profiles", left = 168, top = 840, width = 1752, height = 240, column = 0f)
    private val PIC_SETTINGS = LookPicture("rings-settings", "rings-settings", left = 1472, top = 980, width = 448, height = 100, column = 0f)
    private val PIC_PLAYER = LookPicture("rings-player", "rings-player", left = 1416, top = 976, width = 504, height = 104, column = 0f)

    private val SPOT_HOME = LookSpot(PIC_HOME)
    private val SPOT_LIST = LookSpot(PIC_LIST)
    private val SPOT_LIVE = LookSpot(PIC_LIVE)
    private val SPOT_PROGRAMMES = LookSpot(PIC_PROGRAMMES)
    private val SPOT_DETAILS = LookSpot(PIC_DETAILS, column = true)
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
