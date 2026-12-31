package tv.own.owntv.ui.look

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
 * The life of the moving picture: what is on the graphics chip when, and what is on the screen. Everything is real but the
 * chip, the clock and the queues, see [OnFakeChip]. So this says nothing about how it looks or how fast it is.
 */
@RunWith(OnFakeChip::class)
class LookLifeTest {
    private val stored = HashMap<String, Any?>()
    // On this chip that is another class, see OnFakeChip.
    private val context = (tv.own.owntv.ui.look.fake.Context(Stored(stored)) as Any) as Context
    private val preferences = LookPreferences(context)
    private val motion = LookMotion(preferences)
    private var failures = 0
    private var glided: LookSpot? = null
    private var shown: LookShow? = null
    private val engine = LookRenderer(context, preferences, { shown = it }, { glided = it }, { failures++ })

    @Before
    fun start() {
        Time.reset()
        Chip.reset()
        EGL14.width = LookPattern.SILK.bufferWidth(isSmall = false)
        EGL14.height = LookPattern.SILK.bufferHeight(isSmall = false)
    }

    private fun open() {
        engine.attach(Surface(null as SurfaceTexture?))
        engine.resized(EGL14.width, EGL14.height)
    }

    private fun claimOf(spot: LookSpot, style: LookStyle = DARK_SILK, stays: Boolean = true) =
        LookClaim(LookRequest(spot.picture, style.choice, style.tokens, FROM, TO, spot.lower), LookFit(spot, 0f, FROM, TO), stays, motion)

    private fun keep(claim: LookClaim) = engine.keep(sceneOf(claim), claim.fit)

    private fun show(claim: LookClaim) = engine.show(LookShow(claim, isSmall = false), isRtl = false, goesOn = false)

    private fun load(style: LookStyle = DARK_SILK): Boolean? {
        var isLoaded: Boolean? = null
        engine.load(kitOf(style)) { isLoaded = it }
        Time.run(100)
        return isLoaded
    }

    private fun assertFine() {
        assertEquals("it gave up", 0, failures)
        assertEquals("pictures with nothing in them", 0, Chip.black)
    }

    @Test
    fun `little memory leaves the scene that is still on the surface`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        engine.move(true)
        Time.run(1000)
        assertSame(home, shown?.claim)

        // The next screen is there, and the surface has the last one until it goes.
        val lists = claimOf(LISTS)
        engine.move(false)
        engine.trim(LISTS)
        val before = Chip.pictures
        Time.run(1000)
        assertFine()
        assertTrue("it came to rest slowly", Chip.pictures > before + 3)
        assertFalse(engine.hasScene(home))

