package tv.own.owntv.features.settings

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class FollowAllTest {

    @Test
    fun `everything is read for the page that opens next, and nothing is followed after that`() = runBlocking {
        withTimeout(10_000) {
            val stored = List(2) { MutableStateFlow("stored") }
            val shared = stored.map { it.stateIn(this, SharingStarted.WhileSubscribed(50), "unread") }
            val ahead = launch { followAll(*shared.toTypedArray()) }
            shared.forEach { flow -> flow.first { it == "stored" } }
            ahead.cancelAndJoin()
            assertEquals(listOf("stored", "stored"), shared.map { it.value })
            stored.forEach { flow -> flow.subscriptionCount.first { it == 0 } }
            stored.forEach { it.value = "later" }
            delay(50)
            assertEquals(listOf("stored", "stored"), shared.map { it.value })
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun `it ends by itself while the focus stays in the menu`() = runBlocking {
        withTimeout(10_000) {
            val stored = MutableStateFlow("stored")
            followAll(stored, forMs = 50)
            assertEquals(0, stored.subscriptionCount.value)
        }
    }
}
