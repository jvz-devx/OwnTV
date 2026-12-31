package tv.own.owntv.features.look.intro

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.features.look.LookOption
import tv.own.owntv.features.look.valueRes
import tv.own.owntv.features.shell.MainSection
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.color
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.mpxSp
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/** A key and what it does. */
@Immutable
internal class IntroKeyHint(val key: String, val text: String)

/** All the text of the strip, in the language of now. */
@Immutable
internal class IntroTexts(
    val ask: String,
    val askColor: String,
    val later: String?,
    val patterns: List<String>,
    val about: List<String>,
    val colors: List<String>,
    val keys: List<IntroKeyHint>,
    val keysOfNone: List<IntroKeyHint>,
    val keysOfColor: List<IntroKeyHint>,
    val back: IntroKeyHint,
)

/** "Settings, Appearance", with the names those two really have. */
@Composable
internal fun introWhere(text: Int): String =
    stringResource(text, stringResource(MainSection.SETTINGS.labelRes), stringResource(R.string.settings_group_appearance))

@Composable
internal fun introTexts(situation: IntroSituation): IntroTexts {
    val direction = LocalLayoutDirection.current
    val ways = listOf(HorizontalDirection.START, HorizontalDirection.END).map { it.arrow(direction) }
    // The two arrows stand on the cap as they lie on the remote.
    val arrows = (if (direction == LayoutDirection.Rtl) ways.reversed() else ways).joinToString(" ")
    val ok = stringResource(R.string.common_ok)
    val use = IntroKeyHint(ok, stringResource(R.string.look_intro_key_yes))
    val other = IntroKeyHint(arrows, stringResource(R.string.look_intro_key_pattern))
    return IntroTexts(
        ask = stringResource(
            when (situation) {
                IntroSituation.UPDATE -> R.string.look_intro_ask_update
                IntroSituation.FIRST -> R.string.look_intro_ask_first
                IntroSituation.SETTINGS -> R.string.look_intro_ask
            },
        ),
        askColor = stringResource(R.string.look_intro_ask_color),
        later = if (situation == IntroSituation.SETTINGS) null else introWhere(R.string.look_intro_later),
        patterns = LookOption.PATTERN.valueRes.map { stringResource(it) },
        about = LookPattern.entries.map { stringResource(it.introAboutRes) },
        colors = LookOption.HUE.valueRes.map { stringResource(it) },
        keys = listOf(other, IntroKeyHint(ok, stringResource(R.string.look_intro_key_to_color))),
        keysOfNone = listOf(other, use),
        keysOfColor = listOf(
            IntroKeyHint(arrows, stringResource(R.string.look_intro_key_color)), IntroKeyHint(UP, stringResource(R.string.settings_look_row_pattern)), use,
        ),
        back = IntroKeyHint(
            stringResource(R.string.common_back),
            stringResource(if (situation == IntroSituation.SETTINGS) R.string.common_cancel else R.string.look_intro_key_skip),
        ),
    )
}

/** How the text of the strip fits: what does not is left out, and never cut off. */
@Immutable
internal class IntroFit(val valueSize: Int, val aboutFits: List<Boolean>, val laterFits: Boolean, val values: List<Float>, val keys: IntroPlaces.Keys)

/** The strip is opaque, so nothing on it has to stand out from the picture; and its text has one size. */
@Composable
internal fun OnIntroStrip(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLook provides LookChoice(), LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f), content = content)

