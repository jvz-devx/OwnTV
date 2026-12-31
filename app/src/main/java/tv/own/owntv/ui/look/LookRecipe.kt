package tv.own.owntv.ui.look

/** One color of a list: how light it is, its share of the accent's chroma, and where its hue goes. */
internal class LookRow(val light: Float, val chroma: Float, val turn: Float)

/** The six colors a pattern runs through, still without a hue. [places] says where in the list each one lies. */
internal class LookList(
    val rows: List<LookRow>,
    val places: FloatArray,
    /** The chroma of the accent is held between these two. */
    val leastChroma: Float,
    val mostChroma: Float,
    /** How many degrees a [LookRow.turn] of 1 is. */
    val spread: Float,
    val turn: Float,
    /** How much of the cream of the focus fill the brightest color takes. */
    val warm: Float,
)

/** The grain of a picture: how far it moves a pixel in the list (in the dark, and from [full] on) and its hue. */
internal class LookGrain(val amount: Float, val dark: Float, val full: Float, val hue: Float)

/** How wide the menu is at the size of the interface the pictures are drawn for. */
internal const val LOOK_MENU = 148

/** One uncolored picture in the assets, and the part of a 1920 x 1080 screen it covers. */
internal class LookPicture(
    val dark: String,
    val light: String,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    /** How much of the panel color the column beside the menu gets in the picture; 0 leaves the column alone. */
    val column: Float,
    val darkGrain: LookGrain? = null,
    val lightGrain: LookGrain? = null,
    pieces: List<LookPicture> = emptyList(),
) {
    /** What is in the assets: this picture, or the ones it is put together from. Those do not touch each other. */
    val pieces: List<LookPicture> = pieces.ifEmpty { listOf(this) }

    /** Lies behind the menu and is as wide as that, also when the interface is larger or smaller. */
    val fillsMenu get() = left == 0 && width == LOOK_MENU

    companion object {
        /** The whole screen, with [pieces] at their own places and bare page between them. */
        fun of(vararg pieces: LookPicture) = LookPicture(
            dark = pieces.joinToString("+") { it.dark }, light = pieces.joinToString("+") { it.light },
            left = 0, top = 0, width = 1920, height = 1080, column = 0f, pieces = pieces.toList(),
        )
    }
}

/** The kinds of screen a pattern has a picture for. */
enum class LookScreen {
    PROFILES, HOME, LIVE,

    /** Every other page with a list or a grid: the guide, films, series, search, sports, the library. */
    LISTS,

    /** The programmes of one channel: a list over the whole width, in a page over the whole app, so without the menu. */
    PROGRAMMES,

    DETAILS, SETTINGS,

    /** The control panel of the player, never the video itself. */
    PLAYER;

    /**
     * Details and programmes are a page over the whole app and the panel lies over a video: they have the still picture,
     * and what moves under such a page rests.
     */
    val canMove: Boolean get() = this != DETAILS && this != PROGRAMMES && this != PLAYER

    /** The page of a film can be an example in the main window. Its picture comes from that of the last one, and then stays. */
    internal val canGlide: Boolean get() = canMove || this == DETAILS
}

/**
 * Where a pattern draws which picture. [column]: the column beside the menu lies in it and has no fill of its own.
 * [lower]: so many pixels lower than its own place, for text that would lie on it; its foot is then off the screen.
 */
internal class LookSpot(val picture: LookPicture, val column: Boolean = false, val lower: Int = 0) {
    val top get() = picture.top + lower
}

