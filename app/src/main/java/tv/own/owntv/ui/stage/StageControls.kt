package tv.own.owntv.ui.stage

import tv.own.owntv.ui.components.EndTypingWithKeyboard
import tv.own.owntv.ui.components.rememberTypedText
import tv.own.owntv.ui.components.holdFocus
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.Text
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.features.search.rememberVoiceInput
import tv.own.owntv.ui.components.LocalTvImeMetrics
import tv.own.owntv.ui.components.LocalTvImeWatcher
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StagePalette
import androidx.compose.foundation.border
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/**
 * A quiet field with the search glyph and a dim placeholder. The field takes D-pad focus like a button, OK
 * opens the keyboard, Back returns to the field. Focused it is filled like everything else; while typing it
 * keeps its own colours with a ring in the focus colour, so the text and the cursor stay readable.
 *
 * Where the device can listen, a microphone stands after the field: the arrow towards the end reaches it,
 * the arrow back returns to the field, and what is heard becomes the query as if it had been typed. It is
 * left out where it would squeeze the field ([MIN_VOICE_ROW]). [modifier] sizes and places the two
 * together; [fieldModifier] is for the field alone: its focus requester, its keys, its own width.
 */
@Composable
fun StageSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    height: Dp = 54.mpx,
    radius: Dp = StageRadii.Tool,
    horizontalPadding: Dp = 18.mpx,
    /** Open the keyboard as soon as the field appears (Settings search reached from a full page). */
    autoEdit: Boolean = false,
    /** Set = OK calls this instead of editing here (a full page's search hands over to Settings search). */
    onActivate: (() -> Unit)? = null,
    /** Typing started (true) or ended (false) — so a host can leave ◀/▶ to the text cursor meanwhile. */
    onEditingChange: (Boolean) -> Unit = {},
    /** The arrow towards the end pressed on the last of the two (the microphone, or the field without one). */
    onEnd: (() -> Unit)? = null,
) {
    var pillFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var textFocused by remember { mutableStateOf(false) }
    // After the page's own focus restore has run, so it cannot take the field straight back.
    if (autoEdit) LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); editing = true }
    val pillFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val bringIntoView = remember { BringIntoViewRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeWatcher = LocalTvImeWatcher.current
    val focus = stageAccent.focus
    // A field that hands over to another search would lose what was said.
    val voice = if (onActivate == null) rememberVoiceInput(onQueryChange) else null
    var roomForMic by remember { mutableStateOf(true) }
    val mic = voice?.takeIf { roomForMic }
    val micFocus = remember { FocusRequester() }
    var micPressed by remember { mutableStateOf(false) }
    // The last way of listening failed: the microphone goes, and its focus returns to the field.
    if (voice == null && micPressed) LaunchedEffect(Unit) { micPressed = false; runCatching { pillFocus.requestFocus() } }
    val layoutDirection = LocalLayoutDirection.current
    LaunchedEffect(editing) {
        onEditingChange(editing)
        if (editing) {
            imeWatcher?.onImeRequested()
            // Without the focus no keyboard comes and what is typed goes nowhere, so it does not stay open for typing.
            if (!holdFocus({ textFocused }) { fieldFocus.requestFocus() }) { editing = false; return@LaunchedEffect }
            keyboard?.show()
            kotlinx.coroutines.delay(120)
            runCatching { bringIntoView.bringIntoView() }
        } else {
            imeWatcher?.onImeDismissed()
        }
    }
    if (editing) {
        val imeMetrics = LocalTvImeMetrics.current
        LaunchedEffect(imeMetrics.keyboardTopPx, imeMetrics.visible) {
            if (imeMetrics.visible) {
                kotlinx.coroutines.delay(32)
                runCatching { bringIntoView.bringIntoView() }
            }
        }
    }
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    fun stop(then: FocusDirection? = null) {
        if (!editing) return
        editing = false
        keyboard?.hide()
        runCatching { pillFocus.requestFocus() }
        if (then != null) scope.launch {
            withFrameNanos { }
            focusManager.moveFocus(then)
        }
    }
    EndTypingWithKeyboard(editing) { stop() }
    val minVoiceRow = with(LocalDensity.current) { MIN_VOICE_ROW.mpx.roundToPx() }
    Row(
        modifier.onSizeChanged { roomForMic = it.width >= minVoiceRow },
        horizontalArrangement = Arrangement.spacedBy(10.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .weight(1f, fill = false)
                .then(fieldModifier)
                .onPreviewKeyEvent { e ->
                    if (editing || e.type != KeyEventType.KeyDown || e.key.horizontalDirection(layoutDirection) != HorizontalDirection.END) false
                    else if (mic != null) { runCatching { micFocus.requestFocus() }; true }
                    else if (onEnd != null) { onEnd(); true }
                    else false
                }
                .height(height)
                .background(if (pillFocused && !editing) focus else StageColors.Raised, RoundedCornerShape(radius))
                .then(if (editing) Modifier.drawBehind { drawInnerRing(focus, 3.mpx.toPx(), radius.toPx()) } else Modifier)
                .focusRequester(pillFocus)
                .onFocusChanged { pillFocused = it.isFocused }
                .clickable(null, null) { if (onActivate != null) onActivate() else { voice?.stop?.invoke(); editing = true } },
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(12.mpx),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val filled = pillFocused && !editing
                val strong = if (filled) stageAccent.onAccent else StageColors.Text
                val quiet = if (filled) StageColors.FxLine else StageColors.Muted
                OwnTVIcon(OwnTVIcon.SEARCH, quiet, Modifier.size(26.mpx))
                Box(Modifier.weight(1f)) {
                    if (voice?.listening == true) {
                        Text(stringResource(R.string.search_voice_prompt), style = stageText(26, 500), color = if (filled) strong else stageAccent.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        if (query.isEmpty()) {
                            Text(placeholder, style = stageText(26, 500), color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // Empty and not in use it shows nothing, and it is more work than all the rest of the field.
                        if (editing || query.isNotEmpty()) {
                            val typed = rememberTypedText(query, editing, onQueryChange)
                            BasicTextField(
                                value = typed.value,
                                onValueChange = typed.onChange,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewRequester(bringIntoView)
                                    .focusRequester(fieldFocus)
                                    .focusProperties { canFocus = editing }
                                    // The first call says "not focused" of a field that only just appeared: that is not an end.
                                    .onFocusChanged { if (textFocused && !it.isFocused) editing = false; textFocused = it.isFocused }
                                    .onPreviewKeyEvent { e ->
                                        when (e.key) {
                                            Key.Back -> { if (e.type == KeyEventType.KeyUp) stop(); true }
                                            Key.DirectionDown -> { if (e.type == KeyEventType.KeyDown) stop(FocusDirection.Down); true }
                                            Key.DirectionUp -> { if (e.type == KeyEventType.KeyDown) stop(FocusDirection.Up); true }
                                            else -> false
                                        }
                                    },
                                textStyle = stageText(26, 500).copy(color = strong),
                                singleLine = true,
                                cursorBrush = SolidColor(stageAccent.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { stop() }),
                            )
                        }
                    }
                }
            }
        }
        if (mic != null) {
            val label = stringResource(R.string.search_voice)
            StageTool(
                text = null,
                icon = OwnTVIcon.MIC,
                boxed = true,
                onClick = { micPressed = true; mic.press() },
                modifier = Modifier
                    .focusRequester(micFocus)
                    .onFocusChanged { if (it.isFocused) micPressed = false }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key.horizontalDirection(layoutDirection)) {
                            HorizontalDirection.START -> { runCatching { pillFocus.requestFocus() }; true }
                            HorizontalDirection.END -> { onEnd?.invoke(); onEnd != null }
                            null -> false
                        }
                    }
                    .semantics { contentDescription = label },
            )
        }
    }
}

