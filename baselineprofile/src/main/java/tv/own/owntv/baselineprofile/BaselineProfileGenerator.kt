package tv.own.owntv.baselineprofile

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which code OwnTV runs, so Android can compile it while it installs the app.
 *
 * [start] is the start alone, up to a Home that stands still: it also decides which classes sit together in the APK.
 * [firstMinute] is what a viewer opens in the first minutes. Not in it: HLS playback, the small player beside the pages,
 * Customize, searching subtitles, the wizard, and the match, league and team pages of Sports.
 * `tools/release/compile_list.py` makes the list from both, and refuses a recording that misses a page.
 *
 * The recording needs Android 14 or newer and an app that is set up: a playlist with channels, films and series, a guide,
 * channels that can go back (else Watch back is not in the menu) and Multiview switched on in the settings. An app
 * without them is recorded too, but without those pages, and `compile_list.py` then refuses the recording.
 *
 * ```
 * ./gradlew :app:assembleStandardNonMinifiedRelease :baselineprofile:assembleNonMinifiedRelease -Powntv.recordAbi=standard
 * adb install -r <both APKs>
 * python3 tools/release/compile_list.py record <folder> dev.jvz.owntv
 * python3 tools/release/compile_list.py make <folder>
 * ```
 *
 * With `-Powntv.applicationId=` the recorded app is a copy beside the one in use. On an ARM emulator `recordAbi` is
 * standard, on an x86_64 one it can stay away.
 *
 * Only the keys of a remote are used. Items are found by their name in any of the app's languages.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val app = InstrumentationRegistry.getArguments().getString("targetAppId") ?: "dev.jvz.owntv"
    private val names = Names(InstrumentationRegistry.getInstrumentation().context.createPackageContext(app, 0))

    @Test
    fun start() = rule.collect(packageName = app, maxIterations = 3, includeInStartupProfile = true) { open() }

    @Test
    fun firstMinute() = rule.collect(packageName = app, maxIterations = 1) {
        open()
        home()
        live()
        guide()
        watchBack()
        titles("common_nav_movies", "content_category_all_movies") {
            right()
            left()
        }
        titles("common_nav_series", "content_category_all_series") {
            repeat(4) { down() }
            repeat(8) { up() }
        }
        search()
        sports()
        library()
        settings()
        page("common_nav_home")
    }

    /** Starts the app and passes the question who is watching. */
    private fun MacrobenchmarkScope.open() {
        pressHome()
        startActivityAndWait()
        rest(5_000)
        if (!hasMenu()) ok(4_000)
        rest(3_000)
    }

    private fun MacrobenchmarkScope.home() {
        enter()
        repeat(4) { right() }
        repeat(6) { down() }
        repeat(6) { right() }
        rest(2_500)
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        leave()
        repeat(6) { up() }
    }

    private fun MacrobenchmarkScope.live() {
        if (!page("common_nav_live_tv")) return
        enter()
        repeat(6) { down() }
        // The longest list, so there is something to scroll.
        find("content_category_all_channels", KeyEvent.KEYCODE_DPAD_UP)
        ok(2_000)
        repeat(20) { down() }
        repeat(8) { up() }
        rest(3_000)
        key(KeyEvent.KEYCODE_INFO, 2_000)
        back()
        ok(6_000)
        player()
    }

    /** A channel fills the screen, with no controls over it. */
    private fun MacrobenchmarkScope.player() {
        ok(500)
        repeat(4) { right() }
        up()
        repeat(4) { left() }
        rest(7_000)
        key(KeyEvent.KEYCODE_CHANNEL_UP, 3_500)
        key(KeyEvent.KEYCODE_CHANNEL_DOWN, 3_500)
        if (control("content_channel_overlay_title")) {
            repeat(8) { down() }
            repeat(3) { up() }
            back()
        }
        if (control("player_tool_audio")) back()
        if (control("player_tool_subtitles")) back()
        if (control("multiview_button")) {
            rest(2_500)
            right()
            ok(2_000)
            repeat(2) { down() }
            ok(4_000)
            left()
            right()
        }
        leave()
    }

    private fun MacrobenchmarkScope.guide() {
        if (!page("common_nav_guide")) return
        enter()
        // It can open on the favorites. In all channels there is something to scroll.
        repeat(3) { if (!focusIs("content_category_favorites") && !focusIs("content_category_all_channels")) left() }
        find("content_category_all_channels", KeyEvent.KEYCODE_DPAD_DOWN)
        ok(2_500)
        right()
        repeat(8) { down() }
        repeat(8) { right() }
        repeat(3) { left() }
        hold(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_INFO, 2_000)
        repeat(6) { down() }
        back()
        ok(1_500)
        leave()
    }

    private fun MacrobenchmarkScope.watchBack() {
        if (!page("nav_watch_back")) return
        enter()
        repeat(4) { down() }
        rest(1_500)
        right()
        repeat(2) { down() }
        rest(1_500)
        right()
        repeat(6) { down() }
        repeat(2) { up() }
        ok(5_000)
        control("nav_watch_back")
        leave()
    }

    /** Films and series: the wall of posters, the page of a title, and the title itself for a moment. [look] goes around that page and ends on Play. */
    private fun MacrobenchmarkScope.titles(name: String, all: String, look: () -> Unit) {
        if (!page(name)) return
        enter()
        repeat(4) { down() }
        find(all, KeyEvent.KEYCODE_DPAD_UP)
        ok(2_000)
        repeat(5) { right() }
        repeat(6) { down() }
        repeat(6) { up() }
        repeat(2) { left() }
        rest(1_500)
        ok(3_000)
        look()
        ok(8_000)
        ok(500)
        repeat(4) { right() }
        rest(7_000)
        key(KeyEvent.KEYCODE_DPAD_RIGHT, 2_000)
        leave()
    }

    private fun MacrobenchmarkScope.search() {
        if (!page("common_nav_search")) return
        enter()
        ok(1_500)
        key(KeyEvent.KEYCODE_M)
        key(KeyEvent.KEYCODE_A, 3_000)
        repeat(8) { down() }
        repeat(4) { right() }
        repeat(8) { up() }
    }

    private fun MacrobenchmarkScope.sports() {
        if (!page("sports_title")) return
        rest(2_000)
        enter()
        repeat(6) { down() }
        ok(2_500)
        repeat(3) { down() }
        leave()
        // The calendar and the leagues, beside the scores at the top.
        repeat(2) {
            repeat(9) { up() }
            right()
            ok(2_000)
            repeat(4) { down() }
        }
    }

    /** Favorites, history, downloads and My files. Nothing is pressed there: OK would take a favorite away. */
    private fun MacrobenchmarkScope.library() {
        if (!page("nav_library")) return
        enter()
        repeat(3) {
            rest(1_500)
            right()
            repeat(3) { down() }
            repeat(3) { up() }
            left()
            down()
        }
        // By its name, from the menu: on a page of downloads with nothing in it the keys above end in the menu.
        if (!page("nav_library")) return
        enter()
        if (!find("files_title", KeyEvent.KEYCODE_DPAD_DOWN)) {
            missing("files_title")
            return
        }
        right()
        rest(2_000)
        repeat(3) { down() }
        repeat(3) { up() }
    }

    /** Nothing but the groups is pressed, so no setting changes. */
    private fun MacrobenchmarkScope.settings() {
        if (!page("common_nav_settings")) return
        enter()
        repeat(3) {
            repeat(3) { down() }
            ok(1_200)
            repeat(6) { down() }
            repeat(6) { up() }
            back()
        }
    }

    // The keys, and what the screen shows

    /** To the menu, and opens this item. False when the menu does not have it. */
    private fun MacrobenchmarkScope.page(name: String): Boolean {
        leave()
        val isThere = toMenu() && (find(name, KeyEvent.KEYCODE_DPAD_UP) || find(name, KeyEvent.KEYCODE_DPAD_DOWN))
        if (!isThere) return missing(name)
        Log.i(TAG, name)
        ok(2_000)
        return true
    }

    /** Goes on in this direction until the focus is on [name]. */
    private fun MacrobenchmarkScope.find(name: String, step: Int): Boolean {
        var before = emptyList<String>()
        repeat(LONGEST_LIST) {
            val now = labels(By.focused(true))
            if (now.any { it in names[name] }) return true
            // The end of the list.
            if (now == before) return false
            before = now
            key(step)
        }
        return focusIs(name)
    }

    private fun MacrobenchmarkScope.toMenu(): Boolean {
        var before = emptyList<String>()
        repeat(MENU_FAR) {
            if (MENU.any { focusIs(it) } && hasMenu()) return true
            left()
            // The button with the profile is part of the menu too, and has the name of the viewer.
            val now = labels(By.focused(true))
            if (now == before) return hasMenu()
            before = now
        }
        return false
    }

    private fun MacrobenchmarkScope.hasMenu() = labels(By.clickable(true)).any { it in names["common_nav_live_tv"] }

    /** Brings up the controls of the player and presses this button, in the row or under More. False when it is not there. */
    private fun MacrobenchmarkScope.control(name: String): Boolean {
        // The controls of the last time have to be gone, else this press lands on one of them.
        repeat(4) { if (labels(By.focused(true)).any { it.isNotEmpty() }) back() }
        ok(500)
        repeat(6) {
            if (focusIs(name)) {
                ok(2_000)
                return true
            }
            if (focusIs("common_nav_more")) {
                ok(1_000)
                if (find(name, KeyEvent.KEYCODE_DPAD_DOWN)) {
                    ok(2_000)
                    return true
                }
                back()
                back()
                return missing(name)
            }
            right()
        }
        back()
        return missing(name)
    }

    /** Back until the menu can be reached again, and no further: one press more would close the app. */
    private fun MacrobenchmarkScope.leave() {
        repeat(5) { if (!hasMenu()) back() }
    }

    private fun MacrobenchmarkScope.focusIs(name: String) = labels(By.focused(true)).any { it in names[name] }

    /** What these items say now. Without the first line Android gives the screen of up to two seconds ago. */
    private fun MacrobenchmarkScope.labels(items: BySelector): List<String> {
        if (Build.VERSION.SDK_INT >= 34) uiAutomation.clearCache()
        return device.findObjects(items).map { it.label() }
    }

    private fun UiObject2.label(): String = try {
        texts().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    } catch (_: StaleObjectException) {
        // It left the screen while it was read.
        ""
    }

    private fun UiObject2.texts(): Sequence<String> = sequence {
        yield(text.orEmpty())
        yield(contentDescription.orEmpty())
        children.forEach { yieldAll(it.texts()) }
    }

    /** Tells what is there instead, so a page that got another name is easy to find. */
    private fun MacrobenchmarkScope.missing(name: String): Boolean {
        val focused = labels(By.focused(true))
        val others = labels(By.clickable(true))
        Log.w(TAG, "not on the screen: $name; focus on $focused, also there: $others")
        return false
    }

    /** From the menu to the page. */
    private fun MacrobenchmarkScope.enter() = key(KeyEvent.KEYCODE_DPAD_RIGHT, 1_000)
    private fun MacrobenchmarkScope.left() = key(KeyEvent.KEYCODE_DPAD_LEFT)
    private fun MacrobenchmarkScope.right() = key(KeyEvent.KEYCODE_DPAD_RIGHT)
    private fun MacrobenchmarkScope.up() = key(KeyEvent.KEYCODE_DPAD_UP)
    private fun MacrobenchmarkScope.down() = key(KeyEvent.KEYCODE_DPAD_DOWN)
    private fun MacrobenchmarkScope.back() = key(KeyEvent.KEYCODE_BACK, 1_000)
    private fun MacrobenchmarkScope.ok(ms: Long) = key(KeyEvent.KEYCODE_DPAD_CENTER, ms)

    private fun MacrobenchmarkScope.key(code: Int, ms: Long = 250) {
        device.pressKeyCode(code)
        Thread.sleep(ms)    }

    private fun MacrobenchmarkScope.hold(code: Int) {
        device.executeShellCommand("input keyevent --longpress $code")
        Thread.sleep(1_500)
    }

    private fun rest(ms: Long) = Thread.sleep(ms)

    /** The texts of the app by name, in every language it has: the app can be set to another one than the device. */
    private class Names(app: Context) {
        private val packageName = app.packageName
        private val languages = app.assets.locales.filter { it.isNotEmpty() }.map { tag ->
            app.createConfigurationContext(Configuration(app.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(tag)) }).resources
        } + app.resources
        private val found = mutableMapOf<String, Set<String>>()

        operator fun get(name: String): Set<String> = found.getOrPut(name) {
            languages.mapNotNull { texts ->
                // The names are not known at build time: this APK has no resources of the app.
                @Suppress("DiscouragedApi")
                texts.getIdentifier(name, "string", packageName).takeIf { it != 0 }?.let { texts.getString(it).trim() }
            }.toSet().also { check(it.isNotEmpty()) { "the app has no text called $name" } }
        }
    }

    private companion object {
        val MENU = listOf(
            "common_nav_search", "common_nav_home", "common_nav_live_tv", "common_nav_guide", "nav_watch_back",
            "common_nav_movies", "common_nav_series", "sports_title", "nav_library", "common_nav_settings",
        )
        const val TAG = "BaselineProfile"
        const val MENU_FAR = 14
        const val LONGEST_LIST = 20
    }
}
