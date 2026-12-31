package tv.own.owntv.ui.look

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import tv.own.owntv.ui.look.fake.Chip
import tv.own.owntv.ui.look.fake.EGL14
import tv.own.owntv.ui.look.fake.InTime
import tv.own.owntv.ui.look.fake.Log
import tv.own.owntv.ui.look.fake.OnFakeChip
import tv.own.owntv.ui.look.fake.Time

/**
 * The life of a live background on [LookRenderer]: warm up, stand, directional page changes, surface detach and
 * reattach, memory trim, theme changes, film tint, and random event orders. Everything is real except the chip,
 * clock, and queues, see [OnFakeChip].
 */
@RunWith(OnFakeChip::class)
class LookLifeTest {
    private val stored = HashMap<String, Any?>()

    // On this chip that is another class, see OnFakeChip.
    private val context = (tv.own.owntv.ui.look.fake.Context(Stored(stored)) as Any) as Context
    private val preferences = LookPreferences(context)
    private val motion = LookMotion(preferences)
    private var failures = 0
    private var stopped = 0
    private var glided: LookSpot? = null
    private var shown: LookShow? = null
    private val engine = LookRenderer(context, preferences, { shown = it }, { glided = it }, { failures++ }, { stopped++ })

    @Before
    fun start() {
        lookStampProvider = ::lookDeviceStamp
        Time.reset()
        Chip.reset()
        Log.last = null
        EGL14.width = SCREEN_WIDTH
        EGL14.height = SCREEN_HEIGHT
    }

    @After
    fun restoreStamp() {
        lookStampProvider = ::lookDeviceStamp
    }

    private fun open() {
        engine.attach(Surface(null as SurfaceTexture?))
        engine.resized(EGL14.width, EGL14.height)
    }

    private fun claimOf(
        screen: LookScreen = LookScreen.HOME,
        style: LookStyle = DARK_SILK,
        page: LookPage = pageOf(screen),
    ): LookClaim {
        val spot = style.choice.pattern.spotOn(screen)!!
        return LookClaim(
            LookRequest(spot.picture, style.choice, style.tokens, FROM, TO, spot.lower),
            LookFit(spot, 0f, FROM, TO),
            stays = true,
            motion = motion,
            page = page,
        )
    }

    private fun show(claim: LookClaim, goesOn: Boolean = false) =
        engine.show(LookShow(claim), isRtl = false, goesOn = goesOn)

    private fun warm(style: LookStyle = DARK_SILK, page: LookPage = HOME_PAGE, isSmall: Boolean = false): Boolean? {
        var ready: Boolean? = null
        engine.warmLive(style, page, hasColumn = true, isSmall = isSmall) { ready = it }
        Time.run(100)
        return ready
    }

    private fun assertFine() {
        assertEquals("it gave up", 0, failures)
        assertEquals("pictures with nothing drawn", 0, Chip.black)
    }

    @Test
    fun `warm up prepares every live look and releases cleanly`() {
        for (pattern in listOf(LookPattern.SILK, LookPattern.RIBBED, LookPattern.GLOW, LookPattern.FLOW, LookPattern.RINGS)) {
            val style = LookStyle(LookChoice(pattern), DARK, FROM, TO)
            val renderer = LookRenderer(context, preferences, { shown = it }, { glided = it }, { failures++ }, { stopped++ })
            var ready: Boolean? = null
            renderer.warmLive(style, HOME_PAGE, hasColumn = true, isSmall = false) { ready = it }
            Time.run(200)
            assertEquals("$pattern warmed up", true, ready)
            assertTrue("$pattern marked ready", renderer.isLiveReady(pattern))

            val home = claimOf(LookScreen.HOME, style, HOME_PAGE)
            shown = null
            val beforePictures = Chip.pictures
            val beforeDraws = Chip.drawsOnSurface
            renderer.attach(Surface(null as SurfaceTexture?))
            renderer.resized(EGL14.width, EGL14.height)
            renderer.show(LookShow(home), isRtl = false, goesOn = false)
            Time.run(200)
            assertSame("$pattern shown on surface", home, shown?.claim)
            assertTrue("$pattern drew frames", Chip.pictures > beforePictures)
            assertTrue("$pattern rendered shaders on surface", Chip.drawsOnSurface > beforeDraws)
            assertFine()

            renderer.release()
            Time.run(50)
            assertTrue("$pattern textures released", Chip.textures.isEmpty())
            assertTrue("$pattern programs released", Chip.programs.isEmpty())
            assertTrue("$pattern framebuffers released", Chip.framebuffers.isEmpty())
        }
    }