/** The narrowest field and microphone together: 170 for the field, 10 between, 52 for the microphone. */
private const val MIN_VOICE_ROW = 232

/**
 * What the remote's keys do here: an outlined key cap and a muted label. In a narrow column they wrap onto a
 * second line rather than being cut. With [maxLines] the hints that do not fit any more are left out whole.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun StageKeyHints(hints: List<Pair<String, String>>, modifier: Modifier = Modifier, textSize: Int = 24, maxLines: Int = Int.MAX_VALUE) {
    // The band of Glow rises from right under this line.
    val onGlow = LocalLook.current.pattern == LookPattern.GLOW
    val ink = if (onGlow) StageColors.Body else StageColors.Muted
    val cap = if (onGlow) Modifier.background(StageColors.Page, RoundedCornerShape(StageRadii.Plate)) else Modifier
    androidx.compose.foundation.layout.FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(34.mpx),
        verticalArrangement = Arrangement.spacedBy(8.mpx),
        maxLines = maxLines,
    ) {
        hints.forEach { (key, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .defaultMinSize(minWidth = 38.mpx)
                        .height(38.mpx)
                        .then(cap)
                        .border(2.mpx, StageColors.LineStrong, RoundedCornerShape(StageRadii.Plate))
                        .padding(horizontal = 9.mpx),
                    contentAlignment = Alignment.Center,
                ) { Text(key, style = stageText(22, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Box(Modifier.size(12.mpx, 1.mpx))
                Text(label, style = stageText(textSize, 500), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The LIVE badge on a video. */
