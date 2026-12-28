package tv.own.owntv.features.update

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DevUpdatesTest {

    private fun release(tag: String, file: String = "owntv-jvz-$tag.apk.dev", pre: Boolean = true, draft: Boolean = false) =
        JSONObject().put("tag_name", tag).put("prerelease", pre).put("draft", draft).put("body", "notes of $tag")
            .put("assets", JSONArray().put(JSONObject().put("name", file).put("browser_download_url", "https://example.test/$file")))

    private fun newest(vararg releases: JSONObject) =
        newestDevRelease(JSONArray(releases.toList()).toString())?.getString("tag_name")

    @Test
    fun `the highest dev build wins, also when it is not the first in the list`() {
        assertEquals("0.3.3-dev.10", newest(release("0.3.3-dev.9"), release("0.3.3-dev.10"), release("0.3.3-dev.2")))
        assertEquals("0.4.1-dev.11", newest(release("0.3.3-dev.12"), release("0.4.1-dev.11")))
    }

    @Test
    fun `a stable release is never offered, however new`() {
        assertEquals("0.3.3-dev.1", newest(release("0.9.0", file = "owntv-jvz-0.9.0.apk", pre = false), release("0.3.3-dev.1")))
        assertNull(newest(release("0.9.0", file = "owntv-jvz-0.9.0.apk", pre = false)))
        assertNull(newest(release("0.9.0-beta", file = "a.apk.dev")))
    }

    @Test
    fun `a draft, a normal release with a dev tag and one without a dev file are left out`() {
        assertNull(newest(release("0.3.3-dev.1", draft = true)))
        assertNull(newest(release("0.3.3-dev.1", pre = false)))
        assertNull(newest(release("0.3.3-dev.1", file = "owntv-jvz-0.3.3-dev.1.apk")))
        assertNull(newest())
    }

    @Test
    fun `the file gets the name core looks for, and keeps its address`() {
        val file = newestDevRelease(JSONArray(listOf(release("0.3.3-dev.1"))).toString())!!.getJSONArray("assets").getJSONObject(0)
        assertEquals("owntv-jvz-0.3.3-dev.1.apk", file.getString("name"))
        assertEquals("https://example.test/owntv-jvz-0.3.3-dev.1.apk.dev", file.getString("browser_download_url"))
    }

    @Test
    fun `the lists of code to compile come along`() {
        val release = release("0.3.3-dev.1")
        release.getJSONArray("assets").put(JSONObject().put("name", "owntv-jvz-0.3.3-dev.1.android9.dm").put("browser_download_url", "https://example.test/9").put("size", 7))
        val files = releaseFiles(newestDevRelease(JSONArray(listOf(release)).toString())!!, x86 = false, sdk = 30)
        assertEquals(ReleaseFiles("https://example.test/owntv-jvz-0.3.3-dev.1.apk.dev", CompileList("https://example.test/9", 7)), files)
    }

    /** The client a dev build updates with, talking to a GitHub that answers [code] and [body]. */
    private fun ask(url: String, code: Int, body: String, asked: MutableList<String>): Response =
        OkHttpClient.Builder().addInterceptor(DevReleases).addInterceptor { chain ->
            asked += chain.request().url.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody()).build()
        }.build().newCall(Request.Builder().url(url).build()).execute()

    private val latest = "https://api.github.com/repos/a/b/releases/latest"

    @Test
    fun `the question for the newest release is answered with the newest dev build`() {
        val asked = mutableListOf<String>()
        val answer = ask(latest, 200, JSONArray(listOf(release("0.3.2", "a.apk", pre = false), release("0.3.3-dev.2"))).toString(), asked)
        assertEquals(listOf("https://api.github.com/repos/a/b/releases?per_page=100"), asked)
        assertEquals("0.3.3-dev.2", JSONObject(answer.body.string()).getString("tag_name"))
    }

    @Test
    fun `an error, an unreadable answer and any other address go on as core expects them`() {
        assertEquals(403, ask(latest, 403, "{}", mutableListOf()).code)
        assertEquals("", ask(latest, 200, "<html>", mutableListOf()).body.string())
        assertTrue(ask(latest, 200, "[]", mutableListOf()).body.string().isEmpty())
        val asked = mutableListOf<String>()
        val file = "https://github.com/a/b/releases/download/0.3.3-dev.1/x.apk.dev"
        assertEquals("bytes", ask(file, 200, "bytes", asked).body.string())
        assertEquals(listOf(file), asked)
    }
}