        keep(lists)
        show(lists)
        Time.run(200)
        assertSame(lists, shown?.claim)
        val both = Chip.textures.size
        engine.trim(LISTS)
        Time.run(200)
        assertEquals("now the last one can go", both - 1, Chip.textures.size)
        assertFine()
    }

    @Test
    fun `the hue of a title is there when the theme changed under its page`() {
        val light = claimOf(HOME, LIGHT_SILK)
        val hue = huesOf(LIGHT_SILK)
        // What it has to be: the same look with the same hue, and nothing before it.
        open()
        keep(light)
        show(light)
        Time.run(100)
        val own = Chip.colors
        engine.tint(LIGHT_SILK, paintOf(LIGHT_SILK), hue)
        Time.run(2000)
        val wanted = Chip.colors
        assertNotEquals(own, wanted)

        val dark = claimOf(HOME)
        engine.tint(LIGHT_SILK, paintOf(LIGHT_SILK), null)
        keep(dark)
        show(dark)
        Time.run(100)
        engine.tint(DARK_SILK, paintOf(DARK_SILK), huesOf(DARK_SILK))
        engine.move(true)
        Time.run(2000)
        val before = Chip.colors
        // It is still coming to rest when the other theme asks for its hue.
        engine.move(false)
        engine.tint(LIGHT_SILK, paintOf(LIGHT_SILK), hue)
        Time.run(1000)
        assertEquals("the old one goes on as it was", before, Chip.colors)
        keep(light)
        show(light)
        assertFine()
        Time.run(100)
        assertEquals("from its first picture on", wanted, Chip.colors)

        engine.tint(LIGHT_SILK, paintOf(LIGHT_SILK), null)
        Time.run(2000)
        assertEquals("and its own colors after the page", own, Chip.colors)
        assertFine()
    }

    @Test
    fun `no room for a hue gives the still picture and not a black one`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        Time.run(100)
        Chip.isFull = { it == LookScene.COLOR_WIDTH }
        engine.tint(DARK_SILK, paintOf(DARK_SILK), huesOf(DARK_SILK))
        Time.run(2000)
        assertEquals(1, failures)
        assertEquals(0, Chip.black)
    }

    @Test
    fun `no room to mix a hue gives the still picture and not a black one`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        Time.run(100)
        engine.tint(DARK_SILK, paintOf(DARK_SILK), huesOf(DARK_SILK))
        // The hue itself has gone over by now, and the first mix comes with the next picture.
        Time.run(0)
        Chip.isFull = { it == LookScene.COLOR_WIDTH }
        Time.run(2000)
        assertEquals(1, failures)
        assertEquals(0, Chip.black)
    }

    @Test
    fun `a poor measurement is not kept and does not outlive a change that goes well`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        Chip.busyMs = 14
        assertEquals(true, load())
        assertEquals("measured again at the next start", 0f, speed(), 0f)

        // On this chip a real picture takes nearly nothing.
        engine.glide(LISTS, 0f)
        Time.run(1000)
        assertSame(LISTS, glided)
        assertTrue("a good one is kept: ${speed()}", speed() > 0f && speed() <= 11f)
        assertFine()
    }

    private fun speed() = preferences.speedOf("SILK", "Fake ${tv.own.owntv.BuildConfig.VERSION_CODE} ${EGL14.width}x${EGL14.height}")

    @Test
    fun `a kit without room is left out and the rest goes on`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        engine.move(true)
        Time.run(100)
        val before = Chip.textures.size
        val wide = kitOf(DARK_SILK).textures.last().width
        Chip.isFull = { it == wide }
        assertEquals(false, load())
        assertFalse(engine.canGlide(DARK_SILK, HOME, LISTS))
        assertEquals("nothing of it stays", before, Chip.textures.size)
        Time.run(500)
        assertFine()
    }

    @Test
    fun `a kit that is overtaken by the next one leaves nothing behind`() {
        assertEquals(true, load(LIGHT_SILK))
        val one = Triple(Chip.textures.size, Chip.buffers.size, Chip.lists.size)
        engine.load(kitOf(DARK_SILK)) { throw AssertionError("nobody waits for this one") }
        assertEquals(true, load(LIGHT_SILK))
        assertEquals(one, Triple(Chip.textures.size, Chip.buffers.size, Chip.lists.size))
        assertFine()
    }

    @Test
    fun `a surface that comes back finds everything on the chip`() {
        val home = claimOf(HOME)
        open()
        keep(home)
        show(home)
        load()
        engine.detach()
        val before = Chip.uploaded
        shown = null
        open()
        show(home)
        Time.run(200)
        assertSame(home, shown?.claim)
        engine.glide(LISTS, 0f)
        Time.run(1000)
        assertSame(LISTS, glided)
        assertEquals("nothing was handed over", before, Chip.uploaded)
        assertFine()
    }

    @Test
    fun `a look that stands still keeps its engine when somebody is back from the player`() {
        val glides = motion.glides
        glides.isAllowed = true
        val claim = claimOf(HOME, stays = false)
        motion.enter(claim)
        claim.isReady = true
        await { glides.settle(context, claim, 0) }
        val engine = glides.engine(context)
        assertTrue(engine.canGlide(DARK_SILK, HOME, LISTS))

        glides.park()
        assertTrue(glides.isParked)
        glides.unpark()
        await { glides.settle(context, claim, 0) }
        assertFalse("the time it is kept for is not running any more", glides.isParked)
        glides.trim()
        assertSame(engine, glides.engine(context))
        assertTrue(engine.canGlide(DARK_SILK, HOME, LISTS))

        glides.park()
        glides.trim()
        assertFalse("but while the player is there memory goes first", glides.isParked)
        assertNotEquals(engine, glides.engine(context))
    }

    @Test
    fun `the surface waits half a second at most for the still picture`() {
        val claim = claimOf(HOME)
        motion.enter(claim)
        motion.show = LookShow(claim, isSmall = false)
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

    /** Whatever somebody does and in whatever order: it never stops and no picture misses anything. */
    @Test
    fun `any order of things goes well`() {
        for (seed in 1..30) {
            val random = Random(seed)
            var claim = claimOf(HOME)
            var isOpen = false
            var isUp = false
            val steps = ArrayList<String>()
            fun up() {
                if (!isOpen) open()
                isOpen = true
                if (!engine.hasScene(claim)) keep(claim)
                show(claim)
                isUp = true
            }
            repeat(60) {
                val step = random.nextInt(10)
                steps += "$step"
                when (step) {
                    0, 1 -> up()
                    // Another screen, sometimes in the other theme. The surface stays as it is until it can go there.
                    2, 3, 4 -> {
                        val style = if (random.nextInt(4) == 0) (if (claim.style == DARK_SILK) LIGHT_SILK else DARK_SILK) else claim.style
                        val next = claimOf(SPOTS.random(random), style)
                        val canGo = isUp && next.style == claim.style && engine.canGlide(style, claim.fit.spot, next.fit.spot)
                        claim = next
                        isUp = canGo
                        if (canGo) engine.glide(next.fit.spot, random.nextFloat())
                        steps += "to ${SPOTS.indexOf(next.fit.spot)} ${if (style == DARK_SILK) "dark" else "light"}"
                    }
                    5 -> engine.trim(claim.fit.spot)
                    6 -> engine.tint(claim.style, paintOf(claim.style), if (random.nextBoolean()) huesOf(claim.style) else null)
                    7 -> engine.move(isUp && random.nextBoolean())
                    8 -> if (isOpen) {
                        engine.detach()
                        isOpen = false
                        isUp = false
                    }
                    // As in LookGlides.settle: once the screen has what it needs itself.
                    else -> {
                        up()
                        engine.load(kitOf(claim.style)) {}
                    }
                }
                Time.run(random.nextLong(700))
                if (failures > 0) throw AssertionError("seed $seed gave up after $steps", Log.last)
                assertEquals("seed $seed was black after $steps", 0, Chip.black)
            }
            engine.detach()
            Time.run(100)
        }
        assertTrue("${Chip.pictures} pictures", Chip.pictures > 5000)
    }

    private fun await(work: suspend () -> Unit) {
        val job: Job = CoroutineScope(InTime).launch { work() }
        Time.await(job)
        Time.run(100)
    }

    private companion object {
        const val FROM = 148
        const val TO = 596
        val DARK_SILK = LookStyle(LookChoice(LookPattern.SILK), DARK, FROM, TO)
        val LIGHT_SILK = DARK_SILK.copy(tokens = tokensOf(isLight = true))
        val HOME = LookPattern.SILK.spotOn(LookScreen.HOME)!!
        val LISTS = LookPattern.SILK.spotOn(LookScreen.LISTS)!!
        val SPOTS = LookPattern.SILK.glideSpots

        // Making one takes a while, and it is only read.
        private val paints = HashMap<LookStyle, LookPaint>()
        private val hues = HashMap<LookStyle, IntArray>()
        private val kits = HashMap<LookStyle, LookKit>()
        private val scenes = HashMap<LookRequest, LookScene>()

        fun paintOf(style: LookStyle) = paints.getOrPut(style) { LookPaint.of(style.choice, style.tokens, ::asset) }
        fun huesOf(style: LookStyle) = hues.getOrPut(style) { LookPaint.colorsOf(style.choice.tinted(LookHue.RED, style.tokens)!!, style.tokens) }
        fun kitOf(style: LookStyle) = kits.getOrPut(style) { LookKit.make(style, paintOf(style), ::asset) {} }
        fun sceneOf(claim: LookClaim) = scenes.getOrPut(claim.request) { LookScene.make(claim.request, false, ::asset, paintOf(claim.style)) {}!! }
    }
}
