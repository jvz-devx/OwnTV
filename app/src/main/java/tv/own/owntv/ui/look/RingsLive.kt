package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import tv.own.owntv.R

/*
 * Live OpenGL ES 3.0 renderer for the approved Rings background (Step A: background + column panel under window).
 *
 * Level 0 (FULL, Shield class): direct 1920x1080 rendering with NF=2, NG=112 band mesh (2,240 tris/disc),
 *   trilinear mipmapped disc texture, 0 target switches.
 * Level 1 (LIGHT / LIGHT_HALF, Mali-G31 class): 1280x720 RGBA8 target with NF=2, NG=72 band mesh
 *   (1,440 tris/disc), bilinear-nearest-mip disc texture, scissored full-screen blit, 1 target switch.
 *
 * Runs solely on LookThread. Zero heap allocations inside draw().
 */
internal class RingsLive(
    private val app: Context,
    private val chip: LookChip,
    private val preferences: LookPreferences,
    initialStyle: LookStyle,
) : LookLive {

    override val pattern: LookPattern = LookPattern.RINGS
    override var level: LookLevel = LookLevel.STILL
        private set
    override var isWarm: Boolean = false
        private set
    override val isChanging: Boolean get() = state.isChanging || pendingColorChoice != null
    override val wantsHalfRate: Boolean get() = tracker.isHalfRate || state.atRest
    override val drawsColumn: Boolean get() = true
    override val warmSteps: Int = WARM_STEPS

    private val state = RingsState()
    override val lean get() = state.lean
    private val colorSlots = RingsColorSlots()
    private val slotHold = RingsSlotHold { state.isSlotHeld(it) }
    private val noHold = RingsSlotHold { false }
    private var tracker = LookQualityTracker(LookLevel.STILL)
    private var style: LookStyle = initialStyle
    private var tintHue: LookHue? = null
    private var device: String = ""
    private var cachedLevel: LookLevel? = null
    private var activePage: LookPage = LookPage(LookScreen.HOME)
    private var currentSlot: Int = 0
    private var pendingColorChoice: LookChoice? = null
    private var pendingColorWave: Boolean = false

    // Kept CPU scratch buffers (zero heap allocations inside draw()).
    private val slotDirect: ByteBuffer = ByteBuffer.allocateDirect(RingsLut.SLOT_SIZE * 4).order(ByteOrder.nativeOrder())
    private val slotIntBuf: IntBuffer = slotDirect.asIntBuffer()
    private val tmpIds = IntArray(4)
    private val box = IntArray(4)
    private val dot = FloatArray(6)
    private val inkRgb = floatArrayOf(0.32f, 0.86f, 0.78f)
    private val deepRgb = floatArrayOf(0.10f, 0.20f, 0.40f)
    private val scratchPigments = RingsPigments()
    private val scratchRow = IntArray(RingsLut.WIDTH)
    private val scratchSv = DoubleArray(15)
    private val scratchSm = DoubleArray(15)

    // Static GL geometry & textures (kept across video playback while EGL context stays parked).
    private var emptyVao = 0
    private var mesh0Vao = 0
    private var mesh0Vbo = 0
    private var mesh0Ebo = 0
    private var mesh0Indices = 0
    private var mesh1Vao = 0
    private var mesh1Vbo = 0
    private var mesh1Ebo = 0
    private var mesh1Indices = 0
    private var discTex = 0
    private var paperTex = 0
    private var colorTex = 0

    // Dynamic offscreen FBO for Level 1 (released when video covers screen via releaseTargets()).
    private var lightTarget: GlTarget? = null

    // Linked programs and cached uniform locations.
    private var pMain = 0
    private var uMainB0 = -1
    private var uMainB1 = -1
    private var uMainB2 = -1
    private var uMainStand = -1
    private var uMainPose = -1
    private var uMainReach = -1
    private var uMainLamp = -1
    private var uMainHot = -1
    private var uMainCalm = -1
    private var uMainCalmBy = -1
    private var uMainGlint = -1
    private var uMainFoot = -1
    private var uMainView = -1
    private var uMainTurn = -1
    private var uMainFilm = -1
    private var uMainFine = -1
    private var uMainCut = -1
    private var uMainRows = -1
    private var uMainCover = -1

    private var pChange = 0
    private var uChgB0 = -1
    private var uChgB1 = -1
    private var uChgB2 = -1
    private var uChgStand = -1
    private var uChgPose = -1
    private var uChgReach = -1
    private var uChgLamp = -1
    private var uChgHot = -1
    private var uChgCalm = -1
    private var uChgCalmBy = -1
    private var uChgGlint = -1
    private var uChgFoot = -1
    private var uChgView = -1
    private var uChgTurn = -1
    private var uChgFilm = -1
    private var uChgFine = -1
    private var uChgCut = -1
    private var uChgRows = -1
    private var uChgCover = -1
    private var uChgLag = -1

    private var pSpark = 0
    private var uSparkBx = -1
    private var uSparkSide = -1
    private var uSparkAt = -1
    private var uSparkInk = -1
    private var uSparkCore = -1

    private var pPanel = 0
    private var uPanelColX = -1
    private var uPanelSide = -1
    private var uPanelCol = -1

    private var pBlit = 0

    // ---- Incremental warm-up --------------------------------------------------------------------------------

    override fun warmStep(step: Int) {
        when (step) {
            0 -> {
                device = chip.deviceOf(SCREEN_WIDTH, SCREEN_HEIGHT)
                cachedLevel = preferences.levelOf(PREF_KEY, device)
                if (cachedLevel != LookLevel.STILL) buildStaticGeometry()
            }
            1 -> {
                if (cachedLevel == LookLevel.STILL) return
                linkPrograms()
            }
            2 -> {
                if (cachedLevel == LookLevel.STILL) return
                buildDiscTexture()
            }
            3 -> {
                if (cachedLevel == LookLevel.STILL) return
                buildPaperTexture()
            }
            4 -> {
                if (cachedLevel == LookLevel.STILL) return
                buildColorTexture()
            }
            5 -> {
                if (cachedLevel == LookLevel.STILL) return
                if (cachedLevel == null || cachedLevel?.isLight == true) {
                    ensureLightTarget()
                }
                setDiscFilter(isLight = cachedLevel?.isLight == true)
                rehearsePrograms()
            }
        }
    }

    override fun finishWarm(preferences: LookPreferences, isSmall: Boolean): Boolean {
        if (isSmall) {
            level = LookLevel.STILL
            tracker = LookQualityTracker(LookLevel.STILL)
            isWarm = true
            return false
        }
        val stored = preferences.levelOf(PREF_KEY, device)
        cachedLevel = stored

        val chosen = stored ?: measureAndChoose(preferences)
        level = chosen
        tracker = LookQualityTracker(chosen, RINGS_FULL_BUDGET_MS)
        if (chosen == LookLevel.STILL) {
            releaseTargets()
            isWarm = true
            return false
        }

        if (chosen.isLight) {
            if (pBlit == 0) linkBlitProgram()
            setDiscFilter(isLight = true)
            ensureLightTarget()
        } else {
            releaseTargets()
            setDiscFilter(isLight = false)
        }
        stand(activePage, hasColumn = false)
        isWarm = true
        return true
    }

    private fun measureAndChoose(preferences: LookPreferences): LookLevel {
        var ms0 = Float.MAX_VALUE
        var ms1 = Float.MAX_VALUE

        // Heaviest normal change frame: Menu Down at ~0.167 s with both old leaving and main wheel large.
        val from = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val to = LookPage(LookScreen.LISTS, id = 1, place = 2, originY = 420f)

        fun setupHeavyFrame() {
            state.stand(from, style.tokens.isLight, style.choice.strength, hasColumn = true, slot = currentSlot, moving = true)
            state.go(from, to, style.tokens.isLight, style.choice.strength, hasColumn = true, targetSlot = currentSlot)
            repeat(10) { state.step(1f / 60f, moving = true) }
        }

        setDiscFilter(isLight = false)
        setupHeavyFrame()
        ms0 = try {
            GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLight = false, targetFbo = fbo)
            }
        } catch (e: LookGraphicsException) {
            Log.w(LOOK_TAG, "rings level 0 benchmark failed", e)
            chip.forgetErrors()
            Float.MAX_VALUE
        }
        Log.i(LOOK_TAG, "rings level 0 measured: $ms0 ms")

        if (ms0 > RINGS_FULL_BUDGET_MS) {
            if (pBlit == 0) linkBlitProgram()
            setDiscFilter(isLight = true)
            ensureLightTarget()
            setupHeavyFrame()
            ms1 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLight = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "rings level 1 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "rings level 1 measured: $ms1 ms")
        }

        val chosen = LookLevel.choose(
            level0Ms = ms0,
            level1Ms = ms1,
            hasFloatTargets = true,
            isSmall = false,
            fullNeedsFloat = false,
            lightNeedsFloat = false,
            fullBudgetMs = RINGS_FULL_BUDGET_MS,
        )
        val measured = chosen != LookLevel.STILL || (ms1 > 0f && ms1 < Float.MAX_VALUE)
        if (measured) preferences.keepLevel(pattern, PREF_KEY, device, chosen)
        Log.i(LOOK_TAG, "rings level chosen: $chosen (measured=$measured)")
        return chosen
    }

    // ---- Style, tint & page events --------------------------------------------------------------------------

    override fun updateStyle(style: LookStyle) {
        if (this.style == style) return
        val appearanceChanged = this.style.choice != style.choice || this.style.tokens != style.tokens
        this.style = style
        if (colorTex == 0 || !appearanceChanged) return
        val choice = effectiveChoice()
        refreshSparkColors(choice)
        val slot = slotNow(choice, slotHold)
        currentSlot = slot
        pendingColorChoice = null
        state.changeStyle(style.tokens.isLight, style.choice.strength, slot)
    }

    override fun setColumn(hasColumn: Boolean) {
        state.setColumn(hasColumn)
    }

    override fun setTint(hue: LookHue?) {
        if (tintHue == hue) return
        tintHue = hue
        if (colorTex == 0) return
        val choice = effectiveChoice()
        refreshSparkColors(choice)
        val wave = hue == null
        val existing = colorSlots.want(choice, style.tokens)
        if (existing >= 0) {
            currentSlot = existing
            pendingColorChoice = null
            state.applyTintSlot(existing, wave)
        } else {
            pendingColorChoice = choice
            pendingColorWave = wave
        }
    }

    override fun stand(page: LookPage, hasColumn: Boolean) {
        activePage = page
        if (colorTex == 0) return
        val choice = effectiveChoice()
        refreshSparkColors(choice)
        val slot = slotNow(choice, slotHold)
        currentSlot = slot
        pendingColorChoice = null
        state.stand(page, style.tokens.isLight, style.choice.strength, hasColumn, slot, moving = false)
    }

    override fun go(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        activePage = to
        if (colorTex == 0) return
        val choice = effectiveChoice()
        refreshSparkColors(choice)
        val existing = colorSlots.want(choice, style.tokens)
        if (existing >= 0) {
            currentSlot = existing
            pendingColorChoice = null
        } else {
            pendingColorChoice = choice
            pendingColorWave = from?.screen == LookScreen.DETAILS && to.screen != LookScreen.DETAILS
        }
        state.go(from, to, style.tokens.isLight, style.choice.strength, hasColumn, targetSlot = existing)
    }

    override fun tookFrame(ms: Float) {
        tracker.took(ms)
    }

    override fun endChange(preferences: LookPreferences): Boolean {
        if (!tracker.endChange()) return false
        val next = tracker.level
        Log.i(LOOK_TAG, "rings quality lowered: $level -> $next")
        level = next
        preferences.keepLevel(pattern, PREF_KEY, device, next)
        if (next == LookLevel.STILL) {
            releaseTargets()
            return true
        }
        if (next.isLight) {
            if (pBlit == 0) linkBlitProgram()
            setDiscFilter(isLight = true)
            ensureLightTarget()
        }
        return true
    }

    // ---- Per-frame rendering (zero allocation) --------------------------------------------------------------

    override fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean) {
        if (level == LookLevel.STILL) return
        if (level.isLight && lightTarget == null) ensureLightTarget()

        if (pendingColorChoice != null) {
            val finished = colorSlots.work(LUT_ROWS_PER_FRAME, slotHold)
            if (finished >= 0) {
                uploadColorSlot(finished, colorSlots.bits)
                currentSlot = finished
                pendingColorChoice = null
                state.applyTintSlot(finished, pendingColorWave)
            }
        }

        val dt = dtSec.coerceIn(0f, 0.05f)
        if (moving || state.isChanging) {
            state.step(dt, moving)
        }

        renderFrame(width, height, isRtl, level.isLight)
    }

    private fun renderFrame(
        width: Int,
        height: Int,
        isRtl: Boolean,
        isLight: Boolean,
        targetFbo: Int = 0,
    ) {
        if (isLight) {
            renderLight(width, height, isRtl, targetFbo)
        } else {
            renderFull(width, height, isRtl, targetFbo)
        }
    }

    private fun renderFull(width: Int, height: Int, isRtl: Boolean, targetFbo: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GlLive.clearArgb(style.tokens.page)

        val side = if (isRtl) -1f else 1f
        drawColumnPanel(side)
        drawActiveDiscs(dev = 1f, isRtl = isRtl, vao = mesh0Vao, indexCount = mesh0Indices)
        drawSparkIfActive(side)

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderLight(width: Int, height: Int, isRtl: Boolean, targetFbo: Int) {
        val half = lightTarget
        val hasDiscs = half != null && state.boundingBox(box)

        if (hasDiscs) {
            // Full clear without scissor lets Mali-G31 discard tile memory instead of reading old pixels.
            half!!.bind()
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glClearColor(0f, 0f, 0f, 0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            drawActiveDiscs(dev = SCREEN_HEIGHT.toFloat() / LIGHT_HEIGHT, isRtl = isRtl, vao = mesh1Vao, indexCount = mesh1Indices)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GlLive.clearArgb(style.tokens.page)

        val side = if (isRtl) -1f else 1f
        drawColumnPanel(side)

        if (hasDiscs) {
            val sx0 = (box[0] * width / SCREEN_WIDTH).coerceIn(0, width)
            val sx1 = ((box[2] * width + SCREEN_WIDTH - 1) / SCREEN_WIDTH).coerceIn(sx0, width)
            val sy0 = (box[1] * height / SCREEN_HEIGHT).coerceIn(0, height)
            val sy1 = ((box[3] * height + SCREEN_HEIGHT - 1) / SCREEN_HEIGHT).coerceIn(sy0, height)
            val glW = sx1 - sx0
            val glH = sy1 - sy0
            if (glW > 0 && glH > 0) {
                val glX = if (isRtl) width - sx1 else sx0
                val glY = height - sy1
                GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
                GLES30.glScissor(glX, glY, glW, glH)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glUseProgram(pBlit)
                GlLive.bindTex(0, half!!.texture)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            }
        }

        drawSparkIfActive(side)

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawColumnPanel(side: Float) {
        val panAlpha = state.pan.coerceIn(0f, 1f)
        val colFrom = style.columnFrom.toFloat()
        val colTo = style.columnTo.toFloat()
        if (panAlpha <= 0.002f || colTo <= colFrom) return
        val pArgb = style.tokens.panel
        val pr = (pArgb shr 16 and 255) / 255f
        val pg = (pArgb shr 8 and 255) / 255f
        val pb = (pArgb and 255) / 255f
        if (panAlpha >= 0.998f) {
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUseProgram(pPanel)
            GLES30.glUniform2f(uPanelColX, colFrom, colTo)
            GLES30.glUniform1f(uPanelSide, side)
            GLES30.glUniform4f(uPanelCol, pr, pg, pb, 1f)
        } else {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glUseProgram(pPanel)
            GLES30.glUniform2f(uPanelColX, colFrom, colTo)
            GLES30.glUniform1f(uPanelSide, side)
            GLES30.glUniform4f(uPanelCol, pr * panAlpha, pg * panAlpha, pb * panAlpha, panAlpha)
        }
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
    }

    private fun drawActiveDiscs(dev: Float, isRtl: Boolean, vao: Int, indexCount: Int) {
        val hasOlder = state.older.on && state.older.much > 0.003
        val hasOld = state.old.on && state.old.much > 0.003
        val hasMain = state.main.on && state.main.much > 0.003
        if (!hasOlder && !hasOld && !hasMain) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GlLive.bindTex(0, discTex)
        GlLive.bindTex(1, paperTex)
        GlLive.bindTex(2, colorTex)
        GLES30.glBindVertexArray(vao)

        if (hasOlder) drawDisc(state.older, dev, isRtl, indexCount)
        if (hasOld) drawDisc(state.old, dev, isRtl, indexCount)
        if (hasMain) drawDisc(state.main, dev, isRtl, indexCount)
    }

    private fun drawDisc(disc: RingsDisc, dev: Float, isRtl: Boolean, indexCount: Int) {
        state.fillDiscUniforms(disc, dev, COVER, isRtl)
        if (state.useChangeProgram) uploadChangeUniforms() else uploadMainUniforms()
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun drawSparkIfActive(side: Float) {
        state.sparkDot(dot)
        val a = dot[3]
        if (a <= 0.01f) return
        val light = style.tokens.isLight
        val x = dot[0]
        val y = dot[1]
        val r = dot[2]
        val dx = dot[4]
        val dy = dot[5]

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(pSpark)
        GlLive.bindTex(0, paperTex)
        GLES30.glUniform4f(uSparkBx, x - 56f, y - 56f, 112f, 112f)
        GLES30.glUniform1f(uSparkSide, side)
        GLES30.glUniform4f(uSparkAt, x, y, dx, dy)
        if (light) {
            GLES30.glUniform4f(uSparkInk, deepRgb[0], deepRgb[1], deepRgb[2], 0.55f * a)
            GLES30.glUniform4f(uSparkCore, deepRgb[0], deepRgb[1], deepRgb[2], r * 1.5f + 1f)
        } else {
            GLES30.glUniform4f(uSparkInk, inkRgb[0], inkRgb[1], inkRgb[2], 0.80f * a)
            GLES30.glUniform4f(uSparkCore, 0.97f, 1.0f, 0.98f, r + 1f)
        }
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
    }

    // ---- Resource creation & lifecycle ----------------------------------------------------------------------

    private fun effectiveChoice(): LookChoice {
        val hue = tintHue ?: return style.choice
        return RingsLut.tinted(hue, style.choice, style.tokens)
    }

    private fun refreshSparkColors(choice: LookChoice) {
        val light = style.tokens.isLight
        RingsLut.ink(
            choice, style.tokens, if (light) 0.55f else 0.84f, 0.06f, inkRgb,
            scratchPigments, scratchRow, scratchSv, scratchSm,
        )
        RingsLut.ink(
            choice, style.tokens, 0.60f, 0.97f, deepRgb,
            scratchPigments, scratchRow, scratchSv, scratchSm,
        )
    }

    private fun buildStaticGeometry() {
        GLES30.glGenVertexArrays(1, tmpIds, 0)
        emptyVao = tmpIds[0]

        val m0 = buildBandMesh(NF, NG_FULL)
        mesh0Vao = m0[0]
        mesh0Vbo = m0[1]
        mesh0Ebo = m0[2]
        mesh0Indices = m0[3]

        val m1 = buildBandMesh(NF, NG_LIGHT)
        mesh1Vao = m1[0]
        mesh1Vbo = m1[1]
        mesh1Ebo = m1[2]
        mesh1Indices = m1[3]
    }

    private fun buildBandMesh(nf: Int, ng: Int): IntArray {
        val vertsPerBand = (nf + 1) * (ng + 1)
        val totalVerts = RingsIdx.BANDS * vertsPerBand
        val totalIndices = RingsIdx.BANDS * nf * ng * 6

        val vertBytes = ByteBuffer.allocateDirect(totalVerts * 3 * 4).order(ByteOrder.nativeOrder())
        val vertFloats = vertBytes.asFloatBuffer()
        val idxBytes = ByteBuffer.allocateDirect(totalIndices * 2).order(ByteOrder.nativeOrder())
        val idxShorts = idxBytes.asShortBuffer()

        for (b in 0 until RingsIdx.BANDS) {
            val base = b * vertsPerBand
            for (j in 0..nf) {
                val fy = j.toFloat() / nf
                for (i in 0..ng) {
                    vertFloats.put(b.toFloat())
                    vertFloats.put(fy)
                    vertFloats.put(i.toFloat() / ng)
                }
            }
            for (j in 0 until nf) {
                for (i in 0 until ng) {
                    val k = base + j * (ng + 1) + i
                    idxShorts.put(k.toShort())
                    idxShorts.put((k + ng + 1).toShort())
                    idxShorts.put((k + 1).toShort())
                    idxShorts.put((k + 1).toShort())
                    idxShorts.put((k + ng + 1).toShort())
                    idxShorts.put((k + ng + 2).toShort())
                }
            }
        }
        vertBytes.position(0)
        idxBytes.position(0)

        GLES30.glGenVertexArrays(1, tmpIds, 0)
        val vao = tmpIds[0]
        GLES30.glGenBuffers(2, tmpIds, 0)
        val vbo = tmpIds[0]
        val ebo = tmpIds[1]

        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertBytes.capacity(), vertBytes, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxBytes.capacity(), idxBytes, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)

        return intArrayOf(vao, vbo, ebo, totalIndices)
    }

    private fun linkPrograms() {
        pMain = GlLive.linkProgram(app, R.raw.look_rings_v, R.raw.look_rings_main_f)
        GLES30.glUseProgram(pMain)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pMain, "disc"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pMain, "paper"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pMain, "colors"), 2)
        uMainB0 = GLES30.glGetUniformLocation(pMain, "b0[0]")
        uMainB1 = GLES30.glGetUniformLocation(pMain, "b1[0]")
        uMainB2 = GLES30.glGetUniformLocation(pMain, "b2[0]")
        uMainStand = GLES30.glGetUniformLocation(pMain, "stand")
        uMainPose = GLES30.glGetUniformLocation(pMain, "pose")
        uMainReach = GLES30.glGetUniformLocation(pMain, "reach")
        uMainLamp = GLES30.glGetUniformLocation(pMain, "lamp")
        uMainHot = GLES30.glGetUniformLocation(pMain, "hot")
        uMainCalm = GLES30.glGetUniformLocation(pMain, "calm")
        uMainCalmBy = GLES30.glGetUniformLocation(pMain, "calmBy")
        uMainGlint = GLES30.glGetUniformLocation(pMain, "glint")
        uMainFoot = GLES30.glGetUniformLocation(pMain, "foot")
        uMainView = GLES30.glGetUniformLocation(pMain, "view")
        uMainTurn = GLES30.glGetUniformLocation(pMain, "turn")
        uMainFilm = GLES30.glGetUniformLocation(pMain, "film")
        uMainFine = GLES30.glGetUniformLocation(pMain, "fine")
        uMainCut = GLES30.glGetUniformLocation(pMain, "cut")
        uMainRows = GLES30.glGetUniformLocation(pMain, "rows")
        uMainCover = GLES30.glGetUniformLocation(pMain, "cover")

        pChange = GlLive.linkProgram(app, R.raw.look_rings_v, R.raw.look_rings_change_f)
        GLES30.glUseProgram(pChange)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pChange, "disc"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pChange, "paper"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pChange, "colors"), 2)
        uChgB0 = GLES30.glGetUniformLocation(pChange, "b0[0]")
        uChgB1 = GLES30.glGetUniformLocation(pChange, "b1[0]")
        uChgB2 = GLES30.glGetUniformLocation(pChange, "b2[0]")
        uChgStand = GLES30.glGetUniformLocation(pChange, "stand")
        uChgPose = GLES30.glGetUniformLocation(pChange, "pose")
        uChgReach = GLES30.glGetUniformLocation(pChange, "reach")
        uChgLamp = GLES30.glGetUniformLocation(pChange, "lamp")
        uChgHot = GLES30.glGetUniformLocation(pChange, "hot")
        uChgCalm = GLES30.glGetUniformLocation(pChange, "calm")
        uChgCalmBy = GLES30.glGetUniformLocation(pChange, "calmBy")
        uChgGlint = GLES30.glGetUniformLocation(pChange, "glint")
        uChgFoot = GLES30.glGetUniformLocation(pChange, "foot")
        uChgView = GLES30.glGetUniformLocation(pChange, "view")
        uChgTurn = GLES30.glGetUniformLocation(pChange, "turn")
        uChgFilm = GLES30.glGetUniformLocation(pChange, "film")
        uChgFine = GLES30.glGetUniformLocation(pChange, "fine")
        uChgCut = GLES30.glGetUniformLocation(pChange, "cut")
        uChgRows = GLES30.glGetUniformLocation(pChange, "rows")
        uChgCover = GLES30.glGetUniformLocation(pChange, "cover")
        uChgLag = GLES30.glGetUniformLocation(pChange, "lag")

        pSpark = GlLive.linkProgram(app, R.raw.look_rings_spark_v, R.raw.look_rings_spark_f)
        GLES30.glUseProgram(pSpark)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSpark, "G"), 0)
        uSparkBx = GLES30.glGetUniformLocation(pSpark, "bx")
        uSparkSide = GLES30.glGetUniformLocation(pSpark, "side")
        uSparkAt = GLES30.glGetUniformLocation(pSpark, "at")
        uSparkInk = GLES30.glGetUniformLocation(pSpark, "ink")
        uSparkCore = GLES30.glGetUniformLocation(pSpark, "core")

        pPanel = GlLive.linkProgram(app, R.raw.look_rings_panel_v, R.raw.look_rings_panel_f)
        uPanelColX = GLES30.glGetUniformLocation(pPanel, "colX")
        uPanelSide = GLES30.glGetUniformLocation(pPanel, "side")
        uPanelCol = GLES30.glGetUniformLocation(pPanel, "col")

        if (cachedLevel == null || cachedLevel?.isLight == true) {
            linkBlitProgram()
        }
    }

    private fun linkBlitProgram() {
        if (pBlit != 0) return
        pBlit = GlLive.linkProgram(app, R.raw.look_rings_blit_v, R.raw.look_rings_blit_f)
        GLES30.glUseProgram(pBlit)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBlit, "T"), 0)
    }

    private fun buildDiscTexture() {
        val disc0 = RingsBakeCache.disc0()
        val mips = RingsTextures.shrinkDisc(disc0)
        val buf = ByteBuffer.allocateDirect(disc0.size).order(ByteOrder.nativeOrder())

        GLES30.glGenTextures(1, tmpIds, 0)
        discTex = tmpIds[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, discTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, mips.size, GLES30.GL_RGBA8, RingsTextures.DISC_W, RingsTextures.DISC_H)

        var w = RingsTextures.DISC_W
        var h = RingsTextures.DISC_H
        for (lv in mips.indices) {
            val bytes = mips[lv]
            buf.clear()
            buf.put(bytes)
            buf.flip()
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, lv, 0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
            w = maxOf(1, w shr 1)
            h = maxOf(1, h shr 1)
        }
    }

    private fun setDiscFilter(isLight: Boolean) {
        if (discTex == 0) return
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, discTex)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            if (isLight) GLES30.GL_LINEAR_MIPMAP_NEAREST else GLES30.GL_LINEAR_MIPMAP_LINEAR,
        )
    }

    private fun buildPaperTexture() {
        val paper = RingsBakeCache.paper()
        val buf = ByteBuffer.allocateDirect(paper.size).order(ByteOrder.nativeOrder())
        buf.put(paper)
        buf.flip()

        GLES30.glGenTextures(1, tmpIds, 0)
        paperTex = tmpIds[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paperTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, RingsTextures.PAPER_N, RingsTextures.PAPER_N)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0,
            RingsTextures.PAPER_N, RingsTextures.PAPER_N,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf,
        )
    }

    private fun buildColorTexture() {
        GLES30.glGenTextures(1, tmpIds, 0)
        colorTex = tmpIds[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, RingsLut.WIDTH, RingsLut.TEX_HEIGHT)

        colorSlots.reset()
        val choice = effectiveChoice()
        refreshSparkColors(choice)
        currentSlot = slotNow(choice, noHold)
    }

    private fun slotNow(choice: LookChoice, hold: RingsSlotHold): Int {
        val existing = colorSlots.want(choice, style.tokens)
        if (existing >= 0) return existing
        val slot = colorSlots.finishNow(hold)
        uploadColorSlot(slot, colorSlots.bits)
        return slot
    }

    private fun uploadColorSlot(slot: Int, bits: IntArray) {
        if (colorTex == 0) return
        slotIntBuf.clear()
        slotIntBuf.put(bits, 0, RingsLut.SLOT_SIZE)
        slotDirect.position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colorTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, slot * RingsLut.HEIGHT,
            RingsLut.WIDTH, RingsLut.HEIGHT,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, slotDirect,
        )
    }

    private fun ensureLightTarget() {
        if (lightTarget != null) return
        lightTarget = GlLive.target(LIGHT_WIDTH, LIGHT_HEIGHT, GLES30.GL_RGBA8, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
    }

    /** Draws 1x1 pixel per linked program in its real blend mode and target so driver compilation completes ahead of time. */
    private fun rehearsePrograms() {
        if (discTex == 0 || paperTex == 0 || colorTex == 0) return
        state.stand(activePage, style.tokens.isLight, style.choice.strength, hasColumn = true, slot = currentSlot, moving = false)
        state.fillDiscUniforms(state.main, dev = 1f, cover = COVER, isRtl = false)

        val probe = GlLive.target(1, 1, GLES30.GL_RGBA8)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(0, 0, 1, 1)
        try {
            probe.bind()
            GLES30.glBindVertexArray(emptyVao)
            if (pPanel != 0) {
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glUseProgram(pPanel)
                GLES30.glUniform2f(uPanelColX, 148f, 596f)
                GLES30.glUniform1f(uPanelSide, 1f)
                GLES30.glUniform4f(uPanelCol, 0.1f, 0.1f, 0.1f, 1f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)

                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glUniform4f(uPanelCol, 0.05f, 0.05f, 0.05f, 0.5f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }

            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

            GlLive.bindTex(0, discTex)
            GlLive.bindTex(1, paperTex)
            GlLive.bindTex(2, colorTex)
            GLES30.glBindVertexArray(mesh0Vao)
            if (pMain != 0) {
                state.fillDiscUniforms(state.main, dev = 1f, cover = COVER, isRtl = false)
                uploadMainUniforms()
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0)
            }
            if (pChange != 0) {
                uploadChangeUniforms()
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0)
            }

            if (pSpark != 0) {
                GLES30.glUseProgram(pSpark)
                GlLive.bindTex(0, paperTex)
                GLES30.glUniform4f(uSparkBx, 0f, 0f, 112f, 112f)
                GLES30.glUniform1f(uSparkSide, 1f)
                GLES30.glUniform4f(uSparkAt, 56f, 56f, 1f, 0f)
                GLES30.glUniform4f(uSparkInk, inkRgb[0], inkRgb[1], inkRgb[2], 0.01f)
                GLES30.glUniform4f(uSparkCore, 0.97f, 1f, 0.98f, 3f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }

            if (pBlit != 0) {
                GLES30.glUseProgram(pBlit)
                GlLive.bindTex(0, lightTarget?.texture ?: paperTex)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            }

            lightTarget?.let { half ->
                half.bind()
                GlLive.bindTex(0, discTex)
                GlLive.bindTex(1, paperTex)
                GlLive.bindTex(2, colorTex)
                GLES30.glBindVertexArray(mesh1Vao)
                if (pMain != 0) {
                    uploadMainUniforms()
                    GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0)
                }
                if (pChange != 0) {
                    uploadChangeUniforms()
                    GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0)
                }
            }
        } finally {
            GLES30.glBindVertexArray(0)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            probe.release()
        }
    }

    private fun uploadMainUniforms() {
        GLES30.glUseProgram(pMain)
        GLES30.glUniform4fv(uMainB0, 5, state.uB0, 0)
        GLES30.glUniform4fv(uMainB1, 5, state.uB1, 0)
        GLES30.glUniform4fv(uMainB2, 5, state.uB2, 0)
        GLES30.glUniform4fv(uMainStand, 1, state.uStand, 0)
        GLES30.glUniform4fv(uMainPose, 1, state.uPose, 0)
        GLES30.glUniform4fv(uMainReach, 1, state.uReach, 0)
        GLES30.glUniform4fv(uMainLamp, 1, state.uLamp, 0)
        GLES30.glUniform4fv(uMainHot, 1, state.uHot, 0)
        GLES30.glUniform4fv(uMainCalm, 1, state.uCalm, 0)
        GLES30.glUniform4fv(uMainCalmBy, 1, state.uCalmBy, 0)
        GLES30.glUniform4fv(uMainGlint, 1, state.uGlint, 0)
        GLES30.glUniform4fv(uMainFoot, 1, state.uFoot, 0)
        GLES30.glUniform4fv(uMainView, 1, state.uView, 0)
        GLES30.glUniform4fv(uMainTurn, 1, state.uTurn, 0)
        GLES30.glUniform4fv(uMainFilm, 1, state.uFilm, 0)
        GLES30.glUniform4fv(uMainFine, 1, state.uFine, 0)
        GLES30.glUniform2fv(uMainCut, 1, state.uCut, 0)
        GLES30.glUniform3fv(uMainRows, 1, state.uRows, 0)
        GLES30.glUniform2fv(uMainCover, 1, state.uCover, 0)
    }

    private fun uploadChangeUniforms() {
        GLES30.glUseProgram(pChange)
        GLES30.glUniform4fv(uChgB0, 5, state.uB0, 0)
        GLES30.glUniform4fv(uChgB1, 5, state.uB1, 0)
        GLES30.glUniform4fv(uChgB2, 5, state.uB2, 0)
        GLES30.glUniform4fv(uChgStand, 1, state.uStand, 0)
        GLES30.glUniform4fv(uChgPose, 1, state.uPose, 0)
        GLES30.glUniform4fv(uChgReach, 1, state.uReach, 0)
        GLES30.glUniform4fv(uChgLamp, 1, state.uLamp, 0)
        GLES30.glUniform4fv(uChgHot, 1, state.uHot, 0)
        GLES30.glUniform4fv(uChgCalm, 1, state.uCalm, 0)
        GLES30.glUniform4fv(uChgCalmBy, 1, state.uCalmBy, 0)
        GLES30.glUniform4fv(uChgGlint, 1, state.uGlint, 0)
        GLES30.glUniform4fv(uChgFoot, 1, state.uFoot, 0)
        GLES30.glUniform4fv(uChgView, 1, state.uView, 0)
        GLES30.glUniform4fv(uChgTurn, 1, state.uTurn, 0)
        GLES30.glUniform4fv(uChgFilm, 1, state.uFilm, 0)
        GLES30.glUniform4fv(uChgFine, 1, state.uFine, 0)
        GLES30.glUniform2fv(uChgCut, 1, state.uCut, 0)
        GLES30.glUniform3fv(uChgRows, 1, state.uRows, 0)
        GLES30.glUniform2fv(uChgCover, 1, state.uCover, 0)
        GLES30.glUniform1f(uChgLag, state.uLag)
    }

    override fun releaseTargets() {
        lightTarget?.release()
        lightTarget = null
    }

    override fun release() {
        releaseTargets()

        fun delTex(id: Int): Int {
            if (id != 0) {
                tmpIds[0] = id
                GLES30.glDeleteTextures(1, tmpIds, 0)
            }
            return 0
        }
        fun delBuf(id: Int): Int {
            if (id != 0) {
                tmpIds[0] = id
                GLES30.glDeleteBuffers(1, tmpIds, 0)
            }
            return 0
        }
        fun delVao(id: Int): Int {
            if (id != 0) {
                tmpIds[0] = id
                GLES30.glDeleteVertexArrays(1, tmpIds, 0)
            }
            return 0
        }
        fun delProg(id: Int): Int {
            if (id != 0) GLES30.glDeleteProgram(id)
            return 0
        }

        discTex = delTex(discTex)
        paperTex = delTex(paperTex)
        colorTex = delTex(colorTex)

        mesh0Vbo = delBuf(mesh0Vbo)
        mesh0Ebo = delBuf(mesh0Ebo)
        mesh1Vbo = delBuf(mesh1Vbo)
        mesh1Ebo = delBuf(mesh1Ebo)

        emptyVao = delVao(emptyVao)
        mesh0Vao = delVao(mesh0Vao)
        mesh1Vao = delVao(mesh1Vao)

        pMain = delProg(pMain)
        pChange = delProg(pChange)
        pSpark = delProg(pSpark)
        pPanel = delProg(pPanel)
        pBlit = delProg(pBlit)

        colorSlots.reset()
        pendingColorChoice = null
        isWarm = false
    }

    private companion object {
        const val PREF_KEY = "RINGS_LIVE"
        const val WARM_STEPS = 6
        const val NF = 2
        const val NG_FULL = 112
        const val NG_LIGHT = 72
        const val LIGHT_WIDTH = 1280
        const val LIGHT_HEIGHT = 720

        /** The brush lines are one pixel wide, so the sharp tier may take more of a frame than in the soft patterns. */
        const val RINGS_FULL_BUDGET_MS = 10f
        const val COVER = 0.42f
        const val LUT_ROWS_PER_FRAME = 8
    }
}
