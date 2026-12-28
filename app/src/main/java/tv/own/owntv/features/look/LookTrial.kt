package tv.own.owntv.features.look

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.koin.compose.koinInject
import tv.own.owntv.ui.look.LocalLook
import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookPreferences
import tv.own.owntv.ui.look.on
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StagePalette

/**
 * A look that is on the screen but not stored: a page shows it with [LookOnTrial] and stores it later, or drops it. The
 * rest of the app keeps the stored one meanwhile, also when the app is closed halfway.
 */
@Stable
class LookTrial(private val stored: () -> LookChoice, private val save: (LookChoice) -> Unit) {
    var look by mutableStateOf(stored())
        private set

    /** There is nothing to store or to drop. */
    val isStored: Boolean get() = look == stored()

    fun show(look: LookChoice) {
        this.look = look
    }

    fun store() {
        if (!isStored) save(look)
    }

    fun drop() {
        look = stored()
    }
}

/** Starts with the look of the app. */
@Composable
fun rememberLookTrial(preferences: LookPreferences = koinInject()): LookTrial =
    remember(preferences) { LookTrial({ preferences.choice.value }, preferences::set) }

/** Everything in [content] looks as if [look] was chosen. */
@Composable
fun LookOnTrial(look: LookChoice, content: @Composable () -> Unit) {
    val base = if (LocalStagePalette.current.isLight) StagePalette.Light else StagePalette.Dark
    val palette = remember(base, look.pattern) { base.on(look.pattern) }
    CompositionLocalProvider(LocalLook provides look, LocalStagePalette provides palette, content = content)
}
