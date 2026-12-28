package tv.own.owntv.features.setup

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.features.settings.SettingsBackHandler
import tv.own.owntv.core.theme.UiZoom
import tv.own.owntv.features.live.edgeScrollSpec
import tv.own.owntv.ui.components.BrandMark
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.components.rememberAppliedIcon
import tv.own.owntv.ui.stage.LocalBrandHidden
import tv.own.owntv.ui.stage.StageColumn
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageFrame
import tv.own.owntv.ui.stage.StageKeyHints
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.stageControl
import tv.own.owntv.ui.stage.stageSelectedBar
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** One button of a setup page: its label and what OK on it does. */
internal data class WizardAction(val label: String, val onClick: () -> Unit, val focus: FocusRequester? = null, val enabled: Boolean = true)

/** The steps the column lists, in order: which one a page belongs to. */
internal enum class WizardStep(val label: Int) {
    LANGUAGE(R.string.settings_language),
    DISPLAY(R.string.setup_step_display),
    PROFILE(R.string.settings_group_profile),
    PLAYLIST(R.string.setup_step_playlist),
    READY(R.string.setup_step_ready),
}

/**
 * Every setup page: the frame of the app without its menu. The brand mark stands where the menu is, the
 * column lists the steps, and the main part has a large title, a line of text, the rows and the buttons
 * under them, with [next] first, so Down from the last row lands on it. Title and buttons never scroll, so
 * both are always on screen; the gaps shrink with the screen (see [WizardFit]). Back on the remote calls
 * [back] (or [onBack] where the page has no Back button).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WizardFrame(
    step: WizardStep,
    title: String,
    sub: String?,
    back: WizardAction?,
    next: WizardAction?,
    onBack: (() -> Unit)? = back?.onClick,
    /** What Back does, for the line with the keys. */
    backHint: String = stringResource(R.string.setup_key_previous_step),
    /** More buttons beside Back (the display step's Reset). */
    extraLeft: List<WizardAction> = emptyList(),
    body: @Composable ColumnScope.() -> Unit = {},
) {
    // Inside Settings, where the add form uses this too, Back belongs to the menu while the focus is there.
    if (onBack != null) SettingsBackHandler { onBack() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // The wizard around it paints the page.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // From the pixels at today's density: after a zoom change the scope's own Dp values are still the old ones.
        val density = LocalDensity.current
        val screenHeight = with(density) { constraints.maxHeight.toDp() }
        val screenWidth = with(density) { constraints.maxWidth.toDp() }
        val roomy = WizardFit.roominess(screenHeight / 1.mpx)
        fun gap(short: Int, full: Int) = (short + (full - short) * roomy).mpx
        val withColumn = WizardFit.showsColumn(screenWidth / 1.mpx)
        SetupBrand(Modifier.offset(y = gap(20, 44)))
        if (withColumn) SetupColumn(stringResource(R.string.setup_column_title), WizardStep.entries.map { stringResource(it.label) }, step.ordinal)

        val hasButtons = back != null || next != null || extraLeft.isNotEmpty()
        Column(
            Modifier
                .padding(
                    // The rows' fill starts a little outside the text they line up with.
                    start = StageFrame.Nav + (if (withColumn) StageFrame.Main else StageFrame.Start) - StageFrame.RowInset,
                    end = StageFrame.End, top = gap(20, 44), bottom = gap(64, 104),
                )
                .fillMaxSize()
                // Up and Down move the focus; with nothing to focus that way (a page of text) they scroll.
                .onKeyEvent { e ->
                    val up = e.key == Key.DirectionUp
                    if (scroll.maxValue == 0 || e.type != KeyEventType.KeyDown || (!up && e.key != Key.DirectionDown)) return@onKeyEvent false
                    if (focus.moveFocus(if (up) FocusDirection.Up else FocusDirection.Down)) return@onKeyEvent true
                    if (up && !scroll.canScrollBackward || !up && !scroll.canScrollForward) return@onKeyEvent false
                    scope.launch { scroll.animateScrollBy(scroll.viewportSize * 0.6f * if (up) -1 else 1) }
                    true
                }
                .focusGroup(),
        ) {
            Text(
                title, style = stageText(44, 700, (-0.9).mpxSp), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = StageFrame.RowInset).heightIn(min = StageFrame.HeadHeight),
            )
            CompositionLocalProvider(LocalBringIntoViewSpec provides edgeScrollSpec) {
                Column(Modifier.weight(1f, fill = false).focusGroup().verticalScroll(scroll)) {
                    if (!sub.isNullOrBlank()) {
                        Text(
                            sub, style = stageText(27, 400).copy(lineHeight = 38.mpxSp), color = StageColors.Body,
                            modifier = Modifier.padding(start = StageFrame.RowInset, top = gap(4, 8)).widthIn(max = 1100.mpx),
                        )
                    }
                    Column(
                        Modifier.padding(top = gap(14, 32)).widthIn(max = SetupRowWidth),
                        verticalArrangement = Arrangement.spacedBy(6.mpx),
                        content = body,
                    )
                }
            }
            if (hasButtons) {
                val buttons = (listOfNotNull(next, back) + extraLeft).map { it.copy(focus = it.focus ?: remember(it.label) { FocusRequester() }) }
                Row(
                    Modifier
                        .padding(start = StageFrame.RowInset, top = gap(8, 22))
                        // The rows above are wide, so the button under their middle is often Back. Down means the first one.
                        .focusProperties {
                            onEnter = {
                                if (requestedFocusDirection == FocusDirection.Down) buttons.firstOrNull { it.enabled }?.focus?.let { runCatching { it.requestFocus() } }
                            }
                        }
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(14.mpx),
                ) { buttons.forEach { SetupButton(it) } }
            }
        }
        StageKeyHints(
            listOfNotNull(
                stringResource(R.string.common_ok) to stringResource(R.string.content_key_select),
                if (onBack != null) stringResource(R.string.common_back) to backHint else null,
            ),
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = StageFrame.Nav + if (withColumn) StageFrame.Main else StageFrame.Start, bottom = gap(12, 46)),
        )
    }
}