private val SILK_STAGE = LookSpot(LookRecipes.silkStage, column = true)
private val SILK_SHOW = LookSpot(LookRecipes.silkShow, column = true)
private val SILK_QUIET = LookSpot(LookRecipes.silkQuiet)
private val SILK_PROGRAMMES = LookSpot(LookRecipes.silkQuiet, lower = 90)
private val GLOW_HERO = LookSpot(LookRecipes.grainHero)
private val GLOW_DETAILS = LookSpot(LookRecipes.grainHero, column = true, lower = 270)
private val GLOW_START = LookSpot(LookRecipes.grainStart, column = true)
private val GLOW_LOW = LookSpot(LookRecipes.grainLow)
private val GLOW_PLAYER = LookSpot(LookRecipes.grainLow, lower = 84)
private val GLOW_PROGRAMMES = LookSpot(LookRecipes.grainLow, lower = 120)
private val RIBBED_WIDE = LookSpot(LookRecipes.ribbedWide, column = true)
/** The ribs in the menu and those in the corner at the bottom. The column between them keeps its panel. */
internal val RIBBED_BOTH = LookPicture.of(LookRecipes.ribbedStrip, LookRecipes.ribbedFoot)
private val RIBBED_PAGE = LookSpot(RIBBED_BOTH)
private val RIBBED_FOOT = LookSpot(LookRecipes.ribbedFoot)
private val SILK_OPEN = LookSpot(LookRecipes.silkOpen)
private val GLOW_OPEN = LookSpot(LookRecipes.grainOpen)
private val RIBBED_OPEN = LookSpot(LookRecipes.ribbedWide)
private val FLOW_HOME = LookSpot(LookPicture("flow-home", "flow-home", 0, 0, 1920, 1080, column = 0f))
private val FLOW_OPEN = LookSpot(LookPicture("flow-home", "flow-home", 0, 0, 1920, 1080, column = 0f))
private val FLOW_LIVE = LookSpot(LookPicture("flow-live", "flow-live", 0, 0, 1920, 1080, column = 0f))
private val FLOW_LIST = LookSpot(LookPicture("flow-list", "flow-list", 0, 0, 1920, 1080, column = 0f))
private val FLOW_FILM = LookSpot(LookPicture("flow-film", "flow-film", 0, 0, 1920, 1080, column = 0f))
private val FLOW_PROFILES = LookSpot(LookPicture("flow-profiles", "flow-profiles", 0, 0, 1920, 1080, column = 0f))
private val FLOW_PLAYER = LookSpot(LookPicture("flow-player", "flow-player", 0, 0, 1920, 1080, column = 0f))

internal fun LookPattern.spotOn(screen: LookScreen): LookSpot? = when (this) {
    LookPattern.NONE -> null
    LookPattern.SILK -> when (screen) {
        LookScreen.PROFILES, LookScreen.DETAILS -> SILK_SHOW
        LookScreen.HOME -> SILK_STAGE
        LookScreen.PROGRAMMES -> SILK_PROGRAMMES
        else -> SILK_QUIET
    }
    LookPattern.GLOW -> when (screen) {
        LookScreen.PROFILES -> GLOW_HERO
        LookScreen.DETAILS -> GLOW_DETAILS
        LookScreen.HOME -> GLOW_START
        LookScreen.PROGRAMMES -> GLOW_PROGRAMMES
        LookScreen.PLAYER -> GLOW_PLAYER
        else -> GLOW_LOW
    }
    LookPattern.RIBBED -> when (screen) {
        LookScreen.PROFILES, LookScreen.DETAILS -> RIBBED_WIDE
        LookScreen.PLAYER -> RIBBED_FOOT
        // There is no menu, and the list goes on where the corner would be.
        LookScreen.PROGRAMMES -> null
        else -> RIBBED_PAGE
    }
    LookPattern.FLOW -> when (screen) {
        LookScreen.HOME -> FLOW_HOME
        LookScreen.LIVE -> FLOW_LIVE
        LookScreen.DETAILS -> FLOW_FILM
        LookScreen.PROFILES -> FLOW_PROFILES
        LookScreen.PLAYER -> FLOW_PLAYER
        else -> FLOW_LIST
    }
    LookPattern.RINGS -> RingsScenes.spotOn(screen)
}

/** Large, over the whole screen: the light of the introduction has it for a moment, and no screen has it. */
internal val LookPattern.openSpot: LookSpot?
    get() = when (this) {
        LookPattern.NONE -> null
        LookPattern.SILK -> SILK_OPEN
        LookPattern.GLOW -> GLOW_OPEN
        LookPattern.RIBBED -> RIBBED_OPEN
        LookPattern.FLOW -> FLOW_OPEN
        LookPattern.RINGS -> null
    }

/** True when the column of this screen is in the picture: it then draws no panel color of its own. */
fun LookPattern.coversColumn(screen: LookScreen): Boolean = spotOn(screen)?.column == true

internal fun LookPattern.list(isLight: Boolean): LookList = when (this) {
    LookPattern.NONE, LookPattern.SILK, LookPattern.FLOW -> if (isLight) LookRecipes.silkLight else LookRecipes.silkDark
    LookPattern.GLOW, LookPattern.RINGS -> if (isLight) LookRecipes.grainLight else LookRecipes.grainDark
    LookPattern.RIBBED -> if (isLight) LookRecipes.ribbedLight else LookRecipes.ribbedDark
}
