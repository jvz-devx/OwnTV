package tv.own.owntv.features.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ReleaseFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun release(vararg names: String) =
        JSONObject().put("assets", JSONArray(names.map { JSONObject().put("name", it).put("browser_download_url", "https://example.test/$it").put("size", 5) }))

    private fun listFor(sdk: Int, vararg names: String) = releaseFiles(release(*names), x86 = false, sdk = sdk)?.compileList?.url?.substringAfterLast('/')

    @Test
    fun `each Android gets the list in its own format, and Android 8 none`() {
        val names = arrayOf("a.apk", "a.android9.dm", "a.android12.dm")
        assertNull(listFor(26, *names))
        assertEquals("a.android9.dm", listFor(28, *names))
        assertEquals("a.android9.dm", listFor(30, *names))
        assertEquals("a.android12.dm", listFor(31, *names))
        assertEquals("a.android12.dm", listFor(36, *names))
    }

    @Test
    fun `a list of another file is left alone, and a release without one still has its APK`() {
        assertNull(listFor(30, "a.apk", "b.android9.dm"))
        assertEquals(ReleaseFiles("https://example.test/a.apk", null), releaseFiles(release("a.apk"), x86 = false, sdk = 30))
    }

    @Test
    fun `the APK is the one for this processor`() {
        val both = release("OwnTV-x86_64-v1.apk", "OwnTV-v1.apk")
        assertEquals("https://example.test/OwnTV-v1.apk", releaseFiles(both, x86 = false, sdk = 30)?.apk)
        assertEquals("https://example.test/OwnTV-x86_64-v1.apk", releaseFiles(both, x86 = true, sdk = 30)?.apk)
        assertNull(releaseFiles(release("OwnTV-v1.apk"), x86 = true, sdk = 30))
        assertNull(releaseFiles(JSONObject(), x86 = false, sdk = 30))
    }

    @Test
    fun `only a readable list with something in it goes to Android`() {
        val good = folder.newFile("good.dm")
        ZipOutputStream(good.outputStream()).use { it.putNextEntry(ZipEntry("primary.prof")); it.write(byteArrayOf(1, 2, 3)) }
        val other = folder.newFile("other.dm")
        ZipOutputStream(other.outputStream()).use { it.putNextEntry(ZipEntry("something")); it.write(1) }
        assertTrue(isCompileList(good))
        assertFalse(isCompileList(other))
        assertFalse(isCompileList(folder.newFile("empty.dm")))
    }

    @Test
    fun `versions are compared number by number`() {
        assertTrue(isNewerVersion("1.10.0", "1.9.3"))
        assertTrue(isNewerVersion("0.3.4-dev.10", "0.3.4-dev.9"))
        assertFalse(isNewerVersion("0.3.3", "0.3.3"))
        assertFalse(isNewerVersion("0.3.3", "0.3.4-dev.1"))
        assertTrue(isNewerVersion("0.4.0", "0.3.4-dev.12"))
    }
}