    @Test
    fun `warm up fails cleanly when the chip is full and leaves nothing behind`() {
        Chip.isFull = { it == 480 }
        assertEquals(false, warm(DARK_SILK))
        assertFalse(engine.isLiveReady(LookPattern.SILK))
        assertTrue("no textures leaked", Chip.textures.isEmpty())
        assertTrue("no buffers leaked", Chip.buffers.isEmpty())
        assertTrue("no VAOs leaked", Chip.lists.isEmpty())
        assertTrue("no programs leaked", Chip.programs.isEmpty())
        assertTrue("no framebuffers leaked", Chip.framebuffers.isEmpty())
        assertFine()
    }

    @Test
    fun `a superseded warm up stops cleanly and releases its resources`() {
        var firstReady: Boolean? = null
        var secondReady: Boolean? = null
        engine.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { firstReady = it }
        engine.warmLive(DARK_RIBBED, HOME_PAGE, hasColumn = true, isSmall = false) { secondReady = it }
        Time.run(200)
        assertEquals(false, firstReady)
        assertEquals(true, secondReady)
        assertTrue(engine.isLiveReady(LookPattern.RIBBED))
        assertFalse(engine.isLiveReady(LookPattern.SILK))

        val programsWithSwitch = Chip.programs.size
        val texturesWithSwitch = Chip.textures.size
        engine.release()
        Time.run(50)
        assertTrue(Chip.textures.isEmpty() && Chip.programs.isEmpty())

        // Compare against a fresh single Ribbed warm-up: no resources left behind from aborted Silk.
        val fresh = LookRenderer(context, preferences, { shown = it }, { glided = it }, { failures++ })
        var freshReady: Boolean? = null
        fresh.warmLive(DARK_RIBBED, HOME_PAGE, hasColumn = true, isSmall = false) { freshReady = it }
        Time.run(200)
        assertEquals(true, freshReady)
        assertEquals(Chip.programs.size, programsWithSwitch)
        assertEquals(Chip.textures.size, texturesWithSwitch)
        fresh.release()
        assertFine()
    }

    @Test
    fun `stand, move, and directional go complete cleanly without black frames`() {
        assertEquals(true, warm(DARK_SILK))
        val home = claimOf(LookScreen.HOME, DARK_SILK, HOME_PAGE)
        open()
        show(home)
        Time.run(200)
        assertSame(home, shown?.claim)
        val afterStand = Chip.pictures
        assertTrue("drew initial frames", afterStand >= 2)

        engine.move(true)
        Time.run(300)
        val afterMove = Chip.pictures
        assertTrue("kept drawing while moving", afterMove > afterStand + 5)

        engine.move(false)
        Time.run(300)
        val atRest = Chip.pictures
        Time.run(300)
        assertEquals("stopped drawing when movement turned off at rest", atRest, Chip.pictures)

        // A page change runs to completion even while idle movement is paused.
        val listsSpot = LookPattern.SILK.spotOn(LookScreen.LISTS)!!
        glided = null
        engine.liveGo(DARK_SILK, listsSpot, HOME_PAGE, LISTS_PAGE, hasColumn = true)
        Time.run(3500)
        assertSame("notified arrival after transition settled", listsSpot, glided)
        assertTrue("drew transition frames", Chip.pictures > atRest + 20)
        assertFine()
    }

