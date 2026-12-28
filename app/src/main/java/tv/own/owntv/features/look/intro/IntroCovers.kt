package tv.own.owntv.features.look.intro

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookScreen

/** Where a pattern lies: over the whole screen, or as on one kind of page. */
internal enum class IntroPlace(val screen: LookScreen) {
    OPEN(LookScreen.DETAILS), DETAILS(LookScreen.DETAILS), HOME(LookScreen.HOME), LISTS(LookScreen.LISTS), PROFILES(LookScreen.PROFILES),
}

/**
 * One look over the whole screen, seen inside a circle with a soft edge around [x], [y] (pixels of the design, [x] from
 * the side where a line of text begins). [radius] is where that edge begins and [soft] how wide it is; [crest] is how
 * much lighter the pattern is in the edge, and [early] how far that runs ahead. [isWhole]: the circle is past every
 * corner. [shares] says how much it lies like each [IntroPlace]; together they are 1.
 *
 * What cannot draw a circle uses [shown] in its place: it goes from 0 to 1 in the same time.
 */
@Stable
internal class IntroCover(
    /** Null for the color of the launch image, which is not that of the page. */
    val look: LookChoice?,
    val isLight: Boolean,
    x: Float,
    y: Float,
    val soft: Float = SOFT,
    val early: Float = EARLY,
    isWhole: Boolean = false,
    /** In the light theme its edge takes a full color, so white does not grow out of black as a round hole. */
    isDawn: Boolean = false,
) {
    var x by mutableStateOf(x)
    var y by mutableStateOf(y)
    var isWhole by mutableStateOf(isWhole)
    var isDawn by mutableStateOf(isDawn)
    val radius = Moving()
    val crest = Moving()
    val shown = Moving(if (isWhole) 1f else 0f)
    val shares: List<Moving> = IntroPlace.entries.map { Moving() }

    /** It goes back into the circle; [shown] was this when that began. */
    var leavesFrom by mutableStateOf<Float?>(null)
    val isLaunch get() = look == null
    val isFlat get() = look?.pattern == LookPattern.NONE
    val isLeaving get() = leavesFrom != null

    companion object {
        const val SOFT = 430f
        const val EARLY = 150f
    }
}

/**
 * What lies behind the introduction, from the lowest to the highest. This is all an [IntroLight] has to draw. The list
 * changes a few times; what is in it moves, so read that only while drawing.
 */
@Stable
internal class IntroCovers {
    val all = mutableStateListOf<IntroCover>()

    /** The place everything is on its way to. */
    var place by mutableStateOf(IntroPlace.DETAILS)
}
