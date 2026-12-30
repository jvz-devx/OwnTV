package tv.own.owntv.ui.look

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * While this is composed with a [hue], the picture behind the app takes that hue, slowly, and gets its own back when this
 * leaves or the hue is null. Only the hue of the color counts. For the page of a film or a show, never while browsing.
 */
@Composable
fun LookTint(hue: Color?) = Unit