/** The brand mark in the space the menu has everywhere else. */
@Composable
internal fun SetupBrand(modifier: Modifier = Modifier) {
    Box(modifier.width(StageFrame.Nav), contentAlignment = Alignment.TopCenter) {
        if (!LocalBrandHidden.current) BrandMark(rememberAppliedIcon(), 60.mpx)
    }
}

/** The column of a setup page: the steps done with a check, the open one in the accent, later ones dim. Only to read. */
@Composable
internal fun SetupColumn(title: String, steps: List<String>, current: Int) {
    val a = stageAccent
    StageColumn(title, Modifier.padding(start = StageFrame.Nav)) {
        Column {
            steps.forEachIndexed { i, label ->
                val color = if (i == current) a.accent else if (i > current) StageColors.Dim else StageColors.Text
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.mpx)
                        .then(if (i == current) Modifier.stageSelectedBar(a.accent, 9.mpx) else Modifier)
                        .padding(start = 26.mpx, end = 28.mpx),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(46.mpx)) {
                        if (i < current) OwnTVIcon(OwnTVIcon.CHECK, StageColors.Muted, Modifier.size(30.mpx))
                    }
                    Text(label, style = stageText(28, 600), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A button under the rows of a setup page. */
@Composable
internal fun SetupButton(action: WizardAction) {
    StageSurface(
        onClick = action.onClick,
        radius = StageRadii.Button,
        focusStyle = StageFocus.PRIMARY,
        idle = Modifier.stageControl(StageRadii.Button),
        enabled = action.enabled,
        contentAlignment = Alignment.Center,
        modifier = Modifier.height(62.mpx).then(action.focus?.let { Modifier.focusRequester(it) } ?: Modifier),
    ) {
        Text(
            action.label, style = stageText(28, 600), color = if (action.enabled) StageColors.Text else StageColors.Dim,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 28.mpx),
        )
    }
}

/**
 * How the wizard fits a short screen, a car display above all. Its height is counted in design pixels
 * (1080 on a TV at the default zoom); a large zoom leaves fewer of them.
 */
internal object WizardFit {
    /** Below this height the page would show little more than its buttons, so the zoom stops here. */
    const val MIN_HEIGHT = 640f
    private const val FULL_HEIGHT = 1080f

    /** The density the wizard is drawn at: [density], lowered until [heightPx] holds [MIN_HEIGHT]. */
    fun density(density: Float, heightPx: Int): Float =
        if (heightPx <= 0) density else minOf(density, heightPx / MIN_HEIGHT.mpx.value)

    /** The largest zoom step that still changes the wizard on a screen of [heightPx] at [screenDensity]. */
    fun maxZoom(screenDensity: Float, heightPx: Int): Int {
        val percent = density(Float.MAX_VALUE, heightPx) / screenDensity * 100f + 0.01f // a limit exactly on a step must not round below it
        return UiZoom.clamp((percent / UiZoom.STEP).coerceAtMost(UiZoom.MAX.toFloat()).toInt() * UiZoom.STEP)
    }

    /**
     * Whether the step column fits beside a full row. On a narrow page (a large zoom, a car display) it is
     * left out: the title says where the user is, and the rows need the width more.
     */
    fun showsColumn(width: Float): Boolean = width >= 1400f

    /** 0 on the shortest screen the wizard is drawn for .. 1 from the full TV height on. */
    fun roominess(height: Float): Float = ((height - MIN_HEIGHT) / (FULL_HEIGHT - MIN_HEIGHT)).coerceIn(0f, 1f)
}

/** One thing to choose on a page that only asks which way to go. */
internal class WizardCard(val icon: OwnTVIcon, val title: String, val line: String, val onClick: () -> Unit)

/** The choices as rows; the first takes [firstFocus]. */
@Composable
internal fun WizardCards(cards: List<WizardCard>, firstFocus: FocusRequester? = null) {
    cards.forEachIndexed { i, card ->
        SetupRow(
            card.icon, card.title, card.line, card.onClick,
            modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
        ) { SetupChevron() }
    }
}