    @Test
    fun `surface detach frees offscreen targets and reattach resumes without rebuilding programs`() {
        assertEquals(true, warm(DARK_RIBBED))
        val home = claimOf(LookScreen.HOME, DARK_RIBBED, HOME_PAGE)
        open()
        show(home)
        Time.run(200)
        assertSame(home, shown?.claim)
        val programsBefore = Chip.programs.size
        val fbosBefore = Chip.framebuffers.size
        val texturesBefore = Chip.textures.size
        assertTrue(programsBefore > 0 && fbosBefore > 0)

        engine.detach()
        Time.run(100)
        assertEquals("offscreen FBOs released on detach", 0, Chip.framebuffers.size)
        assertTrue("offscreen textures released on detach", Chip.textures.size < texturesBefore)
        assertEquals("programs kept warm across detach", programsBefore, Chip.programs.size)

        shown = null
        open()
        show(home)
        Time.run(200)
        assertSame(home, shown?.claim)
        assertEquals("no shader rebuild on reattach", programsBefore, Chip.programs.size)
        assertEquals("offscreen FBOs restored on draw", fbosBefore, Chip.framebuffers.size)

        val liveSpot = LookPattern.RIBBED.spotOn(LookScreen.LIVE)!!
        engine.liveGo(DARK_RIBBED, liveSpot, HOME_PAGE, LIVE_PAGE, hasColumn = true)
        Time.run(3000)
        assertSame(liveSpot, glided)
        assertFine()
    }

    @Test
    fun `theme change and film tint update the color table without rebuilding programs`() {
        assertEquals(true, warm(DARK_SILK))
        val darkHome = claimOf(LookScreen.HOME, DARK_SILK, HOME_PAGE)
        open()
        show(darkHome)
        Time.run(200)
        val programs = Chip.programs.size
        val darkLut = Chip.lutHash
        assertNotEquals(0, darkLut)

        engine.liveTint(LookHue.RED)
        Time.run(200)
        val tintedLut = Chip.lutHash
        assertNotEquals("tint updated LUT on chip", darkLut, tintedLut)
        assertEquals("tint rebuilt no programs", programs, Chip.programs.size)

        engine.liveTint(null)
        Time.run(200)
        assertEquals("clearing tint restored original LUT", darkLut, Chip.lutHash)

        val lightHome = claimOf(LookScreen.HOME, LIGHT_SILK, HOME_PAGE)
        show(lightHome, goesOn = true)
        Time.run(200)
        assertNotEquals("theme switch updated LUT on chip", darkLut, Chip.lutHash)
        assertEquals("theme switch rebuilt no programs", programs, Chip.programs.size)
        assertFine()
    }

    @Test
    fun `memory trim and parking release targets or engine at the right moment`() {
        val glides = motion.glides
        glides.isAllowed = true
        val e1 = glides.engine(context)
        var ready: Boolean? = null
        e1.warmLive(DARK_RIBBED, HOME_PAGE, hasColumn = true, isSmall = false) { ready = it }
        Time.run(200)
        assertEquals(true, ready)
        assertTrue(e1.isLiveReady(LookPattern.RIBBED))
        assertTrue(Chip.framebuffers.isNotEmpty())

        // Unparked non-critical trim releases offscreen targets when nothing is shown, keeping the engine.
        glides.trim(critical = false)
        Time.run(100)
        assertSame(e1, glides.engine(context))
        assertEquals("offscreen targets trimmed while hidden", 0, Chip.framebuffers.size)
        assertTrue("static shaders stay warm", Chip.programs.isNotEmpty())

        // Parking then unparking keeps the engine; trimming while parked releases it.
        glides.park()
        assertTrue(glides.isParked)
        glides.unpark()
        assertFalse(glides.isParked)
        glides.trim(critical = false)
        Time.run(50)
        assertSame(e1, glides.engine(context))

        glides.park()
        glides.trim(critical = false)
        Time.run(50)
        assertFalse("parked engine released on memory trim", glides.isParked)
        assertTrue(Chip.textures.isEmpty() && Chip.programs.isEmpty())
        val e2 = glides.engine(context)
        assertNotEquals(e1, e2)

        // Critical memory pressure releases even an active unparked live engine.
        var ready2: Boolean? = null
        e2.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { ready2 = it }
        Time.run(200)
        assertEquals(true, ready2)
        glides.trim(critical = true)
        Time.run(50)
        assertTrue("critical trim released all GPU resources", Chip.textures.isEmpty() && Chip.programs.isEmpty())
        assertFine()
    }

