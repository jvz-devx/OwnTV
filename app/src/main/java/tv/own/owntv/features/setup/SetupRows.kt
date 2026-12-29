package tv.own.owntv.features.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.own.owntv.R
import tv.own.owntv.core.i18n.HorizontalDirection
import tv.own.owntv.core.i18n.arrow
import tv.own.owntv.core.i18n.horizontalDirection
import tv.own.owntv.core.i18n.stepDirection
import tv.own.owntv.ui.components.EndTypingWithKeyboard
import tv.own.owntv.ui.components.rememberTypedText
import tv.own.owntv.ui.components.LocalTvImeWatcher
import tv.own.owntv.ui.components.OwnTVIcon
import tv.own.owntv.ui.stage.StageFocus
import tv.own.owntv.ui.stage.StageSurface
import tv.own.owntv.ui.stage.drawInnerRing
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StageRadii
import tv.own.owntv.ui.theme.mpx
import tv.own.owntv.ui.theme.stageAccent
import tv.own.owntv.ui.theme.stageText

/*
 * The rows of the setup pages: 740 wide and 78 high, an icon, a large name and one line under it. They grow
 * rather than cut their text when the user picked a larger font.
 */

/** The widest a setup row gets. */
internal val SetupRowWidth = 740.mpx

/** The height of a setup row at the default text size. */
internal val SetupRowHeight = 78.mpx

/** One choice, switch or stepper of a setup page. [onStep] gets the left and right arrows. */
@Composable
internal fun SetupRow(
    icon: OwnTVIcon,
    title: String,
    line: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onStep: ((Int) -> Unit)? = null,
    value: (@Composable () -> Unit)? = null,
) {
    val layoutDirection = LocalLayoutDirection.current
    StageSurface(
        onClick = onClick,
        radius = StageRadii.Row,
        focusStyle = StageFocus.FX,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SetupRowHeight)
            .then(
                if (onStep == null) Modifier else Modifier.onPreviewKeyEvent { e ->
                    val step = e.key.stepDirection(layoutDirection)
                    if (step != 0 && e.type == KeyEventType.KeyDown) onStep(step)
                    step != 0
                },
            ),
    ) {
        SetupRowContent(icon) {
            Column(Modifier.weight(1f)) {
                Text(title, style = stageText(30, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!line.isNullOrBlank()) {
                    Text(line, style = stageText(22, 500), color = StageColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            value?.invoke()
        }
    }
}

/**
 * A text field of a setup page. OK opens the keyboard. Down or Up while typing, and the keyboard's own Next,
 * end the typing and go on to the row in that direction; Back ends it and stays here. Without that the arrows
 * belong to a text cursor that has nowhere to go, and the page cannot be left.
 */
@Composable
internal fun SetupFieldRow(
    icon: OwnTVIcon,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
) {
    var editing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val bring = remember { BringIntoViewRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeWatcher = LocalTvImeWatcher.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current
    fun stop(then: FocusDirection? = null) {
        if (!editing) return
        editing = false
        keyboard?.hide()
        runCatching { rowFocus.requestFocus() }
        if (then != null) scope.launch {
            withFrameNanos { }
            focus.moveFocus(then)
        }
    }
    EndTypingWithKeyboard(editing) { stop() }
    LaunchedEffect(editing) {
        if (editing) {
            imeWatcher?.onImeRequested()
            runCatching { fieldFocus.requestFocus() }
            // The input session starts on the frame after the field takes focus; asked for in the same frame
            // the keyboard can open without it.
            withFrameNanos { }
            delay(50)
            keyboard?.show()
            delay(120)
            runCatching { bring.bringIntoView() }
        } else {
            imeWatcher?.onImeDismissed()
        }
    }
    val ring = stageAccent.focus
    val typed = rememberTypedText(value, editing, onValueChange)
    StageSurface(
        onClick = { editing = true },
        radius = StageRadii.Row,
        focusStyle = StageFocus.FX,
        // While typing the row keeps the page's own colours, so the text and the cursor stay readable.
        idle = if (editing) {
            Modifier
                .background(StageColors.Raised, RoundedCornerShape(StageRadii.Row))
                .drawBehind { drawInnerRing(ring, 3.mpx.toPx(), StageRadii.Row.toPx()) }
        } else Modifier,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SetupRowHeight)
            .focusRequester(rowFocus)
            .onPreviewKeyEvent { e ->
                if (!password || editing || e.key.horizontalDirection(layoutDirection) != HorizontalDirection.END) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) shown = !shown
                true
            },
    ) { focused ->
        SetupRowContent(icon) {
            Column(Modifier.weight(1f)) {
                Text(label, style = stageText(30, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    if (value.isEmpty() && !editing) {
                        Text(placeholder, style = stageText(24, 500), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = typed.value,
                        onValueChange = typed.onChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(bring)
                            .focusRequester(fieldFocus)
                            .focusProperties { canFocus = editing }
                            .onFocusChanged { if (editing && !it.isFocused) stop() }
                            .onPreviewKeyEvent { e ->
                                when (e.key) {
                                    Key.Back -> { if (e.type == KeyEventType.KeyUp) stop(); true }
                                    Key.DirectionDown -> { if (e.type == KeyEventType.KeyDown) stop(FocusDirection.Down); true }
                                    Key.DirectionUp -> { if (e.type == KeyEventType.KeyDown) stop(FocusDirection.Up); true }
                                    else -> false
                                }
                            },
                        textStyle = stageText(24, 500).copy(color = StageColors.Text),
                        singleLine = true,
                        cursorBrush = SolidColor(stageAccent.accent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = keyboardType,
                            imeAction = ImeAction.Next,
                            // Auto-correct turned a right password into a wrong one.
                            autoCorrectEnabled = if (password) false else null,
                        ),
                        keyboardActions = KeyboardActions(onNext = { stop(FocusDirection.Down) }),
                        visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    )
                }
            }
            if (focused) {
                if (password) {
                    val toggle = stringResource(if (shown) R.string.common_hide else R.string.common_show)
                    Text(HorizontalDirection.END.arrow(layoutDirection) + " " + toggle, style = stageText(24, 600), color = StageColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(R.string.common_edit), style = stageText(24, 600), color = StageColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SetupRowContent(icon: OwnTVIcon, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.mpx, end = 24.mpx, top = 4.mpx, bottom = 4.mpx),
        horizontalArrangement = Arrangement.spacedBy(20.mpx),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OwnTVIcon(icon, StageColors.Muted, Modifier.size(32.mpx))
        content()
    }
}

/** The chevron of a row that opens something. */
@Composable
internal fun SetupChevron() = OwnTVIcon(OwnTVIcon.CHEVRON, StageColors.Muted, Modifier.size(28.mpx))

/**
 * For the settings form's own field rows, which keep the arrows while typing: Down and Up end the typing and
 * go on to the next row, as in [SetupFieldRow]. Goes on the row, which is asked for its focus back first,
 * because the field hands focus to its row whenever typing ends.
 */
internal fun Modifier.fieldArrowsLeave(): Modifier = composed {
    val row = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var typing by remember { mutableStateOf(false) }
    this
        .focusRequester(row)
        .onFocusChanged { typing = it.hasFocus && !it.isFocused }
        .onPreviewKeyEvent { e ->
            val direction = when (e.key) {
                Key.DirectionDown -> FocusDirection.Down
                Key.DirectionUp -> FocusDirection.Up
                else -> null
            }
            if (!typing || direction == null) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) scope.launch {
                runCatching { row.requestFocus() }
                withFrameNanos { }
                focus.moveFocus(direction)
            }
            true
        }
}
