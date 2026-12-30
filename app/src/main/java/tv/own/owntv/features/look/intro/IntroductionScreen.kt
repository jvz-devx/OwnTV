package tv.own.owntv.features.look.intro

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import tv.own.owntv.R
import tv.own.owntv.features.look.ExampleMenu
import tv.own.owntv.features.look.ExamplePerson
import tv.own.owntv.features.look.LookExample
import tv.own.owntv.features.look.LookKey
import tv.own.owntv.features.look.LookOnTrial
import tv.own.owntv.features.look.LookTrial
import tv.own.owntv.features.look.rememberLookExampleArt
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.features.shell.components.RailBottom
import tv.own.owntv.features.shell.components.RailTop
import tv.own.owntv.features.shell.components.railItemHeight
import tv.own.owntv.features.shell.components.railSections
import tv.own.owntv.ui.components.formatCount
import tv.own.owntv.ui.look.LookLight
import tv.own.owntv.ui.look.LookLightState
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookPreferences
import tv.own.owntv.ui.look.isSmallDevice
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.pageMotionMs
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageText

/** The launch image of Android, for as long as it is on the screen. The activity knows about it; the opening waits for it. */
@Stable
internal class IntroLaunch {
    /** Null while it is there; then whether the opening can go on from its last picture. */
    var left by mutableStateOf<Boolean?>(null)
}

/** Everything the introduction needs from this screen, made when it opens. */
@Stable
internal class IntroShow(
    val intro: Introduction, val clock: IntroRunner,
    /** Null once the page of the app has taken over what lies behind it. */
    val light: LookLight?,
    val texts: IntroTexts, val fit: IntroFit, val sections: List<MainSection>,
)

/** Runs the clock of an introduction on the pictures of the screen, and lets it stand while nothing moves. */
internal class IntroRunner(private val intro: Introduction) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var quietSince = 0L

    fun press(key: LookKey, isHeld: Boolean) {
        catchUp()
        intro.press(key, isHeld)
        wake.trySend(Unit)
    }

    /** Something else set the clock going. */
    fun wake() {
        catchUp()
        wake.trySend(Unit)
    }

    /** No picture was made since then, but time went on. */
    private fun catchUp() {
        if (quietSince == 0L) return
        val now = System.nanoTime()
        intro.clock.wait((now - quietSince) / NANOS)
        quietSince = now
    }

    suspend fun run() {
        var last = 0L
        while (!intro.isGone) {
            if (intro.clock.isBusy) {
                withFrameNanos { frame ->
                    intro.clock.advance(if (last == 0L) FIRST_MS else (frame - last) / NANOS)
                    last = frame
                }
                continue
            }
            last = 0L
            quietSince = System.nanoTime()
            val quiet = intro.clock.quietFor
            if (quiet == null) wake.receive() else withTimeoutOrNull(quiet.toLong().coerceAtLeast(1L)) { wake.receive() }
            catchUp()
            quietSince = 0L
        }
    }

    private companion object {
        const val NANOS = 1_000_000.0
        const val FIRST_MS = 16.0
    }
}

/** Makes the introduction when [gate] has opened, and keeps it until everything of it is gone. */
@Composable
internal fun rememberIntroduction(gate: IntroGate, goals: IntroGoals, end: IntroEnd, visibleSections: Set<MainSection>): IntroShow? {
    val situation = gate.situation ?: return null
    return key(gate.turn) {
        val preferences = koinInject<LookPreferences>()
        val context = LocalContext.current
        val lastEnd = rememberUpdatedState(end)
        val texts = introTexts(situation)
        // At a first installation there is no menu of somebody yet, so it has everything.
        val sections = remember(visibleSections) { railSections(if (situation == IntroSituation.FIRST) MainSection.allBrowse else visibleSections) }
        lateinit var fit: IntroFit
        OnIntroStrip { fit = rememberIntroFit(texts) }
        val places = introPlaces(fit, sections.size + 1)
        val isLight = LocalStagePalette.current.isLight
        val pace = pageMotionMs(PACE) / PACE.toFloat()
        val behind = remember { ScreenLight() }
        val intro = remember {
            Introduction(
                situation, LookTrial({ preferences.choice.value }, preferences::set), places, behind, isLight,
                IntroOptions(pace, isSpoken = isReadAloud(context), hasTour = !isSmallDevice(context)),
                end = { lastEnd.value }, onSeen = { preferences.introductionSeen = LOOK_INTRODUCTION },
            ).also { intro -> gate.takeSaved()?.let(intro::beginStill) }
        }
        // A channel lets show what lies behind the window, so the light goes while everything is black.
        val light = if (intro.hasKeys && !intro.isCovered) rememberIntroLight(intro, behind) else null
        gate.open = intro
        LaunchedEffect(places) { intro.layOut(places) }
        val clock = remember { IntroRunner(intro) }
        gate.clock = clock
        IntroShow(intro, clock, light, texts, fit, sections)
    }
}

