package tv.own.owntv.features.look.intro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import tv.own.owntv.features.look.LookOnTrial
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookLight
import tv.own.owntv.ui.look.LookScreen
import tv.own.owntv.ui.look.lookLight
import tv.own.owntv.ui.look.rememberLookLight
import tv.own.owntv.ui.theme.mpx

/**
 * What lies behind the introduction. It moves by itself: everything here may be asked for while something else is still on
 * its way. Places are pixels of the design, x from the side where a line of text begins.
 */
internal interface IntroLight {
    /** The first look comes out of a place, over the dark of the launch image. */
    fun open(x: Float, y: Float)

    /** The picture goes to its place on another screen, and the panel of the column with it, when that screen has one. */
    fun travel(to: LookScreen, ms: Int, hasPanel: Boolean)

    /** Another look comes out of a place, or with None the one that is there goes back into it. */
    fun show(look: LookChoice, x: Float, y: Float)

    /** Everything arrives within [ms]. */
    fun hurry(ms: Int)
}

/** [LookLight] for the introduction, which is there before the light is: until then nothing has to happen. */
internal class ScreenLight : IntroLight {
    var light: LookLight? = null
    var pixel = 1f
    var width = 1920f
    var isRtl = false

    private fun at(x: Float, y: Float) = Offset(if (isRtl) width - x * pixel else x * pixel, y * pixel)

    override fun open(x: Float, y: Float) = light?.open(at(x, y)) ?: Unit
    override fun travel(to: LookScreen, ms: Int, hasPanel: Boolean) = light?.travel(to, ms, hasPanel = hasPanel) ?: Unit
    override fun show(look: LookChoice, x: Float, y: Float) = light?.show(look, at(x, y)) ?: Unit
    override fun hurry(ms: Int) = light?.hurry(ms) ?: Unit
}

/** The light for [intro], as it stands before that begins. It begins to load at once. */
@Composable
internal fun rememberIntroLight(intro: Introduction, on: ScreenLight): LookLight {
    val isFromSettings = intro.page == IntroPage.REAL_SETTINGS
    val light = rememberLookLight(
        if (isFromSettings) intro.trial.look else intro.look, intro.page.screen, fromLaunch = !isFromSettings && !intro.isStill,
    )
    val pixel = with(LocalDensity.current) { 1.mpx.toPx() }
    val width = LocalWindowInfo.current.containerSize.width
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    on.light = light
    SideEffect {
        on.pixel = pixel
        on.width = width.toFloat()
        on.isRtl = isRtl
    }
    return light
}

/** What lies behind everything. The first thing on the root of the window. */
@Composable
internal fun IntroBehind(show: IntroShow) {
    val light = show.light ?: return
    LookOnTrial(show.intro.trial.look) { Box(Modifier.fillMaxSize().lookLight(light)) }
}
