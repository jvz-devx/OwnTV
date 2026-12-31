package tv.own.owntv.features.live

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.ItemCategory
import tv.own.owntv.core.customize.isSealed
import tv.own.owntv.core.database.entity.ChannelEntity
import tv.own.owntv.core.database.entity.ProfileEntity

/** A small database that a sync changes between the moment a channel is picked and the moment it would play. */
class LivePlayRulesTest {

    private val folders = mapOf(NEWS to "News", ADULT to "XXX Adults", LOCKED to "Films")
    private val stored = HashMap<Long, ChannelEntity>()
    private var lockOpen = false
    private var playlists = setOf(1L)

    private val parent = ProfileEntity(id = 1, name = "Parent", avatarColor = 0)
    private val child = ProfileEntity(id = 2, name = "Child", avatarColor = 0, isKids = true)

    private fun channel(folder: Long?) = ChannelEntity(id = 7, sourceId = 1, categoryId = folder, name = "One", streamUrl = "http://example.invalid/1.ts")

    /** What was picked from a list in which it was still in the news. */
    private val picked = channel(NEWS)

    private fun plays(profile: ProfileEntity, hasLock: Boolean = true): Boolean = runBlocking {
        mayPlay(profile, picked, { it in playlists }, { stored[it] }, { folders[it] }) { item: ItemCategory ->
            item.isSealed(anySealed = { hasLock && !lockOpen }, sealedIn = { hasLock && !lockOpen && it == LOCKED })
        }
    }

    @Test
    fun `a channel in an ordinary folder plays for everyone`() {
        stored[7] = channel(NEWS)
        assertTrue(plays(parent))
        assertTrue(plays(child))
    }

    @Test
    fun `a channel a sync moved to a folder for adults no longer plays for a child`() {
        stored[7] = channel(ADULT)
        assertFalse(plays(child))
        assertTrue(plays(parent))
    }

    @Test
    fun `a channel a sync moved to a locked folder waits for the PIN`() {
        stored[7] = channel(LOCKED)
        assertFalse(plays(parent))
        lockOpen = true
        assertTrue(plays(parent))
    }

    @Test
    fun `a channel that is gone only plays where nothing has to be guarded`() {
        assertFalse(plays(child))
        assertFalse(plays(parent))
        assertTrue(plays(parent, hasLock = false))
        lockOpen = true
        assertTrue(plays(parent))
        assertFalse(plays(child))
    }

    @Test
    fun `a number that another playlist's channel has now says nothing about the channel that was picked`() {
        stored[7] = channel(NEWS).copy(sourceId = 2)
        assertFalse(plays(child))
    }

    @Test
    fun `a channel of a playlist this profile does not have does not play`() {
        stored[7] = channel(NEWS)
        playlists = setOf(2L)
        assertFalse(plays(parent, hasLock = false))
        assertFalse(plays(child))
    }

    private companion object {
        const val NEWS = 10L
        const val ADULT = 11L
        const val LOCKED = 12L
    }
}