private fun isReadAloud(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true

@Composable
private fun introPlaces(fit: IntroFit, menuItems: Int): IntroPlaces {
    val density = LocalDensity.current
    val pixel = with(density) { 1.mpx.toPx() }
    val metrics = LocalResources.current.displayMetrics
    val window = LocalWindowInfo.current.containerSize
    val width = (window.width.takeIf { it > 0 } ?: metrics.widthPixels) / pixel
    val height = (window.height.takeIf { it > 0 } ?: metrics.heightPixels) / pixel
    return remember(fit, menuItems, width, height, pixel) {
        val item = with(density) { railItemHeight(height.mpx, menuItems).toPx() } / pixel
        val top = with(density) { RailTop.toPx() } / pixel
        val bottom = with(density) { RailBottom.toPx() } / pixel
        IntroPlaces(
            fit.values, fit.keys, width, height,
            // As large as Android draws it, whatever the UI zoom is.
            launchIcon = LAUNCH_ICON_DP * metrics.density / pixel,
            // The profile stands at the bottom.
            menu = List(menuItems) { if (it == menuItems - 1) height - bottom - item else top + it * item },
            menuItem = item,
        )
    }
}

/**
 * The introduction over the pages of the app: the examples, the menu, the strip with the question, the icon and the
 * outline of the focus. [launch] tells when the launch image of Android is gone, and [onReady] is called when that may go:
 * when what comes after it can begin at once.
 */
@Composable
internal fun IntroductionScreen(show: IntroShow, goals: IntroGoals, launch: IntroLaunch, person: ExamplePerson, onReady: () -> Unit) {
    val intro = show.intro
    val light by rememberUpdatedState(show.light)
    val art = rememberLookExampleArt()
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var isReady by remember { mutableStateOf(false) }
    // The row in Settings that opened it keeps the focus until something moves.
    var takesFocus by remember { mutableStateOf(intro.situation != IntroSituation.SETTINGS) }
    // It says so itself when it takes too long.
    suspend fun awaitLight(): LookLightState? = snapshotFlow { light?.state }.first { it != LookLightState.COMING }
    LaunchedEffect(intro) {
        withTimeoutOrNull(DRAWINGS_MS) { art.prepare(LookExample.DETAILS, density) }
        awaitLight()
        onReady()
        isReady = true
        art.prepare(LookExample.DETAILS, density)
        art.prepare(LookExample.HOME, density)
        art.prepare(LookExample.LIVE, density)
    }
    LaunchedEffect(intro) {
        val pixel = with(density) { 1.mpx.toPx() }
        for (page in IntroPage.entries) if (page.isReal) {
            intro.goals[page] = { if (page == intro.realPage) goals.box(intro.stage.pages.getValue(page).rows[0], pixel, isRtl) else null }
        }
        // The clock runs on its own, so a wait here does not hold it up.
        if (intro.situation != IntroSituation.SETTINGS && !intro.isStill) {
            snapshotFlow { isReady }.first { it }
            val hadImage = withTimeoutOrNull(LAUNCH_MS) { snapshotFlow { launch.left }.first { it != null } } == true
            // Until then the icon stands where the launch image had it.
            val isLate = awaitLight() == LookLightState.STILL
            intro.begin(IntroStart(hasLaunchImage = hadImage, hasName = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S, isLate = isLate))
        } else {
            withTimeoutOrNull(LIGHT_MS) { awaitLight() }
            takesFocus = true
            intro.begin()
        }
        show.clock.wake()
    }
    LaunchedEffect(intro) { show.clock.run() }
    LaunchedEffect(intro.next, light) { if (intro.next.isNotEmpty()) light?.prepare(intro.next) }
    LaunchedEffect(intro) {
        snapshotFlow { takesFocus }.first { it }
        repeat(FOCUS_FRAMES) {
            withFrameNanos { }
            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }

    LookOnTrial(intro.trial.look) {
        Box(Modifier.fillMaxSize()) {
            if (intro.hasKeys) {
                BackHandler { show.clock.press(LookKey.BACK, isHeld = false) }
                val fill = LocalStagePalette.current.focusFill
                if (!intro.isCovered) {
                    Box(Modifier.fillMaxSize().drawBehind { introBox(fill, intro.goal(intro.page), intro.stage.landing.value) })
                    IntroExamples(show, art, goals)
                    ExampleMenu(
                        intro.stage.open, Modifier.clearAndSetSemantics {}, show.sections, person, icon = Modifier.moves(intro.stage.menuIcon, isRtl),
                    ) { Modifier.moves(intro.stage.menu[it], isRtl) }
                    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                        OnIntroStrip { IntroStripView(intro, show.texts, show.fit) }
                        IntroName(intro)
                        IntroIcon(intro)
                    }
                }
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        val stage = intro.stage
                        val alpha = stage.outlineAlpha.value
                        if (alpha > 0f) introBox(fill, intro.outlineFrom().towards(intro.outlineTo(), stage.outlineWay.value), alpha, line = 5f)
                        val black = stage.black.value
                        if (black > 0f) drawRect(Color.Black, alpha = black)
                    },
                )
                Asked(intro, show, focus)
            }
            if (intro.isTelling) Told(intro, isRtl)
        }
    }
}