/** Measures the text once for a language, before anything is on the screen. Call it on [OnIntroStrip]. */
@Composable
internal fun rememberIntroFit(texts: IntroTexts): IntroFit {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val value = stageText(34, 600)
    val note = stageText(26, 500)
    val cap = stageText(24, 600)
    val ask = stageText(40, 700, ASK_SPACING.mpxSp)
    return remember(texts.ask, texts.patterns, texts.back.text, density, value) {
        val pixel = with(density) { 1.mpx.toPx() }
        fun width(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width / pixel
        fun keys(hints: List<IntroKeyHint>) =
            hints.map { maxOf(CAP, width(it.key, cap) + 2 * CAP_EDGE) + CAP_GAP + width(it.text, note) }.sum() + (hints.size - 1) * IntroStrip.HINT_GAP

        fun values(size: Int) = texts.patterns.map { width(it, value.copy(fontSize = size.mpxSp)) + 2 * IntroStrip.VALUE_EDGE }
        fun end(values: List<Float>) = IntroStrip.BESIDE_ICON - IntroStrip.VALUE_EDGE + values.sum()
        val size = if (end(values(34)) <= IntroStrip.TEXT_END) 34 else 30
        val values = values(size)
        IntroFit(
            size,
            aboutFits = texts.about.map { end(values) + IntroStrip.BESIDE + width(it, note) <= IntroStrip.TEXT_END },
            laterFits = texts.later?.let { IntroStrip.TEXT_END - width(it, note) >= IntroStrip.BESIDE_ICON + width(texts.askColor, ask) + LATER_GAP } == true,
            values = values,
            keys = IntroPlaces.Keys(keys(texts.keys), keys(texts.keysOfNone), keys(texts.keysOfColor), keys(listOf(texts.back))),
        )
    }
}

/** Puts [part] on the screen as one layer. */
internal fun Modifier.moves(part: IntroPart, isRtl: Boolean): Modifier = graphicsLayer {
    alpha = part.alpha.value
    // Nothing of it is drawn, so where it is does not matter.
    if (alpha == 0f) return@graphicsLayer
    val pixel = 1.mpx.toPx()
    translationX = part.x.value * pixel * if (isRtl) -1f else 1f
    translationY = part.y.value * pixel
    scaleX = part.scale.value
    scaleY = part.scale.value
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/** A rounded box at a place that counts from the side where a line of text begins. */
internal fun DrawScope.introBox(color: Color, box: IntroBox, alpha: Float, line: Float = 0f) {
    if (alpha <= 0f || box.width <= 0f) return
    val pixel = 1.mpx.toPx()
    val inset = line / 2
    val x = (box.x + inset) * pixel
    val width = (box.width - line) * pixel
    drawRoundRect(
        color, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - x - width else x, (box.y + inset) * pixel),
        Size(width, (box.height - line) * pixel), CornerRadius((box.corner - inset) * pixel), alpha = alpha.coerceAtMost(1f),
        style = if (line > 0f) Stroke(line * pixel) else Fill,
    )
}

/**
 * The strip with the question. Everything on it stands at its place in the design, on a layer that puts the whole of it
 * where it belongs on this screen.
 */
@Composable
internal fun IntroStripView(intro: Introduction, texts: IntroTexts, fit: IntroFit) {
    val stage = intro.stage
    val places = intro.places
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val palette = LocalStagePalette.current
    val raised = StageColors.Raised
    val line = StageColors.LineStrong
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val pixel = 1.mpx.toPx()
            transformOrigin = TransformOrigin(if (isRtl) 1f else 0f, 0f)
            translationX = places.screenX(0f) * pixel * if (isRtl) -1f else 1f
            translationY = places.screenY(0f) * pixel
            scaleX = places.scale
            scaleY = places.scale
            clip = false
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }.drawBehind {
            val open = stage.stripOpen.value
            val box = IntroBox(
                IntroStrip.LEFT, mix(IntroStrip.SEED_TOP, IntroStrip.TOP, open) + stage.stripY.value,
                mix(IntroStrip.SEED, IntroStrip.WIDTH, open), mix(IntroStrip.SEED, IntroStrip.HEIGHT, open), IntroStrip.CORNER,
            )
            introBox(raised, box, stage.stripAlpha.value)
            introBox(line, box, stage.stripAlpha.value, line = 2f)
            introBox(
                palette.focusFill, IntroBox(stage.focusX.value, IntroStrip.VALUES_TOP, stage.focusWidth.value, IntroStrip.VALUES_HEIGHT, 14f), stage.focusAlpha.value,
            )
        },
    ) {
        PatternQuestion(intro, texts, fit, isRtl)
        ColorQuestion(intro, texts, fit, isRtl)
        BackHint(intro, texts.back, isRtl)
    }
}

