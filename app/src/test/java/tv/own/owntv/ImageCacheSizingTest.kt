package tv.own.owntv

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageCacheSizingTest {

    private val mb = 1024L * 1024

    @Test
    fun `256 MB heap is 15 percent`() {
        assertEquals((256L * mb * 0.15).toLong(), imageMemoryCacheBytes(256L * mb, lowRam = false))
    }

    @Test
    fun `1 GB heap hits the 64 MB cap`() {
        assertEquals(64L * mb, imageMemoryCacheBytes(1024L * mb, lowRam = false))
    }

    @Test
    fun `low-RAM keeps 10 percent with no floor`() {
        assertEquals((128L * mb * 0.10).toLong(), imageMemoryCacheBytes(128L * mb, lowRam = true))
    }

    @Test
    fun `Home press leaves normal cache alone and trims low-RAM to half`() {
        assertEquals(MemoryTrimAction.NONE, memoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, lowRam = false))
        assertEquals(MemoryTrimAction.HALF, memoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, lowRam = true))
    }

    @Suppress("DEPRECATION")
    @Test
    fun `real memory pressure clears caches on all devices`() {
        for (level in listOf(
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            19,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
        )) {
            assertEquals(MemoryTrimAction.CLEAR, memoryTrimAction(level, lowRam = false))
            assertEquals(MemoryTrimAction.CLEAR, memoryTrimAction(level, lowRam = true))
        }
        assertEquals(MemoryTrimAction.NONE, memoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, lowRam = false))
        assertEquals(MemoryTrimAction.NONE, memoryTrimAction(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, lowRam = true))
        assertEquals(MemoryTrimAction.NONE, memoryTrimAction(25, lowRam = true))
    }
}
