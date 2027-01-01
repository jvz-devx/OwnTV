package tv.own.owntv.features.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.features.shell.components.SettingsSearchEntry
import tv.own.owntv.features.shell.components.matchSettings
import tv.own.owntv.ui.components.OwnTVIcon
import java.io.File

/**
 * The search field in Settings promises every setting. What stands in a group is searched from the rows
 * themselves, so it cannot be forgotten. What stands on a page of its own is listed by hand, and four whole
 * pages were once missing from that list: this test holds it to the pages.
 *
 * It reads the source: running the screen needs the whole app, and the text is what matters here.
 */
class SettingsSearchCoverageTest {

    private val components = "src/main/java/tv/own/owntv/features/shell/components"
    private val settings = File("src/main/java/tv/own/owntv/features/settings")

    private fun read(path: String): String {
        val file = File(path)
        assertTrue("expected to run from the app module, cwd=${File(".").absolutePath}", file.isFile)
        return file.readText()
    }

    private val index: String by lazy { read("$components/SettingsSearchIndex.kt") }
    private val rows: String by lazy { read("$components/SettingsRows.kt") }
    private val ui: String by lazy { read("$components/SettingsUi.kt") }

    @Test
    fun `the rows of the groups are searched themselves`() {
        assertTrue(
            "search no longer walks every group's rows, so a new row can be missing from it",
            Regex("""SettingsGroup\.entries\.map \{ group -> SearchPart \{[^}]*?rowEntries\(group""").containsMatchIn(index) && "settingsRows(group" in index,
        )
        assertTrue("the Video player rows are no longer taken from VIDEO_QUICK_ROWS", Regex("""VIDEO_QUICK_ROWS\.chunked\(\d+\)\.map""").containsMatchIn(index))
    }

    /** A row function that settingsRows does not call shows nowhere, neither on its page nor in search. */
    @Test
    fun `every group of rows is on a page`() {
        val declared = Regex("""private fun (\w+Rows)\(vm|private fun (\w+Rows)\(ui""").findAll(rows)
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.filter { it != "quickOnlyRows" }.toList()
        assertTrue("could not read the row functions", declared.size >= 5)
        val from = rows.indexOf("internal fun settingsRows(")
        val called = rows.substring(from, rows.indexOf("\n}", from))
        assertEquals(emptyList<String>(), declared.filterNot { "$it(" in called })
    }

    @Test
    fun `every settings page can be found by search`() {
        val body = Regex("""enum class SettingsTab\([^)]*\) \{(.*?);""", RegexOption.DOT_MATCHES_ALL).find(ui)?.groupValues?.get(1).orEmpty()
        val declared = Regex("""^\s*([A-Z_]+)\(""", RegexOption.MULTILINE).findAll(body).map { it.groupValues[1] }.filter { it != "ROOT" }.toList()
        assertTrue("could not read the SettingsTab enum", declared.size > 10)
        val opened = Regex("""ui\.open\(SettingsTab\.([A-Z_]+)""").findAll(rows + index).map { it.groupValues[1] }.toSet()
        assertEquals("pages no row and no search entry opens", emptyList<String>(), declared.filterNot { it in opened })
    }

    /** The column's own item: it has no row anywhere, so nothing else would make it findable. */
    @Test
    fun `the languages you watch can be found by search`() {
        assertTrue("R.string.settings_languages_item" in index)
        assertTrue("SettingsDialog.LANGUAGES" in index)
    }

    @Test
    fun `missing posters can be found by name and by service, in both languages`() {
        for (folder in listOf("values", "values-nl")) {
            val strings = read("src/main/res/$folder/strings_app_settings.xml")
            fun string(name: String) = Regex("""<string name="$name">([^<]+)</string>""").find(strings)?.groupValues?.get(1).orEmpty()
            val entry = SettingsSearchEntry(
                "Content", string("settings_auto_posters"), OwnTVIcon.IMAGE,
                words = string("settings_auto_posters_search_words").split(',').map(String::trim),
            ) {}
            for (typed in listOf("poster", "missing", "ontbrekende", "cover", "omslag", "tvmaze", "freeapi")) {
                assertEquals("$folder: $typed", 1, matchSettings(listOf(entry), typed).size)
            }
        }
    }

