package tv.own.owntv.features.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tv.own.owntv.core.database.entity.SourceEntity
import tv.own.owntv.core.model.SourceType
import tv.own.owntv.core.sync.SyncScopeChoice

class SourceFormTest {

    @Test
    fun `a portal starts with films and series later`() {
        val form = SourceForm()
        form.stalkerDefaults()
        assertEquals("not a portal", SyncScopeChoice.Now, form.syncMovies)

        form.kind = SourceKind.STALKER
        form.stalkerDefaults()
        assertEquals(SyncScopeChoice.Now, form.syncLive)
        assertEquals(SyncScopeChoice.Later, form.syncMovies)
        assertEquals(SyncScopeChoice.Later, form.syncSeries)
    }

    @Test
    fun `coming back after a failed import keeps what the user chose`() {
        val form = SourceForm()
        form.kind = SourceKind.STALKER
        form.stalkerDefaults()
        form.syncMovies = SyncScopeChoice.Now
        form.syncSeries = SyncScopeChoice.Now

        form.stalkerDefaults()
        assertEquals(SyncScopeChoice.Now, form.syncMovies)
        assertEquals(SyncScopeChoice.Now, form.syncSeries)
    }

    @Test
    fun `a stored playlist fills in only the address of its own type`() {
        val form = SourceForm(SourceEntity(name = "A", type = SourceType.STALKER, url = "http://example.com/c", syncLive = true, syncMovies = false))
        assertEquals("http://example.com/c", form.portalUrl)
        assertEquals("", form.server)
        assertEquals("", form.m3uUrl)
        assertEquals(SyncScopeChoice.Off, form.syncMovies)
        form.stalkerDefaults()
        assertEquals("its own choices stay", SyncScopeChoice.Now, form.syncSeries)
    }

    @Test
    fun `the sign in of a Jellyfin server is not filled in`() {
        val form = SourceForm(SourceEntity(name = "A", type = SourceType.JELLYFIN, url = "http://example.com", username = "user", password = "token"))
        assertEquals("http://example.com", form.server)
        assertEquals("", form.username)
        assertEquals("", form.password)
        assertFalse(form.preferHls)
    }
}