    @Test
    fun `the surface waits half a second at most for the still picture`() {
        val claim = claimOf(LookScreen.HOME)
        motion.enter(claim)
        motion.show = LookShow(claim)
        claim.open = 1f
        fun msToClose(readyAfter: Long?): Long {
            claim.open = 1f
            claim.isReady = readyAfter == 0L
            val from = Time.nanos
            val job = CoroutineScope(InTime).launch { motion.close(0) }
            if (readyAfter != null && readyAfter > 0) {
                Time.run(readyAfter)
                assertEquals("nothing behind the page yet", 1f, claim.open, 0f)
                claim.isReady = true
            }
            Time.await(job)
            assertEquals(0f, claim.open, 0f)
            return (Time.nanos - from) / Time.MS
        }
        assertEquals(0, msToClose(readyAfter = 0))
        assertEquals(200, msToClose(readyAfter = 200))
        assertEquals(500, msToClose(readyAfter = null))
    }

    /** Whatever somebody does and in whatever order: it never fails and never draws a black frame. */
    @Test
    fun `any order of things goes well`() {
        val styles = listOf(DARK_SILK, LIGHT_SILK, DARK_RIBBED, LIGHT_RIBBED)
        val pages = listOf(HOME_PAGE, LISTS_PAGE, LIVE_PAGE, DETAILS_PAGE)
        for (seed in 1..25) {
            val random = Random(seed)
            var style = DARK_SILK
            var page = HOME_PAGE
            var isOpen = false
            var hasColumn = true
            val steps = ArrayList<String>()

            engine.warmLive(style, page, hasColumn, isSmall = false) {}
            Time.run(100)

            repeat(45) {
                val step = random.nextInt(10)
                steps += "$step"
                when (step) {
                    0, 1 -> {
                        if (!isOpen) open()
                        isOpen = true
                        show(claimOf(page.screen, style, page), goesOn = false)
                    }
                    2, 3, 4 -> {
                        val nextPage = pages.random(random)
                        val nextStyle = if (random.nextInt(5) == 0) style.copy(tokens = tokensOf(!style.tokens.isLight)) else style
                        hasColumn = nextPage.screen != LookScreen.DETAILS && random.nextBoolean()
                        val spot = nextStyle.choice.pattern.spotOn(nextPage.screen)!!
                        if (isOpen && engine.isLiveReady(nextStyle.choice.pattern)) {
                            engine.liveGo(nextStyle, spot, page, nextPage, hasColumn)
                        }
                        style = nextStyle
                        page = nextPage
                    }
                    5 -> engine.trim()
                    6 -> engine.liveTint(if (random.nextBoolean()) LookHue.RED else null)
                    7 -> engine.move(isOpen && random.nextBoolean())
                    8 -> if (isOpen) {
                        engine.detach()
                        isOpen = false
                    }
                    else -> {
                        style = styles.random(random)
                        engine.warmLive(style, page, hasColumn, isSmall = false) {}
                    }
                }
                Time.run(random.nextLong(500))
                if (failures > 0) throw AssertionError("seed $seed gave up after $steps", Log.last)
                assertEquals("seed $seed drew a black frame after $steps", 0, Chip.black)
            }
            if (isOpen) engine.detach()
            Time.run(100)
        }
        engine.release()
        Time.run(50)
        assertTrue("${Chip.pictures} pictures", Chip.pictures > 1000)
        assertTrue("all resources released", Chip.textures.isEmpty() && Chip.programs.isEmpty())
    }

