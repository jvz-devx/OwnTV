package tv.own.owntv.features.look.intro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import tv.own.owntv.R
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.lookBackdrop
import tv.own.owntv.ui.theme.StageColors

/**
 * Draws what lies behind the introduction. All of that is in [IntroCovers]; who draws it decides nothing.
 *
 * [Behind] is composed as the first thing on the root of the window, before the opening begins and until the page of the
 * app has taken over. Everything in [IntroCovers] that moves is read when it is drawn, once for every picture of the
 * screen, and moves on the clock of the introduction: nothing here needs a clock of its own.
 */
internal interface IntroLight {
    /**
     * The first picture is on the screen: flat, in the color of the launch image. The opening waits for this, but not
     * longer than [Introduction.LIGHT_MS]; then it does without a front.
     */
    val isReady: Boolean

    /** Makes [looks] ready, the first one first. It is only called while nothing moves, and cancelled when something does. */
    suspend fun prepare(looks: List<LookChoice>)

    @Composable
    fun Behind(covers: IntroCovers)
}

/**
 * With the still pictures and the surface as they are: one look at a time and no front. The opening is a fade in the first
 * moments of the light, another look is the fade [lookBackdrop] has, and None fades to the page.
 */
internal class FadingLight : IntroLight {
    override val isReady get() = true

    override suspend fun prepare(looks: List<LookChoice>) = Unit

    @Composable
    override fun Behind(covers: IntroCovers) {
        val look = covers.all.lastOrNull { !it.isLaunch && !it.isFlat }?.look ?: LookChoice()
        val page = StageColors.Page
        val launch = colorResource(R.color.owntv_window_bg)
        Box(
            Modifier.fillMaxSize().lookBackdrop(covers.place.screen, look).drawBehind {
                fun veil(color: Color, alpha: Float) {
                    if (alpha > 0f) drawRect(color, alpha = alpha.coerceAtMost(1f))
                }
                if (look.pattern != LookPattern.NONE) veil(page, covers.leftShare)
                veil(launch, covers.launchShare)
            },
        )
    }
}

/** How much of a pattern that goes is gone. */
internal val IntroCovers.leftShare: Float
    get() = all.lastOrNull { it.leavesFrom != null }?.let { 1f - it.shown.value / it.leavesFrom!! } ?: 0f

/** How much there still is of the color of the launch image, for a light that fades. */
internal val IntroCovers.launchShare: Float
    get() {
        if (all.none { it.isLaunch }) return 0f
        val isLight = all.last().isLight
        // In the light theme it was evening first. A fade goes to the day at once.
        return all.fold(1f) { left, cover -> if (cover.isLaunch || cover.isLight != isLight) left else left * (1f - cover.shown.value) }
    }

/** How much there is of the flat page: its column has the color of a panel, and no pattern has one there. */
internal val IntroCovers.flatShare: Float
    get() = all.fold(0f) { share, cover ->
        when {
            cover.isLaunch -> share
            cover.isFlat -> mix(share, 1f, cover.shown.value)
            else -> share * (1f - cover.shown.value)
        }
    }
