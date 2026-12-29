package tv.own.owntv.features.groups

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.model.MediaType
import tv.own.owntv.features.live.LiveRailItem

class GroupColumnStateTest {

    private var isLoaded by mutableStateOf(false)

    private val column = GroupColumnState(MediaType.MOVIE).apply {
        val groups = ColumnGroups(listOf(LiveRailItem(LiveKey.All), LiveRailItem(LiveKey.Favorites)))
        val rows = groupColumnRows(groups, GroupFolds(), offerSearch = false)
        update(rows, GroupColumnGeometry(rows, 54, 12), viewport = 500, openKey = LiveKey.All, openRow = 0)
        onFocusChanged(true)
    }

    private fun awaitWhile(change: () -> Unit): Boolean = runBlocking(Dispatchers.Unconfined) {
        val stayed = async(start = CoroutineStart.UNDISPATCHED) { column.awaitList { isLoaded } }
        assertFalse(stayed.isCompleted)
        change()
        Snapshot.sendApplyNotifications()
        stayed.await()
    }

    @Test
    fun `Right before the list is there goes on once it is`() = assertEquals(true, awaitWhile { isLoaded = true })

    @Test
    fun `another key in the meantime ends the wait`() = assertEquals(false, awaitWhile { column.moveTo(1) })

    @Test
    fun `leaving the column in the meantime ends the wait`() = assertEquals(false, awaitWhile { column.onFocusChanged(false) })
}