    /**
     * Every setting inside a settings sub-screen must be findable by its own name too, not only the
     * screen. Dialog titles, one-off actions (sign in, delete, refresh now) and More-only screens are
     * not settings and are listed here instead.
     */
    private val notSettings = setOf(
        "settings_backup_encrypt_title", "settings_backup_export_title", "settings_backup_restore_title",
        "settings_backup_what_backup", "settings_backup_what_restore",
        "settings_remote_shortcuts_add", "settings_remote_shortcuts_choose_action", "settings_remote_shortcuts_enabled",
        "settings_remote_shortcuts_reset", "common_reset", "settings_delete_all_subtitles", "settings_delete_subtitle",
        "settings_epg_sources_delete_title", "settings_sources_refresh_days_title", "content_epg_title",
        "settings_refresh_now", "profiles_delete_title",
        "settings_sources_delete_title", "settings_sources_probe_title", "settings_metadata_clear_advanced_title",
        "settings_metadata_key_from_phone", "settings_metadata_remote_advanced", "settings_behavior",
        "player_subtitles_connected_user", "player_subtitles_delete_action", "player_subtitles_sign_in",
        "player_subtitles_sign_out", "settings_open_subtitles_advanced", "settings_open_subtitles_setup_local",
        "settings_open_subtitles_setup_remote",
        // A page's own heading (the page has its own entry), and the
        // titles and options of its popups and confirmations.
        "settings_epg_sources_title", "settings_home_screen", "settings_title_date_time_weather",
        "settings_delete_subtitles", "settings_remote_shortcuts_capture_title", "settings_epg_sources_fill_playlist",
        "settings_sources_resync_title_full", "settings_sources_resync_now_full", "settings_sources_resync_remove_full",
        "settings_sources_test_title", "player_subtitles_sign_in_title", "settings_open_subtitles_setup_title",
        "settings_record_watching_warning_title",
    )

    @Test
    fun `every setting inside a settings page can be found by search`() {
        val files = settings.listFiles { f -> f.isFile && f.name.endsWith(".kt") }.orEmpty()
        // The per-page `*_SEARCH_ROWS` lists (Proxy, DNS, Recording) feed search too.
        val screenRows = files.joinToString("\n") { f ->
            Regex("""internal val [A-Z_]+_SEARCH_ROWS: List<Int> =\s*listOf\(([^)]*)\)""")
                .findAll(f.readText()).joinToString(" ") { it.groupValues[1] }
        }
        fun normalize(res: String) = res.removePrefix("settings_").removePrefix("quick_")
        val present = Regex("""R\.string\.([a-z_0-9]+)""").findAll(index + rows + screenRows).map { normalize(it.groupValues[1]) }.toSet()
        // Backup and Local sync are Library pages, not Settings; the Video player rows are searched themselves.
        val skipped = setOf("BackupScreen.kt", "LocalSyncScreen.kt", "LocalAutoSyncScreen.kt", "RemoteBackupRestoreScreen.kt", "VideoPlayerSettingsScreen.kt")
        val screens = files.filter { it.name.endsWith("Screen.kt") && it.name !in skipped }
        assertTrue("no settings pages found", screens.size > 10)
        val missing = screens.flatMap { f ->
            Regex("""(?<![a-zA-Z])title = stringResource\(R\.string\.([a-z_0-9]+)""").findAll(f.readText())
                .map { it.groupValues[1] }
                .filterNot { it.endsWith("_description") || it in notSettings || normalize(it) in present }
                .map { "${f.name}: $it" }
                .toList()
        }.distinct().sorted()
        assertEquals("settings inside a page with no search entry", emptyList<String>(), missing)
    }
}