    @Test
    fun `slow measurement writes STILL verdict, skips future claims, and re-measures after update`() {
        lookStampProvider = { lookDeviceStamp("tv/weak:12/ota1", versionCode = 10) }
        val prefs = LookPreferences(context)
        val initialMotion = LookMotion(prefs)
        assertFalse(initialMotion.mayOpenSurface(LookChoice(LookPattern.NONE)))
        assertFalse(initialMotion.mayOpenSurface(DARK_SILK.choice.copy(movement = LookMovement.STILL)))
        assertTrue(initialMotion.mayOpenSurface(DARK_SILK.choice))

        val slowRenderer = LookRenderer(context, prefs, { shown = it }, { glided = it }, { failures++ }, { stopped++ })
        var ready: Boolean? = null
        try {
            Chip.busyMs = 25L
            slowRenderer.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { ready = it }
            Time.run(200)
        } finally {
            Chip.busyMs = 0L
        }
        assertEquals(false, ready)
        assertTrue("real slow measurement recorded STILL verdict", prefs.isStill(LookPattern.SILK))
        assertFalse("in-process STILL verdict stops surface claims", initialMotion.mayOpenSurface(DARK_SILK.choice))
        slowRenderer.release()
        Time.run(50)

        // Fresh process on the same OS build + app version reads STILL without touching EGL.
        val restarted = LookPreferences(context)
        val restartedMotion = LookMotion(restarted)
        assertTrue(restarted.isStill(LookPattern.SILK))
        assertFalse("STILL verdict prevents surface claim", restartedMotion.mayOpenSurface(DARK_SILK.choice))
        assertTrue("other patterns still allowed", restartedMotion.mayOpenSurface(DARK_RIBBED.choice))

        // OS update changes fingerprint -> verdict and GL key both expire and measure again.
        lookStampProvider = { lookDeviceStamp("tv/weak:12/ota2", versionCode = 10) }
        val afterOta = LookPreferences(context)
        assertFalse(afterOta.isStill(LookPattern.SILK))
        assertTrue(LookMotion(afterOta).mayOpenSurface(DARK_SILK.choice))
        val fastRenderer = LookRenderer(context, afterOta, { shown = it }, { glided = it }, { failures++ }, { stopped++ })
        var readyAfterOta: Boolean? = null
        fastRenderer.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { readyAfterOta = it }
        Time.run(200)
        assertEquals("re-measured cleanly after OS update", true, readyAfterOta)
        assertFalse(afterOta.isStill(LookPattern.SILK))
        fastRenderer.release()
        Time.run(50)
        assertFine()
    }

    @Test
    fun `failed, benchmark-OOM, cancelled, and superseded warm ups write no STILL verdict`() {
        // 1. OOM while allocating offscreen target during warmStep.
        Chip.isFull = { it == 480 }
        assertEquals(false, warm(DARK_SILK))
        assertFalse(preferences.isStill(LookPattern.SILK))
        assertTrue("warmStep OOM stored no level or verdict", stored.keys.none { it.startsWith("still_") || it.startsWith("level_") })

        // 2. OOM inside measureAndChoose offscreen 1920x1080 benchmark (both L0 and L1 throw LookGraphicsException).
        Chip.isFull = { it == 1920 }
        assertEquals(false, warm(DARK_SILK))
        assertFalse(preferences.isStill(LookPattern.SILK))
        assertTrue("benchmark OOM stored no level or verdict", stored.keys.none { it.startsWith("still_") || it.startsWith("level_") })
        assertTrue("benchmark OOM left no GL resources", Chip.textures.isEmpty() && Chip.programs.isEmpty() && Chip.framebuffers.isEmpty())
        Chip.isFull = { false }

        // 3. Cancelled warm-up (renderer released before warm steps execute).
        val cancelled = LookRenderer(context, preferences, { shown = it }, { glided = it }, { failures++ }, { stopped++ })
        var cancelledReady: Boolean? = null
        cancelled.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { cancelledReady = it }
        cancelled.release()
        Time.run(100)
        assertNotEquals(true, cancelledReady)
        assertFalse(preferences.isStill(LookPattern.SILK))
        assertTrue("cancelled warm-up stored nothing", stored.keys.none { it.startsWith("still_") || it.startsWith("level_") })

        // 4. Superseded warm-up (switched to Ribbed before Silk finished) writes no verdict or level for Silk.
        var silkReady: Boolean? = null
        var ribbedReady: Boolean? = null
        engine.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { silkReady = it }
        engine.warmLive(DARK_RIBBED, HOME_PAGE, hasColumn = true, isSmall = false) { ribbedReady = it }
        Time.run(200)
        assertEquals(false, silkReady)
        assertEquals(true, ribbedReady)
        assertFalse(preferences.isStill(LookPattern.SILK))
        assertFalse("superseded Silk stored no GL level", "level_SILK_LIVE" in stored)
        assertFalse(preferences.isStill(LookPattern.RIBBED))
        assertFine()
    }

