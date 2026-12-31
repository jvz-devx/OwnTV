package tv.own.owntv.ui.stage

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.ui.theme.LocalStagePalette
import tv.own.owntv.ui.theme.StageColors
import tv.own.owntv.ui.theme.StagePalette

@Stable
private class ExecCounter {
    var count = 0
    val colors = mutableListOf<Color>()
    val secondaryColors = mutableListOf<Color>()
}

@Composable
private fun LoadedArtwork(counter: ExecCounter) {
    counter.count++
    // Loaded images and drawn covers read only the unchanged page palette.
    assertEquals(StagePalette.Dark.raised, StageColors.Raised)
}

@Composable
private fun IsolatedFallbackLeaf(counter: ExecCounter) {
    counter.count++
    counter.colors.add(placeholderIconColor(LocalStagePalette.current, LocalPictureFocus.current.value))
}

@Composable
private fun FailedArtworkContainer(outer: ExecCounter, leaf: ExecCounter) {
    outer.count++
    IsolatedFallbackLeaf(leaf)
}

@Composable
private fun ArbitraryArtwork(counter: ExecCounter) {
    counter.count++
    counter.colors.add(StageColors.ControlFill)
    counter.secondaryColors.add(StageColors.Muted)
}

class StageFocusColorsTest {

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private fun runCompositionTest(
        content: @Composable () -> Unit,
        step: suspend (pumpFrame: suspend () -> Unit) -> Unit,
    ) = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val recomposeJob = launch(clock, start = CoroutineStart.UNDISPATCHED) {
            recomposer.runRecomposeAndApplyChanges()
        }
        val composition = Composition(UnitApplier(), recomposer)
        var frameNanos = 0L
        val pumpFrame: suspend () -> Unit = {
            Snapshot.sendApplyNotifications()
            yield()
            frameNanos += 16_000_000L
            clock.sendFrame(frameNanos)
            yield()
        }
        try {
            composition.setContent(content)
            yield()
            step(pumpFrame)
        } finally {
            composition.dispose()
            recomposer.cancel()
            recomposeJob.join()
        }
    }

    @Test
    fun `poster label focus palette flips to exact dark and light focus ink and fill`() {
        val darkFocused = StagePalette.Dark.onFocus
        assertTrue(darkFocused.focused)
        assertEquals(Color(0xFF15130D), darkFocused.focusInk)
        assertEquals(Color(0xFFF3E8D0), darkFocused.focusFill)

        val lightFocused = StagePalette.Light.onFocus
        assertTrue(lightFocused.focused)
        assertEquals(Color(0xFFF7F2E6), lightFocused.focusInk)
        assertEquals(Color(0xFF1B2723), lightFocused.focusFill)
    }

    @Test
    fun `untitled artwork placeholder switches to focus dim in both themes`() {
        assertEquals(Color(0xFF86908D), placeholderIconColor(StagePalette.Dark, focused = false))
        assertEquals(Color(0xFF5A5341), placeholderIconColor(StagePalette.Dark, focused = true))
        assertEquals(Color(0xFF5A5341), placeholderIconColor(StagePalette.Dark.onFocus, focused = true))

        assertEquals(Color(0xFF6B7671), placeholderIconColor(StagePalette.Light, focused = false))
        assertEquals(Color(0xFFB9C2BC), placeholderIconColor(StagePalette.Light, focused = true))
        assertEquals(Color(0xFFB9C2BC), placeholderIconColor(StagePalette.Light.onFocus, focused = true))
    }

    @Test
    fun `still background follows focus inversion in both dark and light themes`() {
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Dark, focused = false))
        assertEquals(Color(0xFF15130D).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Dark, focused = true))
        assertEquals(Color(0xFF15130D).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Dark.onFocus, focused = true))

        assertEquals(Color(0xFF0C1814).copy(alpha = 0.06f), stageStillBackOf(StagePalette.Light, focused = false))
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Light, focused = true))
        assertEquals(Color(0xFF0F1518), stageStillBackOf(StagePalette.Light.onFocus, focused = true))
    }

    @Test
    fun `bar and playlist mark of a list row read on the focus fill in both themes`() {
        val dark = StagePalette.Dark
        val light = StagePalette.Light
        assertEquals(StageProgressColors(dark.ink.copy(alpha = 0.16f), dark.muted), flatProgressColors(dark))
        assertEquals(StageProgressColors(dark.focusInk.copy(alpha = 0.2f), dark.focusInk), flatProgressColors(dark.onFocus))
        assertEquals(StageProgressColors(light.focusInk.copy(alpha = 0.2f), light.focusInk), flatProgressColors(light.onFocus))

        // The focus fill is light in the dark theme and dark in the light one, so the mark is darkened the other way round.
        val mark = PlaylistMark("GOLD", 0xFFFFFFFF)
        assertEquals(Color.White, mark.shownOn(dark))
        assertEquals(Color(0.72f, 0.72f, 0.72f), mark.shownOn(dark.onFocus))
        assertEquals(Color(0.72f, 0.72f, 0.72f), mark.shownOn(light))
        assertEquals(Color.White, mark.shownOn(light.onFocus))
    }

    @Test
    fun `opted-out loaded artwork skips recomposition on focus moves while fallback leaf updates its tint`() {
        val focused = mutableStateOf(false)
        val loaded = ExecCounter()
        val failedOuter = ExecCounter()
        val fallbackLeaf = ExecCounter()

        runCompositionTest(
            content = {
                CompositionLocalProvider(LocalStagePalette provides StagePalette.Dark) {
                    PictureFocusScope(focused = focused.value, usesFocusPalette = false) {
                        LoadedArtwork(loaded)
                        FailedArtworkContainer(failedOuter, fallbackLeaf)
                    }
                }
            },
        ) { pumpFrame ->
            assertEquals(1, loaded.count)
            assertEquals(1, failedOuter.count)
            assertEquals(1, fallbackLeaf.count)

            focused.value = true
            pumpFrame()
            focused.value = false
            pumpFrame()

            assertEquals("loaded artwork must not recompose on focus moves", 1, loaded.count)
            assertEquals("outer failed-artwork container must not recompose on focus moves", 1, failedOuter.count)
            assertEquals("isolated fallback leaf must update on each focus transition", 3, fallbackLeaf.count)
            assertEquals(
                listOf(Color(0xFF86908D), Color(0xFF5A5341), Color(0xFF86908D)),
                fallbackLeaf.colors,
            )
        }
    }

    @Test
    fun `default focus palette keeps arbitrary artwork inheriting focused fill and muted ink`() {
        val focused = mutableStateOf(false)
        val arbitrary = ExecCounter()

        runCompositionTest(
            content = {
                CompositionLocalProvider(LocalStagePalette provides StagePalette.Dark) {
                    PictureFocusScope(focused = focused.value, usesFocusPalette = true) {
                        ArbitraryArtwork(arbitrary)
                    }
                }
            },
        ) { pumpFrame ->
            focused.value = true
            pumpFrame()
            focused.value = false
            pumpFrame()

            assertEquals(3, arbitrary.count)
            assertEquals(
                listOf(StagePalette.Dark.controlFill, StagePalette.Dark.onFocus.controlFill, StagePalette.Dark.controlFill),
                arbitrary.colors,
            )
            assertEquals(
                listOf(StagePalette.Dark.muted, StagePalette.Dark.onFocus.muted, StagePalette.Dark.muted),
                arbitrary.secondaryColors,
            )
        }
    }
}