private fun Modifier.at(x: Float, y: Float) = offset(x.mpx, y.mpx)

/** On a line of its own height, so where a text stands does not depend on its letters. */
@Composable
private fun Line(x: Float, y: Float, height: Float, modifier: Modifier, content: @Composable () -> Unit) =
    Box(Modifier.at(x, y).then(modifier).height(height.mpx).wrapContentSize(Alignment.CenterStart, unbounded = true)) { content() }

@Composable
private fun Words(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) =
    Text(text, style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, modifier = modifier)

@Composable
private fun Ask(text: String, x: Float, modifier: Modifier) =
    Line(x, IntroStrip.ASK_TOP, 54f, modifier) { Words(text, stageText(40, 700, ASK_SPACING.mpxSp), StageColors.Text) }

@Composable
private fun PatternQuestion(intro: Introduction, texts: IntroTexts, fit: IntroFit, isRtl: Boolean) {
    val words = intro.stage.pattern
    val places = intro.places
    Ask(texts.ask, IntroStrip.BESIDE_ICON, Modifier.moves(words.ask, isRtl))
    Box(Modifier.moves(words.values, isRtl)) {
        texts.patterns.forEachIndexed { i, name -> if (i < places.values.size) Value(intro, name, places.pattern(i), fit.valueSize) }
    }
    val last = places.pattern(places.values.size - 1)
    Line(last.x + last.width + IntroStrip.BESIDE, IntroStrip.VALUES_TOP, IntroStrip.VALUES_HEIGHT, Modifier.moves(words.about, isRtl)) {
        val place = intro.pattern.ordinal
        if (fit.aboutFits[place]) Words(texts.about[place], stageText(26, 500), StageColors.Muted)
    }
    Line(IntroStrip.BESIDE_ICON, IntroStrip.HINTS_TOP, IntroStrip.HINTS_HEIGHT, Modifier.moves(words.keys, isRtl)) {
        Hints(if (intro.pattern == LookPattern.NONE) texts.keysOfNone else texts.keys)
    }
}

/** A pattern: written twice, and which of the two is seen depends on whether the focus is under the middle of the word. */
@Composable
private fun Value(intro: Introduction, name: String, box: IntroBox, size: Int) {
    val stage = intro.stage
    val style = stageText(34, 600).copy(fontSize = size.mpxSp)
    val middle = box.x + box.width / 2
    fun isOn() = stage.focusAlpha.value > 0.5f && middle > stage.focusX.value && middle < stage.focusX.value + stage.focusWidth.value
    Box(Modifier.at(box.x, box.y).size(box.width.mpx, box.height.mpx), contentAlignment = Alignment.Center) {
        Words(name, style, StageColors.Muted, Modifier.graphicsLayer { alpha = if (isOn()) 0f else 1f })
        Words(name, style, LocalStagePalette.current.focusInk, Modifier.graphicsLayer { alpha = if (isOn()) 1f else 0f })
    }
}