    @Test
    fun `same-pattern warm up on rapid page changes joins in-flight work without leaking`() {
        var firstReady: Boolean? = null
        var secondReady: Boolean? = null
        engine.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { firstReady = it }
        engine.warmLive(DARK_SILK, LISTS_PAGE, hasColumn = true, isSmall = false) { secondReady = it }
        Time.run(200)
        assertEquals(false, firstReady)
        assertEquals(true, secondReady)
        assertTrue(engine.isLiveReady(LookPattern.SILK))
        assertFalse(preferences.isStill(LookPattern.SILK))

        engine.release()
        Time.run(50)
        assertTrue(Chip.textures.isEmpty() && Chip.programs.isEmpty() && Chip.framebuffers.isEmpty())
        assertFine()
    }

    @Test
    fun `cancelling an in-flight warm up aborts queued steps cleanly and re-warming the same pattern recovers`() {
        var firstReady: Boolean? = null
        engine.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { firstReady = it }
        engine.cancelWarm(LookPattern.SILK)
        Time.run(200)
        assertEquals(false, firstReady)
        assertFalse(engine.isLiveReady(LookPattern.SILK))
        assertTrue("cancelled warm-up left no textures", Chip.textures.isEmpty())
        assertTrue("cancelled warm-up left no programs", Chip.programs.isEmpty())
        assertTrue("cancelled warm-up left no FBOs", Chip.framebuffers.isEmpty())
        assertFalse("cancelled warm-up wrote no STILL verdict", preferences.isStill(LookPattern.SILK))

        // Re-selecting the same pattern after cancel starts a fresh generation and completes.
        var retryReady: Boolean? = null
        engine.warmLive(DARK_SILK, HOME_PAGE, hasColumn = true, isSmall = false) { retryReady = it }
        Time.run(200)
        assertEquals(true, retryReady)
        assertTrue(engine.isLiveReady(LookPattern.SILK))
        engine.release()
        Time.run(50)
        assertTrue(Chip.textures.isEmpty() && Chip.programs.isEmpty() && Chip.framebuffers.isEmpty())
        assertFine()
    }

    @Test
    fun `fading LookShow waits for reveal while instant LookShow opens immediately on shown`() {
        val fadingClaim = claimOf(LookScreen.HOME)
        motion.enter(fadingClaim)
        val fadingShow = LookShow(fadingClaim, fadesIn = true)
        motion.show = fadingShow
        motion.shown(fadingShow)
        assertTrue("surface marked presented", fadingShow.isPresented)
        assertEquals("fading reveal keeps open at 0 until animated", 0f, fadingClaim.open, 0f)
        motion.revealed(fadingShow)
        assertEquals("revealed opens surface to 1", 1f, fadingClaim.open, 0f)

        val instantClaim = claimOf(LookScreen.LIVE)
        motion.enter(instantClaim)
        val instantShow = LookShow(instantClaim, fadesIn = false)
        motion.show = instantShow
        motion.shown(instantShow)
        assertTrue(instantShow.isPresented)
        assertEquals("instant reveal opens surface immediately", 1f, instantClaim.open, 0f)
    }

    private companion object {
        const val FROM = 148
        const val TO = 596
        val DARK_SILK = LookStyle(LookChoice(LookPattern.SILK), DARK, FROM, TO)
        val LIGHT_SILK = DARK_SILK.copy(tokens = tokensOf(isLight = true))
        val DARK_RIBBED = LookStyle(LookChoice(LookPattern.RIBBED), DARK, FROM, TO)
        val LIGHT_RIBBED = DARK_RIBBED.copy(tokens = tokensOf(isLight = true))

        val HOME_PAGE = pageOf(LookScreen.HOME, id = 0, place = 1, originY = 260f)
        val LISTS_PAGE = pageOf(LookScreen.LISTS, id = 1, place = 4, originY = 542f)
        val LIVE_PAGE = pageOf(LookScreen.LIVE, id = 2, place = 2, originY = 358f)
        val DETAILS_PAGE = pageOf(LookScreen.DETAILS, id = 3, place = 9, originY = 330f)

        fun pageOf(screen: LookScreen, id: Int = screen.ordinal, place: Int = screen.ordinal, originY: Float = 400f) =
            LookPage(screen = screen, id = id, place = place, originY = originY)
    }
}
