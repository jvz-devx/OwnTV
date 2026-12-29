package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What a text field shows, and what it calls when that changes. */
class TypedText(val value: TextFieldValue, val onChange: (TextFieldValue) -> Unit)

/**
 * [value] with the cursor behind its last letter each time the typing starts ([editing]). A text field puts it in front,
 * and there Backspace does nothing: correcting a title or an address then began with walking to its end with the arrows.
 */
@Composable
fun rememberTypedText(value: String, editing: Boolean, onValueChange: (String) -> Unit): TypedText {
    var typed by remember(editing) { mutableStateOf(atEnd(value)) }
    return TypedText(if (typed.text == value) typed else atEnd(value)) {
        typed = it
        if (it.text != value) onValueChange(it.text)
    }
}

private fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))
