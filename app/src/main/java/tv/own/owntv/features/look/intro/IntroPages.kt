package tv.own.owntv.features.look.intro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import tv.own.owntv.features.look.ExampleLayers
import tv.own.owntv.features.look.FilmPart
import tv.own.owntv.features.look.LookExample
import tv.own.owntv.features.look.LookExampleArt
import tv.own.owntv.features.look.LookExampleScreen
import tv.own.owntv.ui.look.LookLightPanels
import tv.own.owntv.ui.stage.LocalBrandHidden
import tv.own.owntv.ui.stage.LocalHintLineHidden
import tv.own.owntv.ui.theme.mpx
import kotlin.math.max

/**
 * True while something lies over the pages of the app that has the focus. A page that takes the focus when it opens waits
 * for this to become false, and then takes it at once.
 */
val LocalFocusHeld = compositionLocalOf { false }

/** The place on a page of the app where the outline of the introduction goes to, and the focus after it. */
internal class IntroGoals {
    /** All of the window; places are measured on this. */
    var root: LayoutCoordinates? = null
    val focus = FocusRequester()
    private var item: LayoutCoordinates? = null
    private var corner = 0f

    fun modifier(corner: Float): Modifier = Modifier.focusRequester(focus).onPlaced {
        item = it
        this.corner = corner
    }

    /** Null while it is not on the screen. [part] is what moves the page: this is where it comes to rest. */
    fun box(part: IntroPart, pixel: Float, isRtl: Boolean): IntroBox? = item?.let { boxOf(root, it, corner, part, pixel, isRtl) }
}

internal val LocalIntroGoals = staticCompositionLocalOf<IntroGoals?> { null }

/** On the item of a page the introduction can end on. Its corners have this [corner]. */
@Composable
internal fun Modifier.introGoal(corner: Dp): Modifier {
    val goals = LocalIntroGoals.current ?: return this
    val pixel = with(LocalDensity.current) { 1.mpx.toPx() }
    val corners = with(LocalDensity.current) { corner.toPx() } / pixel
    return then(remember(goals, corners) { goals.modifier(corners) })
}

private fun boxOf(root: LayoutCoordinates?, item: LayoutCoordinates, corner: Float, part: IntroPart, pixel: Float, isRtl: Boolean): IntroBox? {
    if (root == null || !root.isAttached || !item.isAttached) return null
    val box = root.localBoundingBoxOf(item, clipBounds = false)
    val start = if (isRtl) root.size.width - box.right else box.left
    return IntroBox(start / pixel - part.x.value, box.top / pixel - part.y.value, box.width / pixel, box.height / pixel, corner)
}

/** Lets the parts of an example come and go as the introduction moves them. */
private class IntroLayers(private val intro: Introduction, private val page: IntroPage, goals: IntroGoals, pixel: Float, private val isRtl: Boolean) : ExampleLayers() {
    private val parts = intro.stage.pages.getValue(page)
    override val hasMenu get() = false
    override val hasFavorites get() = page != IntroPage.HOME_PLAIN
    override val isFirstOn get() = intro.isItemOn && intro.page == page
    override val column = parts.column?.let { Modifier.moves(it, isRtl) } ?: Modifier
    private val rows = parts.rows.map { Modifier.moves(it, isRtl) }
    private val film = intro.stage.film.map { Modifier.moves(it, isRtl) }

    override val first: Modifier = if (parts.column == null) Modifier else Modifier.onPlaced { item ->
        intro.goals[page] = { boxOf(goals.root, item, intro.cornerOf(page), parts.rows[1], pixel, isRtl) }
    }

    override fun row(place: Int) = rows.getOrElse(place) { Modifier }
    override fun film(part: FilmPart) = film[part.ordinal]}

private val IntroPage.example: LookExample?
    get() = when (this) {
        IntroPage.FILM -> LookExample.DETAILS
        IntroPage.HOME, IntroPage.HOME_PLAIN -> LookExample.HOME
        IntroPage.LIVE -> LookExample.LIVE
        IntroPage.PROFILES -> LookExample.PROFILES
        else -> null
    }

/** The examples that have to be there now: the one on the screen, and the next one while nobody sees it yet. */
@Composable
internal fun IntroExamples(show: IntroShow, art: LookExampleArt, goals: IntroGoals) = LookLightPanels(show.light) {
    val intro = show.intro
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pixel = with(LocalDensity.current) { 1.mpx.toPx() }
    // Always in this order, so one that stays is not made again when another comes or goes.
    IntroPage.entries.forEach { page ->
        val example = page.example ?: return@forEach
        if (page in intro.examples) key(page) {
            val layers = remember(intro, page, goals, pixel, isRtl) { IntroLayers(intro, page, goals, pixel, isRtl) }
            val all = intro.stage.pages.getValue(page).all
            LookExampleScreen(example, if (all == null) Modifier else Modifier.moves(all, isRtl), art = art, layers = layers)
        }
    }
}

/**
 * The pages of the app, with [intro] over them or without. They are not there before the introduction wants them, and
 * they come in as one layer; without an introduction this adds nothing.
 */
@Composable
internal fun IntroApp(show: IntroShow?, content: @Composable BoxScope.() -> Unit) {
    val intro = show?.intro
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val over = intro?.takeIf { it.hasKeys }
    val layer = if (over == null) Modifier else Modifier.graphicsLayer {
        val real = over.realPage?.let { over.stage.pages.getValue(it).rows[0] }
        alpha = max(over.stage.app.value, real?.alpha?.value ?: 0f)
        if (alpha == 0f) return@graphicsLayer
        val pixel = 1.mpx.toPx()
        translationX = (real?.x?.value ?: 0f) * pixel * if (isRtl) -1f else 1f
        translationY = (real?.y?.value ?: 0f) * pixel
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.clearAndSetSemantics {}
    Box(Modifier.fillMaxSize().then(layer)) {
        if (intro == null || intro.isAppWanted) {
            CompositionLocalProvider(
                LocalFocusHeld provides (intro != null && !intro.hasLetGo),
                LocalHintLineHidden provides (intro != null && intro.isTelling),
                // The icon of the introduction goes to that place, and there cannot be two.
                LocalBrandHidden provides (over?.realPage == IntroPage.REAL_SETUP),
            ) {
                // The light lies behind these pages until the introduction has gone, and then it goes on as their own.
                // Only a channel over the whole screen has nothing behind it.
                LookLightPanels(show?.light?.takeIf { intro?.endsInPlayer == false }) { content() }
            }
        }
    }
}
