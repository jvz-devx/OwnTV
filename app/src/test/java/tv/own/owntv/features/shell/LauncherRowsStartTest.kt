package tv.own.owntv.features.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherRowsStartTest {

    private val profile = MutableStateFlow(-1L)
    private val published = mutableListOf<Long>()

    private fun CoroutineScope.start(delayMs: Long): Job = launch { profile.publishLauncherRows(delayMs) { published += it } }

    private suspend fun until(vararg expected: Long) = withTimeout(5_000) {
        while (published != expected.toList()) delay(5)
    }

    @Test
    fun `the first profile waits, the ones after it do not`() = runBlocking {
        val job = start(delayMs = 200)
        profile.value = 1
        delay(50)
        assertEquals(emptyList<Long>(), published)
        until(1)
        profile.value = 2
        until(1, 2)
        job.cancelAndJoin()
    }

    @Test
    fun `a switch during the wait is published at once`() = runBlocking {
        val job = start(delayMs = 60_000)
        profile.value = 1
        delay(50)
        profile.value = 2
        until(2)
        job.cancelAndJoin()
    }

    @Test
    fun `nothing is published before a profile is chosen`() = runBlocking {
        val job = start(delayMs = 1)
        delay(50)
        assertEquals(emptyList<Long>(), published)
        profile.value = 3
        until(3)
        job.cancelAndJoin()
    }
}