/** For the focus and for a screen reader the introduction is one item: the question, with its value. */
@Composable
private fun Asked(intro: Introduction, show: IntroShow, focus: FocusRequester) {
    val texts = show.texts
    val isColor = intro.mode == Introduction.Mode.COLOR
    val isAsking = isColor || intro.mode == Introduction.Mode.PATTERN
    val names = if (isColor) texts.colors else texts.patterns
    val place = if (isColor) intro.hue.place else intro.pattern.ordinal
    val value = stringResource(R.string.settings_look_place, names[place], formatCount(place + 1), formatCount(names.size))
    val answer = if (isColor) texts.keysOfColor.last().text else if (intro.pattern == LookPattern.NONE) texts.keysOfNone.last().text else texts.keys.last().text
    val toPattern = texts.keysOfColor[1].text
    fun press(key: LookKey) = true.also { show.clock.press(key, isHeld = false) }
    Box(
        Modifier.fillMaxSize().focusRequester(focus).semantics {
            if (!isAsking) return@semantics
            contentDescription = if (isColor) texts.askColor else texts.ask
            stateDescription = if (isColor) value else listOf(value, texts.about[place]).joinToString(". ")
            liveRegion = LiveRegionMode.Polite
            onClick(answer) { press(LookKey.OK) }
            dismiss(texts.back.text) { press(LookKey.BACK) }
            if (isColor) customActions = listOf(CustomAccessibilityAction(toPattern) { press(LookKey.UP) })
        }.focusable(),
    )
}

/** After skipping: where to find it later, in the place of the line with the keys of the page. */
@Composable
private fun Told(intro: Introduction, isRtl: Boolean) {
    val isAlone = intro.realPage == IntroPage.REAL_PROFILES
    Box(Modifier.fillMaxSize().padding(start = if (isAlone) StageFrame.End else StageFrame.Nav + StageFrame.Main, end = StageFrame.End, bottom = StageFrame.HintBottom)) {
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().moves(intro.stage.told, isRtl).heightIn(min = StageFrame.HintHeight),
            contentAlignment = if (isAlone) Alignment.Center else Alignment.CenterStart,
        ) {
            // There is room for one line under the page. With a large zoom it is smaller, which is as large as it is without.
            BasicText(
                introWhere(R.string.look_intro_skipped),
                style = stageText(26, 500).copy(color = StageColors.Body, textAlign = if (isAlone) TextAlign.Center else TextAlign.Start),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 15.mpxSp, maxFontSize = 26.mpxSp, stepSize = 0.5.mpxSp),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

private const val PACE = 1000
private const val FOCUS_FRAMES = 10

/** The launch image stays at most so long for the drawings of the film page. */
private const val DRAWINGS_MS = 300L

/** From Settings the picture is there already, so it can also begin without the light. */
private const val LIGHT_MS = 700L

/** When nobody says within this time that the launch image is gone, there was none. */
private const val LAUNCH_MS = 1500L