@Composable
private fun ColorQuestion(intro: Introduction, texts: IntroTexts, fit: IntroFit, isRtl: Boolean) {
    val words = intro.stage.color
    val places = intro.places
    val start = IntroStrip.WITHOUT_ICON
    Ask(texts.askColor, start, Modifier.moves(words.ask, isRtl))
    if (texts.later != null && fit.laterFits) {
        // It ends where the strip does, so it is laid out from there.
        Box(
            Modifier.at(IntroStrip.LEFT, 850f).moves(words.later, isRtl).size((IntroStrip.TEXT_END - IntroStrip.LEFT).mpx, 50.mpx),
            contentAlignment = Alignment.CenterEnd,
        ) { Words(texts.later, stageText(26, 500), StageColors.Body) }
    }
    val isLight = LocalStagePalette.current.isLight
    val accent = stageAccent.accent
    val first = places.color(0)
    val count = LookHue.entries.size + 1
    Box(
        Modifier.at(first.x, first.y).moves(words.values, isRtl).size((first.width * count).mpx, first.height.mpx).drawBehind {
            val place = size.width / count
            for (i in 0 until count) {
                val x = place * (i + 0.5f)
                val color = if (i == 0) accent else LookHue.entries[i - 1].color(isLight)
                drawCircle(color, 18.mpx.toPx(), Offset(if (isRtl) size.width - x else x, size.height / 2))
            }
        },
    )
    Line(first.x + first.width * count + IntroStrip.BESIDE, first.y, first.height, Modifier.moves(words.about, isRtl)) {
        Words(texts.colors[intro.hue.place], stageText(34, 600), StageColors.Text)
    }
    Line(start, IntroStrip.HINTS_TOP, IntroStrip.HINTS_HEIGHT, Modifier.moves(words.keys, isRtl)) { Hints(texts.keysOfColor) }
}

@Composable
private fun Hints(hints: List<IntroKeyHint>) = Row(horizontalArrangement = Arrangement.spacedBy(IntroStrip.HINT_GAP.mpx)) {
    hints.forEach { Hint(it, StageColors.Text, StageColors.Muted, StageColors.LineStrong) }
}

@Composable
private fun Hint(hint: IntroKeyHint, key: Color, text: Color, line: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
        Modifier.defaultMinSize(minWidth = CAP.mpx).height(CAP.mpx).border(2.mpx, line, RoundedCornerShape(StageRadii.Plate)).padding(horizontal = CAP_EDGE.mpx),
        contentAlignment = Alignment.Center,
    ) { Words(hint.key, stageText(24, 600), key) }
    Spacer(Modifier.width(CAP_GAP.mpx))
    Words(hint.text, stageText(26, 500), text)
}

/** The hint for Back: the same one from the opening, where it stands alone, to the end. */
@Composable
private fun BackHint(intro: Introduction, hint: IntroKeyHint, isRtl: Boolean) {
    val stage = intro.stage
    @Composable
    fun hint(key: Color, text: Color, line: Color, share: () -> Float) = Line(
        0f, 0f, IntroStrip.HINTS_HEIGHT,
        Modifier.graphicsLayer {
            alpha = stage.backAlpha.value * share()
            if (alpha == 0f) return@graphicsLayer
            val pixel = 1.mpx.toPx()
            translationX = stage.backX.value * pixel * if (isRtl) -1f else 1f
            translationY = stage.backY.value * pixel
            compositingStrategy = CompositingStrategy.ModulateAlpha
        },
    ) { Hint(hint, key, text, line) }
    hint(StageColors.Text, StageColors.Muted, StageColors.LineStrong) { stage.backLit.value }
    // On the dark ground of the launch image, in both themes.
    if (intro.mode == Introduction.Mode.OPENING) hint(Color(0xFFF1EEE6), Color(0xFFCDD2CC), Color(0xFF5C6865)) { 1f - stage.backLit.value }
}

private const val UP = "▲"
private const val ASK_SPACING = -0.6f
private const val LATER_GAP = 34f
private const val CAP = 42f
private const val CAP_EDGE = 10f
private const val CAP_GAP = 12f

private val LookPattern.introAboutRes: Int
    get() = when (this) {
        LookPattern.NONE -> R.string.look_intro_none_about
        LookPattern.SILK -> R.string.look_intro_silk_about
        LookPattern.GLOW -> R.string.look_intro_glow_about
        LookPattern.RIBBED -> R.string.look_intro_ribbed_about
        LookPattern.FLOW -> R.string.look_intro_flow_about
        LookPattern.RINGS -> R.string.look_intro_rings_about
    }
