package tv.own.owntv.ui.components

import androidx.compose.runtime.Composable

/**
 * Draws [content] in a scope of its own: a state that is read in it draws only [content] again, not the screen
 * around it. For the small parts of a large screen that change with every step of the focus.
 */
@Composable
fun OwnScope(content: @Composable () -> Unit) = content()