@Composable
fun StageLiveBadge(text: String) {
    val red = Color(0xFFFF4D4D)
    Row(
        Modifier.background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(StageRadii.Plate)).padding(horizontal = 12.mpx, vertical = 5.mpx),
        horizontalArrangement = Arrangement.spacedBy(9.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(11.mpx).background(red, androidx.compose.foundation.shape.CircleShape))
        Text(text, style = stageText(20, 700), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One stream fact on a video ("FHD", "50 FPS"). */
@Composable
fun StageSpecChip(text: String) {
    Text(
        text,
        style = stageText(20, 600),
        color = Color(0xFFF1EEE6),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(StageRadii.Plate)).padding(horizontal = 10.mpx, vertical = 4.mpx),
    )
}

/**
 * How far a programme or a title is. Large (8 high) it is in the accent, for the one thing the screen is about.
 * [flat] is the thin bar of a list row, in the muted text colour: a list full of accent bars would drown the
 * accent that marks the chosen row.
 */
@Composable
fun StageProgress(fraction: Float, modifier: Modifier = Modifier, flat: Boolean = false) {
    val colors = stageProgressColors(flat)
    Box(
        modifier
            .height(if (flat) 5.mpx else 8.mpx)
            .drawBehind { drawStageProgress(colors, fraction) },
    )
}

internal data class StageProgressColors(val track: Color, val fill: Color)

@Composable
internal fun stageProgressColors(flat: Boolean): StageProgressColors {
    val colors = flatProgressColors(LocalStagePalette.current)
    return if (flat) colors else colors.copy(fill = stageAccent.accent)
}

/** The thin bar of a list row, also for a row that asks for its colors while it draws. */
internal fun flatProgressColors(palette: StagePalette) = StageProgressColors(
    track = palette.ink.copy(alpha = if (palette.focused) 0.2f else 0.16f),
    fill = if (palette.focused) palette.text else palette.muted,
)

/** The bar of [StageProgress], as large as what it is drawn in. */
internal fun DrawScope.drawStageProgress(colors: StageProgressColors, fraction: Float) {
    val r = CornerRadius(size.height / 2f)
    drawRoundRect(colors.track, cornerRadius = r)
    val w = size.width * fraction.coerceIn(0f, 1f)
    if (w > 0f) drawRoundRect(colors.fill, size = Size(w, size.height), cornerRadius = r)
}
