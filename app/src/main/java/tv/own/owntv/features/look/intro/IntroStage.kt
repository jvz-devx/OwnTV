package tv.own.owntv.features.look.intro

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.features.look.FilmPart
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.ui.look.LookScreen

/** Why the introduction is open. */
enum class IntroSituation { UPDATE, FIRST, SETTINGS }

/** What the app opens on after it. */
enum class IntroEnd {
    /** Home, with and without favorites on it. */
    HOME, HOME_PLAIN, LIVE, PROFILES,

    /** The first page of the setup. */
    SETUP,

    /** The row it was opened from. */
    SETTINGS,

    /** A page there is no example of. */
    OTHER,

    /** A channel over the whole screen. */
    PLAYER,
}

/** The pages behind the strip. Those with [isReal] are drawn by the app itself; the others are examples. */
internal enum class IntroPage(val screen: LookScreen, val menu: MainSection? = null, val isReal: Boolean = false) {
    FILM(LookScreen.DETAILS),
    HOME(LookScreen.HOME, MainSection.HOME),
    HOME_PLAIN(LookScreen.HOME, MainSection.HOME),
    LIVE(LookScreen.LIVE, MainSection.LIVE_TV),
    PROFILES(LookScreen.PROFILES),
    REAL_PROFILES(LookScreen.PROFILES, isReal = true),
    REAL_SETUP(LookScreen.LISTS, isReal = true),
    REAL_SETTINGS(LookScreen.SETTINGS, isReal = true),
}

/** How far to the right each part of the film page is: they come in along the way of the light. */
internal val FilmPart.at: Float get() = when (this) {
    FilmPart.POSTER -> 372f
    FilmPart.TITLE -> 900f
    FilmPart.YEAR, FilmPart.GENRE -> 700f
    FilmPart.BUTTON_1 -> 790f
    FilmPart.BUTTON_2 -> 1120f
    FilmPart.BUTTON_3 -> 1480f
    FilmPart.PLOT -> 1200f
    FilmPart.CAST -> 760f
    else -> 718f + (ordinal - FilmPart.CAST_1.ordinal) * 178f
}

/** The parts of a page in the order they come in. */
internal class IntroPageParts(val rows: List<IntroPart>, val column: IntroPart? = null, val all: IntroPart? = null) {
    val every = rows + listOfNotNull(column, all)
}

/** The texts of one question. */
internal class IntroWords {
    val ask = IntroPart()

    /** Only with the color: the line about later. */
    val later = IntroPart()
    val values = IntroPart()
    val about = IntroPart()
    val keys = IntroPart()

    /** In the order they come in. */
    val every = listOf(ask, later, values, about, keys)
}

/** Everything of the introduction that is on the screen, and where it is. Only [Introduction] moves it. */
@Stable
internal class IntroStage(menuItems: Int) {
    val film: List<IntroPart> = FilmPart.entries.map { IntroPart() }
    val pages: Map<IntroPage, IntroPageParts> = IntroPage.entries.associateWith { page ->
        fun rows(count: Int) = List(count) { IntroPart() }
        when (page) {
            IntroPage.FILM -> IntroPageParts(emptyList(), all = IntroPart())
            IntroPage.HOME -> IntroPageParts(rows(4), IntroPart())
            IntroPage.HOME_PLAIN -> IntroPageParts(rows(3), IntroPart())
            IntroPage.LIVE -> IntroPageParts(rows(3), IntroPart())
            IntroPage.PROFILES -> IntroPageParts(rows(4))
            else -> IntroPageParts(rows(1))
        }
    }

    /** The names in the menu and the profile under them. The icon at the top is another one: it is in the strip or here. */
    val menu: List<IntroPart> = List(menuItems) { IntroPart() }
    val menuIcon = IntroPart()

    /** The section that is marked in the menu. */
    var open by mutableStateOf(MainSection.HOME)

    val iconX = Moving()
    val iconY = Moving()
    val iconSize = Moving()
    val iconAlpha = Moving()

    /** From the colors of the launch image, 0, to the accent. */
    val iconLit = Moving()

    /** The name under the icon, the hinge line and the shadow of the fold: they are only in the launch image. */
    val launch = Moving()

    val pattern = IntroWords()
    val color = IntroWords()
    val stripAlpha = Moving()
    val stripY = Moving()

    /** From the box around the icon, 0, to the whole strip. */
    val stripOpen = Moving()

    /** The filled focus on the strip. */
    val focusX = Moving()
    val focusWidth = Moving()
    val focusAlpha = Moving()

    val backX = Moving()
    val backY = Moving()
    val backAlpha = Moving()

    /** Its colors: 0 for the dark ground of the launch image, 1 for those of the theme. */
    val backLit = Moving()

    /** The outline of the focus: how far it is from one place to the other, and how visible. */
    val outlineWay = Moving()
    val outlineAlpha = Moving()

    /** The filled focus under the text of the page, where the outline has arrived. */
    val landing = Moving()

    /** The line after skipping. */
    val told = IntroPart()

    /** The page of the app itself, when that takes over from an example. */
    val app = Moving()

    /** Over everything, before a channel that fills the screen. */
    val black = Moving()
}
