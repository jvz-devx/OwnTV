package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import tv.own.owntv.R

/*
 * Live OpenGL ES 3.0 renderer for the approved Glow background (Step A: background + column panel under window).
 *
 * Level 0 (FULL, Shield class): 160x90 RG16F/R16F fluid velocity+pressure, 480x270 RG16F dye smoke,
 *   480x270 RGBA16F soft light, 48x27 culled tile pass with crisp eclipse rim (10 target switches).
 * Level 1 (LIGHT / LIGHT_HALF, Mali-G31 class): no fluid simulation; 240x135 RGBA8 noise cloud +
 *   240x135 RGB10_A2 precomputed color, 48x27 tile list, far/near/old tiles from it (4 target switches).
 *
 * Runs solely on LookThread. Zero heap allocations inside draw().
 */
internal class GlowLive(
    private val app: Context,
    private val chip: LookChip,
    private val preferences: LookPreferences,
    initialStyle: LookStyle,
    initialScreen: LookScreen = LookScreen.HOME,
    initialHasColumn: Boolean = false,
) : LookLive {

    override val pattern: LookPattern = LookPattern.GLOW
    override var level: LookLevel = LookLevel.STILL
        private set
    override var isWarm: Boolean = false
        private set
    override val isChanging: Boolean get() = state.isChanging
    override val wantsHalfRate: Boolean get() = tracker.isHalfRate
    override val drawsColumn: Boolean get() = true
    override val warmSteps: Int = WARM_STEPS

    private val state = GlowState()
    override val lean get() = state.lean
    private var tracker = LookQualityTracker(LookLevel.STILL)
    private var style: LookStyle = initialStyle
    private var tintHue: LookHue? = null
    private var device: String = ""
    private var hasFloatTargets = false
    private var cachedLevel: LookLevel? = null
    private var activeScreen: LookScreen = initialScreen
    private var activeHasColumn: Boolean = initialHasColumn
    private var smokeWarmedScreen: LookScreen? = null
    private var smokeWarmedHasColumn: Boolean = false
    private var veilDirty = true

    // Soft/fluid cadence: 60 Hz during changes, 30 Hz at rest (PERF.md rule 4).
    private var restOdd = false
    private var softDue = true
    private var smokeTick = 0f

    // Kept CPU buffers for zero-GC uploads.
    private val lutInts = IntArray(GlowLut.SIZE)
    private val lutDirect: ByteBuffer = ByteBuffer.allocateDirect(GlowLut.SIZE * 4).order(ByteOrder.nativeOrder())
    private val lutIntBuf: IntBuffer = lutDirect.asIntBuffer()
    private val veilDirect: ByteBuffer = ByteBuffer.allocateDirect(MAX_VEIL_BOXES * 7 * 4).order(ByteOrder.nativeOrder())
    private val veilFloatBuf: FloatBuffer = veilDirect.asFloatBuffer()
    private val tmpIds = IntArray(4)

    // Static GL geometry & textures (kept across video playback while EGL context stays parked).
    private var emptyVao = 0
    private var tileVao = 0
    private var tileVbo = 0
    private var tileEbo = 0
    private var tileIndexCount = 0
    private var veilVao = 0
    private var veilVbo = 0
    private var noiseTex: GlTarget? = null
    private var grainTex = 0
    private var lutTex = 0
    private var veilTarget: GlTarget? = null

    // Dynamic offscreen FBOs (released when video covers screen via releaseTargets()).
    private var v0: GlTarget? = null
    private var v1: GlTarget? = null
    private var dv: GlTarget? = null
    private var p0: GlTarget? = null
    private var p1: GlTarget? = null
    private var d0: GlTarget? = null
    private var d1: GlTarget? = null
    private var softTarget: GlTarget? = null
    private var colTarget: GlTarget? = null
    private var cullTarget: GlTarget? = null
    private var targetsLevel: LookLevel? = null
    private var needsSmokeWarm = false

    // Compiled programs + cached uniform locations (looked up once per program).
    private var pNoise = 0
    private var pVeil = 0
    private var pPanel = 0
    private var uPanelColX = -1
    private var uPanelSide = -1
    private var uPanelCol = -1

    private var pBead = 0
    private var uBeadBx = -1
    private var uBeadSide = -1
    private var uBeadB = -1
    private var uBeadK = -1

    // Level 0 programs
    private var pVel = 0
    private var uVelU = -1
    private var uVelT = -1
    private var uVelDt = -1
    private var uVelStir = -1
    private var uVelPuff = -1

    private var pDiv = 0
    private var pPrs = 0
    private var pGrad = 0

    private var pDye = 0
    private var uDyeU = -1
    private var uDyeT = -1
    private var uDyeDt = -1
    private var uDyeFade = -1
    private var uDyeGive = -1
    private var uDyeRest = -1
    private var uDyeOutk = -1
    private var uDyeTurn = -1
    private var uDyePuff = -1
    private var uDyeOff = -1
    private var uDyeLo = -1

    private var pSoft0 = 0
    private var uS0U = -1
    private var uS0T = -1
    private var uS0Z1 = -1
    private var uS0Z2 = -1
    private var uS0Bump = -1
    private var uS0Halo = -1
    private var uS0Hr = -1
    private var uS0Kr = -1
    private var uS0Far = -1
    private var uS0Pan = -1
    private var uS0Rail = -1
    private var uS0ColX = -1

    private var pTileOne = 0
    private var uT1EA = -1
    private var uT1EL = -1
    private var uT1EB = -1
    private var uT1Side = -1

    private var pTileTwo = 0
    private var uT2EA = -1
    private var uT2EL = -1
    private var uT2EB = -1
    private var uT2Side = -1

    // Level 1 programs
    private var pSoft1 = 0
    private var uS1U = -1
    private var uS1T = -1
    private var uS1Z1 = -1
    private var uS1Z2 = -1
    private var uS1Bump = -1
    private var uS1Halo = -1
    private var uS1Hr = -1
    private var uS1Kr = -1
    private var uS1Far = -1
    private var uS1Rest = -1
    private var uS1OldRest = -1
    private var uS1Pan = -1
    private var uS1Rail = -1
    private var uS1Ct = -1
    private var uS1ColX = -1

    private var pCol1 = 0
    private var uColEA = -1
    private var uColEL = -1
    private var uColEB = -1

    private var pCull = 0
    private var uCullEA = -1
    private var uCullEL = -1

    private var pTileFar = 0
    private var uTFarSide = -1

    private var pTileNear = 0
    private var uTNearEA = -1
    private var uTNearEL = -1
    private var uTNearEB = -1
    private var uTNearSide = -1

    private var pTileOld = 0
    private var uTOldEA = -1
    private var uTOldEL = -1
    private var uTOldEB = -1
    private var uTOldSide = -1

    // ---- Incremental warm-up --------------------------------------------------------------------------------

    override fun warmStep(step: Int) {
        when (step) {
            0 -> {
                device = chip.deviceOf(SCREEN_WIDTH, SCREEN_HEIGHT)
                hasFloatTargets = GlLive.probeFloatTargets()
                cachedLevel = preferences.levelOf(PREF_KEY, device)
                if (cachedLevel != LookLevel.STILL) buildStaticGeometry()
            }
            1 -> if (cachedLevel != LookLevel.STILL) linkCommonPrograms()
            2 -> if (cachedLevel != LookLevel.STILL) buildStaticTextures()
            3 -> {
                if (cachedLevel?.isLight == true || (cachedLevel == null && !hasFloatTargets)) linkLevel1Programs()
            }
            4 -> {
                if (hasFloatTargets && (cachedLevel == null || cachedLevel == LookLevel.FULL)) {
                    linkLevel0Programs()
                }
            }
            5 -> {
                if (cachedLevel == LookLevel.STILL) return
                val targetLvl = when {
                    cachedLevel == LookLevel.FULL && hasFloatTargets -> LookLevel.FULL
                    cachedLevel?.isLight == true -> cachedLevel!!
                    hasFloatTargets -> LookLevel.FULL
                    else -> LookLevel.LIGHT
                }
                ensureTargetsFor(targetLvl)
                rehearsePrograms()
                if (targetLvl == LookLevel.FULL && cachedLevel == LookLevel.FULL) {
                    clearFluid()
                    state.reset(activeScreen, hasColumn = activeHasColumn)
                }
            }
            6, 7, 8, 9 -> {
                // Warm up level 0 fluid smoke in 4 small slices (4 x 18 = 72 steps) only when FULL is already cached;
                // on an uncached first run, finishWarm() runs measureAndChoose() which overwrites fluid targets anyway.
                if (cachedLevel == LookLevel.FULL && targetsLevel == LookLevel.FULL && d0 != null) {
                    val base = (step - 6) * WARM_SLICE
                    for (i in 0 until WARM_SLICE) {
                        val idx = base + i
                        state.warmStep(1f / 30f, idx / 30f - 2.4f)
                        fluidStep(1f / 30f)
                    }
                    if (step == 9) {
                        state.reset(activeScreen, hasColumn = activeHasColumn)
                        needsSmokeWarm = false
                        smokeWarmedScreen = activeScreen
                        smokeWarmedHasColumn = activeHasColumn
                    }
                }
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

        val chosen = if (stored != null && (stored != LookLevel.FULL || hasFloatTargets)) {
            stored
        } else {
            measureAndChoose(preferences)
        }

        level = chosen
        tracker = LookQualityTracker(chosen)
        if (chosen == LookLevel.STILL) {
            releaseTargets()
            isWarm = true
            return false
        }

        // Ensure programs and targets match the final chosen tier and drop the unused tier's targets.
        if (chosen.isLight) {
            if (pSoft1 == 0) linkLevel1Programs()
            releaseLevel0Targets()
            ensureTargetsFor(chosen)
        } else {
            if (pSoft0 == 0) linkLevel0Programs()
            releaseLevel1Targets()
            ensureTargetsFor(LookLevel.FULL)
            state.reset(activeScreen, hasColumn = activeHasColumn)
            if (needsSmokeWarm || smokeWarmedScreen != activeScreen || smokeWarmedHasColumn != activeHasColumn) {
                warmSmokeSync()
            }
        }
        state.reset(activeScreen, hasColumn = activeHasColumn)
        veilDirty = true
        softDue = true
        isWarm = true
        return true
    }

    private fun measureAndChoose(preferences: LookPreferences): LookLevel {
        var ms0 = Float.MAX_VALUE
        var ms1 = Float.MAX_VALUE

        // Set up heaviest transition frame: MODE_DOWN right after crescent sweeps into full width (cur & old active).
        val from = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val to = LookPage(LookScreen.LISTS, id = 1, place = 2, originY = 420f)

        if (hasFloatTargets) {
            if (pSoft0 == 0) linkLevel0Programs()
            ensureTargetsFor(LookLevel.FULL)
            state.reset(LookScreen.HOME, hasColumn = false)
            state.transition(from, to, hasColumn = true)
            repeat(14) { state.step(1f / 60f) }
            ms0 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(1f / 60f, SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLight = false, stepSoft = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "glow level 0 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            // The measurement leaves its own smoke behind: the first page starts with clean air.
            needsSmokeWarm = true
            smokeWarmedScreen = null
            Log.i(LOOK_TAG, "glow level 0 measured: $ms0 ms")
        }

        if (ms0 > LookLevel.FULL_BUDGET_MS) {
            if (pSoft1 == 0) linkLevel1Programs()
            releaseLevel0Targets()
            ensureTargetsFor(LookLevel.LIGHT)
            state.reset(LookScreen.HOME, hasColumn = false)
            state.transition(from, to, hasColumn = true)
            repeat(14) { state.step(1f / 60f) }
            ms1 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(1f / 60f, SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLight = true, stepSoft = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "glow level 1 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "glow level 1 measured: $ms1 ms")
        }

        val chosen = LookLevel.choose(
            level0Ms = ms0,
            level1Ms = ms1,
            hasFloatTargets = hasFloatTargets,
            isSmall = false,
            fullNeedsFloat = true,
            lightNeedsFloat = false,
        )
        val measured = chosen != LookLevel.STILL || (ms1 > 0f && ms1 < Float.MAX_VALUE)
        if (measured) preferences.keepLevel(pattern, PREF_KEY, device, chosen)
        Log.i(LOOK_TAG, "glow level chosen: $chosen (measured=$measured)")
        return chosen
    }

    // ---- Style, tint & page events --------------------------------------------------------------------------

    override fun updateStyle(style: LookStyle) {
        if (this.style == style) return
        this.style = style
        uploadLut()
        softDue = true
    }

    override fun setColumn(hasColumn: Boolean) {
        activeHasColumn = hasColumn
        state.setColumn(hasColumn)
    }

    override fun setTint(hue: LookHue?) {
        if (tintHue == hue) return
        tintHue = hue
        uploadLut()
        state.setTint(hue != null)
        softDue = true
    }

    override fun stand(page: LookPage, hasColumn: Boolean) {
        val alreadyWarm = !needsSmokeWarm &&
            smokeWarmedScreen == page.screen &&
            smokeWarmedHasColumn == hasColumn &&
            !level.isLight && targetsLevel == LookLevel.FULL && d0 != null
        activeScreen = page.screen
        activeHasColumn = hasColumn
        state.reset(page.screen, hasColumn)
        veilDirty = true
        softDue = true
        smokeTick = 0f
        // Consume freshly warmed smoke once so later stand() calls after drift/transitions still re-warm cleanly.
        smokeWarmedScreen = null
        if (!level.isLight && targetsLevel == LookLevel.FULL && d0 != null && !alreadyWarm) {
            warmSmokeSync()
            smokeWarmedScreen = null
        }
    }

    override fun go(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        if (activeScreen != to.screen) {
            activeScreen = to.screen
            veilDirty = true
        }
        activeHasColumn = hasColumn
        smokeWarmedScreen = null
        state.transition(from, to, hasColumn)
        // Include any frame accumulated since the last fluid step.
        softDue = true
    }

    override fun tookFrame(ms: Float) {
        tracker.took(ms)
    }

    override fun endChange(preferences: LookPreferences): Boolean {
        if (!tracker.endChange()) return false
        val next = tracker.level
        Log.i(LOOK_TAG, "glow quality lowered: $level -> $next")
        level = next
        preferences.keepLevel(pattern, PREF_KEY, device, next)
        if (next == LookLevel.STILL) {
            releaseTargets()
            return true
        }
        if (next.isLight) {
            if (pSoft1 == 0) linkLevel1Programs()
            releaseLevel0Targets()
            ensureTargetsFor(next)
            softDue = true
        }
        return true
    }

    // ---- Per-frame rendering (zero allocation) --------------------------------------------------------------

    override fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean) {
        if (level == LookLevel.STILL) return
        ensureTargetsFor(level)
        if (!level.isLight && needsSmokeWarm) warmSmokeSync()

        val dt = dtSec.coerceIn(0f, 0.05f)
        if (moving || state.isChanging) {
            state.step(dt)
        }

        val resting = state.atRest
        restOdd = !restOdd
        smokeTick += dt
        // With half as many pictures already, the smoke moves in every one of them: 30 times a second, never 15.
        val stepSoft = !resting || softDue || wantsHalfRate || restOdd
        val fluidDt = if (stepSoft) smokeTick.coerceIn(1f / 120f, 0.05f) else 0f
        if (stepSoft) {
            smokeTick = 0f
            softDue = false
        }

        renderFrame(fluidDt, width, height, isRtl, level.isLight, stepSoft)
    }

    private fun renderFrame(
        fluidDt: Float,
        width: Int,
        height: Int,
        isRtl: Boolean,
        isLight: Boolean,
        stepSoft: Boolean,
        targetFbo: Int = 0,
    ) {
        if (veilDirty) {
            renderVeil(activeScreen)
            veilDirty = false
        }

        state.fill(isLight)
        if (stepSoft) {
            if (!isLight && fluidDt > 0f) {
                fluidStep(fluidDt)
                // Re-fill after markFluid so bO/bC match the stepped smoke.
                state.fill(false)
            }
            softPass(isLight)
            if (isLight) colPass()
        }
        if (isLight) cullPass()

        // Bind target framebuffer (window surface 0, or offscreen FBO during benchmark) & clear to exact page color.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GlLive.clearArgb(style.tokens.page)

        val side = if (isRtl) -1f else 1f
        val colFrom = style.columnFrom.toFloat()
        val colTo = style.columnTo.toFloat()

        // Column panel drawn inside the Glow surface before the light tiles, so Glow shines gently over it.
        val panAlpha = state.pan.x.coerceIn(0f, 1f)
        if (panAlpha > 0.002f && colTo > colFrom) {
            val pArgb = style.tokens.panel
            val pr = (pArgb shr 16 and 255) / 255f * panAlpha
            val pg = (pArgb shr 8 and 255) / 255f * panAlpha
            val pb = (pArgb and 255) / 255f * panAlpha
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glUseProgram(pPanel)
            GLES30.glUniform2f(uPanelColX, colFrom, colTo)
            GLES30.glUniform1f(uPanelSide, side)
            GLES30.glUniform4f(uPanelCol, pr, pg, pb, panAlpha)
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        // Light tiles (Screen blend on dark theme; Multiplicative absorption on light theme).
        setLightBlend()
        if (isLight) {
            drawTilesLight(side)
        } else {
            drawTilesFull(side)
        }

        // Transition spark bead.
        val b = state.cur.bead.x
        if (b > 0.004f) {
            val rad = mix(8f, 12f, smooth(20f, 400f, state.cur.radius))
            val alpha = b * (state.cur.intensity.x * 1.2f).coerceIn(0f, 1f)
            if (alpha > 0.004f) {
                val extent = rad * 15.7f
                val bx = state.cur.lx
                val by = state.cur.ly
                val h = state.cur.hf.x.coerceIn(0f, 1f)
                GLES30.glUseProgram(pBead)
                GlLive.bindTex(0, lutTex)
                GlLive.bindTex(1, grainTex)
                GLES30.glUniform4f(uBeadBx, bx - extent, by - extent, extent * 2f, extent * 2f)
                GLES30.glUniform1f(uBeadSide, side)
                GLES30.glUniform4f(uBeadB, bx, by, 1f / rad, alpha)
                GLES30.glUniform2f(uBeadK, 0.03f + 0.94f * h, 1f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun setLightBlend() {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        if (style.tokens.isLight) {
            // dst * (1 - src): darkens and tints light page/panel cleanly where v > 0, no-op where v == 0.
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
        } else {
            // dst + src * (1 - dst): screen blend matching the approved dark Glow look.
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_COLOR)
        }
    }

    private fun fluidStep(dt: Float) {
        val tv0 = v0 ?: return
        val tv1 = v1 ?: return
        val tdv = dv ?: return
        var tp0 = p0 ?: return
        var tp1 = p1 ?: return
        val td0 = d0 ?: return
        val td1 = d1 ?: return
        val tNoise = noiseTex ?: return

        if (state.planetA.intensity.x > 0.01f || state.planetZ.intensity.x > 0.01f) {
            state.smokeLeft = 1f
        } else {
            state.smokeLeft *= exp(-dt * state.fade.x)
            if (state.smokeLeft < GlowState.SMOKE_LEFT) {
                state.markFluid()
                return
            }
        }

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(emptyVao)

        val act = ((state.fade.x - 1.9f) / 1.1f).coerceIn(0f, 1f)
        val re = state.rest.x.coerceIn(0f, 1f)
        val isFilm = activeScreen == LookScreen.DETAILS

        // 1. Velocity advection + planet drag + curl turbulence
        tv1.bind()
        GLES30.glUseProgram(pVel)
        GLES30.glUniform4fv(uVelU, 10, state.u, 0)
        GLES30.glUniform1f(uVelT, state.t)
        GLES30.glUniform1f(uVelDt, dt)
        GLES30.glUniform1f(uVelStir, (if (isFilm) mix(0.45f, 0.22f, re) else 0.45f) + act * 1.9f)
        GLES30.glUniform4f(uVelPuff, 0f, 0f, 0f, 0f)
        GlLive.bindTex(0, tv0.texture)
        GlLive.bindTex(1, tNoise.texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // 2. Divergence
        tdv.bind()
        GLES30.glUseProgram(pDiv)
        GlLive.bindTex(0, tv1.texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // 3. Pressure (4 double-rounds = 8 Jacobi steps)
        GLES30.glUseProgram(pPrs)
        GlLive.bindTex(1, tdv.texture)
        for (i in 0 until 4) {
            tp1.bind()
            GlLive.bindTex(0, tp0.texture)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            val tmp = tp0
            tp0 = tp1
            tp1 = tmp
        }
        p0 = tp0
        p1 = tp1

        // 4. Gradient subtraction
        tv0.bind()
        GLES30.glUseProgram(pGrad)
        GlLive.bindTex(0, tv1.texture)
        GlLive.bindTex(1, tp0.texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // 5. Dye advection + emission
        td1.bind()
        GLES30.glUseProgram(pDye)
        GLES30.glUniform4fv(uDyeU, 10, state.u, 0)
        GLES30.glUniform1f(uDyeT, state.t)
        GLES30.glUniform1f(uDyeDt, dt)
        GLES30.glUniform1f(uDyeFade, state.fade.x)
        GLES30.glUniform1f(uDyeGive, state.give * (8f + act * 20f))
        GLES30.glUniform1f(uDyeRest, re)
        GLES30.glUniform1f(uDyeOutk, state.outk)
        val turnRate = if (isFilm) {
            smooth(0.04f, 0.16f, state.since) * 30f
        } else {
            smooth(0.16f, 0.42f, state.since) * (if (state.turn != 0) 14f else 9f)
        }
        GLES30.glUniform2f(uDyeTurn, if (isFilm || state.hasTint) 1f else 0f, turnRate)
        GLES30.glUniform4f(uDyePuff, 0f, 0f, 0f, 0f)
        GLES30.glUniform4f(uDyeOff, state.cur.nx, state.cur.ny, 0f, 0f)
        GLES30.glUniform4f(uDyeLo, cos(state.cur.oa), sin(state.cur.oa), cos(state.old.oa), sin(state.old.oa))
        GlLive.bindTex(0, tv0.texture)
        GlLive.bindTex(1, td0.texture)
        GlLive.bindTex(2, tNoise.texture)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        d0 = td1
        d1 = td0
        state.markFluid()
    }

    private fun softPass(isLight: Boolean) {
        val tSoft = softTarget ?: return
        val tNoise = noiseTex ?: return
        val tVeil = veilTarget ?: return

        GLES30.glDisable(GLES30.GL_BLEND)
        tSoft.bind()
        GLES30.glBindVertexArray(emptyVao)
        val colFrom = if (style.columnTo > style.columnFrom) style.columnFrom.toFloat() else DEFAULT_COL_FROM
        val colTo = if (style.columnTo > style.columnFrom) style.columnTo.toFloat() else DEFAULT_COL_TO
        val panVal = state.pan.x.coerceIn(0f, 1f)

        if (isLight) {
            GLES30.glUseProgram(pSoft1)
            GlLive.bindTex(0, tNoise.texture)
            GlLive.bindTex(1, tVeil.texture)
            GLES30.glUniform4fv(uS1U, 10, state.u, 0)
            GLES30.glUniform1f(uS1T, state.t)
            GLES30.glUniform4fv(uS1Z1, 1, state.z1, 0)
            GLES30.glUniform4fv(uS1Z2, 1, state.z2, 0)
            GLES30.glUniform4f(uS1Bump, 0f, 0f, 1f / 240f, 0f)
            GLES30.glUniform4fv(uS1Halo, 1, state.haloPos, 0)
            GLES30.glUniform4fv(uS1Hr, 1, state.haloRot, 0)
            GLES30.glUniform4fv(uS1Kr, 2, state.kR, 0)
            GLES30.glUniform4fv(uS1Far, 2, state.far, 0)
            val re = state.rest.x.coerceIn(0f, 1f)
            GLES30.glUniform1f(uS1Rest, re)
            GLES30.glUniform1f(uS1OldRest, state.restOld)
            GLES30.glUniform1f(uS1Pan, panVal)
            GLES30.glUniform1f(uS1Rail, state.rail.x.coerceIn(0f, 1f))
            val ll = state.lowCloudParams()
            GLES30.glUniform2f(uS1Ct, mix(ll[2], 0.52f, re), mix(ll[3], 1.22f, re))
            GLES30.glUniform2f(uS1ColX, colFrom, colTo)
        } else {
            val td0 = d0 ?: return
            GLES30.glUseProgram(pSoft0)
            GlLive.bindTex(0, td0.texture)
            GlLive.bindTex(1, tNoise.texture)
            GlLive.bindTex(2, tVeil.texture)
            GLES30.glUniform4fv(uS0U, 10, state.u, 0)
            GLES30.glUniform1f(uS0T, state.t)
            GLES30.glUniform4fv(uS0Z1, 1, state.z1, 0)
            GLES30.glUniform4fv(uS0Z2, 1, state.z2, 0)
            GLES30.glUniform4f(uS0Bump, 0f, 0f, 1f / 240f, 0f)
            GLES30.glUniform4fv(uS0Halo, 1, state.haloPos, 0)
            GLES30.glUniform4fv(uS0Hr, 1, state.haloRot, 0)
            GLES30.glUniform4fv(uS0Kr, 2, state.kR, 0)
            GLES30.glUniform4fv(uS0Far, 2, state.far, 0)
            GLES30.glUniform1f(uS0Pan, panVal)
            GLES30.glUniform1f(uS0Rail, state.rail.x.coerceIn(0f, 1f))
            GLES30.glUniform2f(uS0ColX, colFrom, colTo)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun colPass() {
        val tCol = colTarget ?: return
        val tSoft = softTarget ?: return
        GLES30.glDisable(GLES30.GL_BLEND)
        tCol.bind()
        GLES30.glUseProgram(pCol1)
        GlLive.bindTex(0, tSoft.texture)
        GlLive.bindTex(1, lutTex)
        GlLive.bindTex(2, grainTex)
        GLES30.glUniform4fv(uColEA, 2, state.eA, 0)
        GLES30.glUniform4f(uColEL, state.cur.c, state.cur.s, state.old.c, state.old.s)
        GLES30.glUniform4fv(uColEB, 2, state.eB, 0)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    /** Which tiles have light, and which are at an edge: once per tile here, not nine reads for each of its corners. */
    private fun cullPass() {
        val tSoft = softTarget ?: return
        val tCol = colTarget ?: return
        val tCull = cullTarget ?: return
        GLES30.glDisable(GLES30.GL_BLEND)
        tCull.bind()
        GLES30.glUseProgram(pCull)
        GlLive.bindTex(0, tSoft.texture)
        GlLive.bindTex(1, tCol.texture)
        GLES30.glUniform4fv(uCullEA, 2, state.eA, 0)
        GLES30.glUniform4f(uCullEL, state.cur.c, state.cur.s, state.old.c, state.old.s)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun drawTilesFull(side: Float) {
        val tSoft = softTarget ?: return
        val two = state.old.intensity.x > 0.012f
        if (two) {
            GLES30.glUseProgram(pTileTwo)
            GLES30.glUniform4fv(uT2EA, 2, state.eA, 0)
            GLES30.glUniform4f(uT2EL, state.cur.c, state.cur.s, state.old.c, state.old.s)
            GLES30.glUniform4fv(uT2EB, 2, state.eB, 0)
            GLES30.glUniform1f(uT2Side, side)
        } else {
            GLES30.glUseProgram(pTileOne)
            GLES30.glUniform4fv(uT1EA, 2, state.eA, 0)
            GLES30.glUniform4f(uT1EL, state.cur.c, state.cur.s, state.old.c, state.old.s)
            GLES30.glUniform4fv(uT1EB, 1, state.eB, 0)
            GLES30.glUniform1f(uT1Side, side)
        }
        GlLive.bindTex(0, tSoft.texture)
        GlLive.bindTex(1, lutTex)
        GlLive.bindTex(2, grainTex)
        GLES30.glBindVertexArray(tileVao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, tileIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun drawTilesLight(side: Float) {
        val tSoft = softTarget ?: return
        val tCol = colTarget ?: return
        val tCull = cullTarget ?: return
        GLES30.glBindVertexArray(tileVao)

        // 1. Far tiles (precomputed color + grain)
        GLES30.glUseProgram(pTileFar)
        GlLive.bindTex(0, tSoft.texture)
        GlLive.bindTex(1, tCol.texture)
        GlLive.bindTex(2, grainTex)
        GlLive.bindTex(3, tCull.texture)
        GLES30.glUniform1f(uTFarSide, side)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, tileIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)

        // 2. Near tiles along active crisp edge
        GLES30.glUseProgram(pTileNear)
        GlLive.bindTex(0, tSoft.texture)
        GlLive.bindTex(1, lutTex)
        GlLive.bindTex(2, grainTex)
        GLES30.glUniform4fv(uTNearEA, 1, state.eA, 0)
        GLES30.glUniform4f(uTNearEL, state.cur.c, state.cur.s, state.old.c, state.old.s)
        GLES30.glUniform4fv(uTNearEB, 1, state.eB, 0)
        GLES30.glUniform1f(uTNearSide, side)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, tileIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)

        // 3. Old crisp edge while fading
        if (state.eA[7] > 0.5f) {
            GLES30.glUseProgram(pTileOld)
            GLES30.glUniform4fv(uTOldEA, 1, state.eO, 0)
            GLES30.glUniform4f(uTOldEL, state.old.c, state.old.s, state.cur.c, state.cur.s)
            GLES30.glUniform4fv(uTOldEB, 1, state.eBO, 0)
            GLES30.glUniform1f(uTOldSide, side)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, tileIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }
    }

    private fun renderVeil(screen: LookScreen) {
        val target = veilTarget ?: return
        val boxes = GlowState.veilBoxesFor(screen)
        val count = boxes.size / 7
        target.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (count == 0) return

        veilFloatBuf.clear()
        veilFloatBuf.put(boxes, 0, boxes.size)
        veilDirect.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, veilVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, boxes.size * 4, veilDirect)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_MAX)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        GLES30.glUseProgram(pVeil)
        GLES30.glBindVertexArray(veilVao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, 6, count)
        GLES30.glBindVertexArray(0)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    // ---- Resource creation & lifecycle ----------------------------------------------------------------------

    private fun buildStaticGeometry() {
        GLES30.glGenVertexArrays(1, tmpIds, 0)
        emptyVao = tmpIds[0]

        // 48x27 culled tile grid (each tile = 40x40 px in 1920x1080).
        val cols = 48
        val rows = 27
        val vertBytes = ByteBuffer.allocateDirect(cols * rows * 4 * 4).order(ByteOrder.nativeOrder())
        val idxBytes = ByteBuffer.allocateDirect(cols * rows * 6 * 2).order(ByteOrder.nativeOrder())
        val idxShort = idxBytes.asShortBuffer()
        var n = 0
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                idxShort.put(n.toShort())
                idxShort.put((n + 1).toShort())
                idxShort.put((n + 2).toShort())
                idxShort.put((n + 2).toShort())
                idxShort.put((n + 1).toShort())
                idxShort.put((n + 3).toShort())
                vertBytes.put(0); vertBytes.put(0); vertBytes.put(x.toByte()); vertBytes.put(y.toByte())
                vertBytes.put(1); vertBytes.put(0); vertBytes.put(x.toByte()); vertBytes.put(y.toByte())
                vertBytes.put(0); vertBytes.put(1); vertBytes.put(x.toByte()); vertBytes.put(y.toByte())
                vertBytes.put(1); vertBytes.put(1); vertBytes.put(x.toByte()); vertBytes.put(y.toByte())
                n += 4
            }
        }
        vertBytes.flip()
        idxBytes.position(0)
        tileIndexCount = cols * rows * 6

        GLES30.glGenVertexArrays(1, tmpIds, 0)
        tileVao = tmpIds[0]
        GLES30.glGenBuffers(2, tmpIds, 0)
        tileVbo = tmpIds[0]
        tileEbo = tmpIds[1]
        GLES30.glBindVertexArray(tileVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, tileVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertBytes.capacity(), vertBytes, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_UNSIGNED_BYTE, false, 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_UNSIGNED_BYTE, false, 4, 2)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, tileEbo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxBytes.capacity(), idxBytes, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)

        // Instanced veil VAO.
        GLES30.glGenVertexArrays(1, tmpIds, 0)
        veilVao = tmpIds[0]
        GLES30.glGenBuffers(1, tmpIds, 0)
        veilVbo = tmpIds[0]
        GLES30.glBindVertexArray(veilVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, veilVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, MAX_VEIL_BOXES * 7 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, 28, 0)
        GLES30.glVertexAttribDivisor(0, 1)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 1, GLES30.GL_FLOAT, false, 28, 16)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 28, 20)
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glBindVertexArray(0)
    }

    private fun buildStaticTextures() {
        // 1. Precomputed 256x256 curl/FBM noise tile.
        val noiseFmt = if (hasFloatTargets) GLES30.GL_RGBA16F else GLES30.GL_RGBA8
        val nTarget = GlLive.target(256, 256, noiseFmt, GLES30.GL_LINEAR, GLES30.GL_REPEAT)
        nTarget.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(pNoise)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        noiseTex = nTarget

        // 2. Single-channel 256x256 R8 grain tile (first plane of assets/look/grain.tile).
        val tileAll = lookFile(app, LOOK_NOISE)
        val grainBuf = ByteBuffer.allocateDirect(GRAIN_BYTES).order(ByteOrder.nativeOrder())
        grainBuf.put(tileAll, 0, minOf(tileAll.size, GRAIN_BYTES))
        grainBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        grainTex = tmpIds[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, grainTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, 256, 256)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, grainBuf)

        // 3. 256x16 RGB10_A2 LUT.
        GLES30.glGenTextures(1, tmpIds, 0)
        lutTex = tmpIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lutTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, GlowLut.WIDTH, GlowLut.HEIGHT)
        uploadLut()

        // 4. 120x68 R8 veil target.
        veilTarget = GlLive.target(120, 68, GLES30.GL_R8, GLES30.GL_LINEAR, GLES30.GL_CLAMP_TO_EDGE)
        veilDirty = true
    }

    private fun uploadLut() {
        if (lutTex == 0) return
        GlowLut.fill(style.choice, tintHue, style.tokens, lutInts)
        lutIntBuf.clear()
        lutIntBuf.put(lutInts)
        lutDirect.position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lutTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, GlowLut.WIDTH, GlowLut.HEIGHT,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, lutDirect,
        )
    }

    private fun linkCommonPrograms() {
        pNoise = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_noise)
        pVeil = GlLive.linkProgram(app, R.raw.look_glow_veil_v, R.raw.look_glow_veil_f)

        pPanel = GlLive.linkProgram(app, R.raw.look_glow_panel_v, R.raw.look_glow_panel_f)
        uPanelColX = GLES30.glGetUniformLocation(pPanel, "colX")
        uPanelSide = GLES30.glGetUniformLocation(pPanel, "side")
        uPanelCol = GLES30.glGetUniformLocation(pPanel, "col")

        pBead = GlLive.linkProgram(app, R.raw.look_glow_bead_v, R.raw.look_glow_bead_f)
        GLES30.glUseProgram(pBead)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBead, "L"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBead, "G"), 1)
        uBeadBx = GLES30.glGetUniformLocation(pBead, "bx")
        uBeadSide = GLES30.glGetUniformLocation(pBead, "side")
        uBeadB = GLES30.glGetUniformLocation(pBead, "b")
        uBeadK = GLES30.glGetUniformLocation(pBead, "k")
    }

    private fun linkLevel0Programs() {
        pVel = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_vel)
        GLES30.glUseProgram(pVel)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVel, "V"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVel, "N"), 1)
        uVelU = GLES30.glGetUniformLocation(pVel, "U[0]")
        uVelT = GLES30.glGetUniformLocation(pVel, "t")
        uVelDt = GLES30.glGetUniformLocation(pVel, "dt")
        uVelStir = GLES30.glGetUniformLocation(pVel, "stir")
        uVelPuff = GLES30.glGetUniformLocation(pVel, "puff")

        pDiv = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_div)
        GLES30.glUseProgram(pDiv)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pDiv, "V"), 0)

        pPrs = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_prs)
        GLES30.glUseProgram(pPrs)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pPrs, "Q"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pPrs, "G"), 1)

        pGrad = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_grad)
        GLES30.glUseProgram(pGrad)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pGrad, "V"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pGrad, "Q"), 1)

        pDye = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_dye)
        GLES30.glUseProgram(pDye)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pDye, "V"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pDye, "T"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pDye, "N"), 2)
        uDyeU = GLES30.glGetUniformLocation(pDye, "U[0]")
        uDyeT = GLES30.glGetUniformLocation(pDye, "t")
        uDyeDt = GLES30.glGetUniformLocation(pDye, "dt")
        uDyeFade = GLES30.glGetUniformLocation(pDye, "fade")
        uDyeGive = GLES30.glGetUniformLocation(pDye, "give")
        uDyeRest = GLES30.glGetUniformLocation(pDye, "rest")
        uDyeOutk = GLES30.glGetUniformLocation(pDye, "outk")
        uDyeTurn = GLES30.glGetUniformLocation(pDye, "turn")
        uDyePuff = GLES30.glGetUniformLocation(pDye, "puff")
        uDyeOff = GLES30.glGetUniformLocation(pDye, "off")
        uDyeLo = GLES30.glGetUniformLocation(pDye, "lo")

        pSoft0 = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_soft)
        GLES30.glUseProgram(pSoft0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSoft0, "T"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSoft0, "N"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSoft0, "W"), 2)
        uS0U = GLES30.glGetUniformLocation(pSoft0, "U[0]")
        uS0T = GLES30.glGetUniformLocation(pSoft0, "t")
        uS0Z1 = GLES30.glGetUniformLocation(pSoft0, "z1")
        uS0Z2 = GLES30.glGetUniformLocation(pSoft0, "z2")
        uS0Bump = GLES30.glGetUniformLocation(pSoft0, "bump")
        uS0Halo = GLES30.glGetUniformLocation(pSoft0, "halo")
        uS0Hr = GLES30.glGetUniformLocation(pSoft0, "hr")
        uS0Kr = GLES30.glGetUniformLocation(pSoft0, "kR[0]")
        uS0Far = GLES30.glGetUniformLocation(pSoft0, "far[0]")
        uS0Pan = GLES30.glGetUniformLocation(pSoft0, "pan")
        uS0Rail = GLES30.glGetUniformLocation(pSoft0, "rail")
        uS0ColX = GLES30.glGetUniformLocation(pSoft0, "colX")

        pTileOne = GlLive.linkProgram(app, R.raw.look_glow_tile, R.raw.look_glow_tile_one)
        GLES30.glUseProgram(pTileOne)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOne, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOne, "L"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOne, "G"), 2)
        uT1EA = GLES30.glGetUniformLocation(pTileOne, "eA[0]")
        uT1EL = GLES30.glGetUniformLocation(pTileOne, "eL")
        uT1EB = GLES30.glGetUniformLocation(pTileOne, "eB[0]")
        uT1Side = GLES30.glGetUniformLocation(pTileOne, "side")

        pTileTwo = GlLive.linkProgram(app, R.raw.look_glow_tile, R.raw.look_glow_tile_two)
        GLES30.glUseProgram(pTileTwo)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileTwo, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileTwo, "L"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileTwo, "G"), 2)
        uT2EA = GLES30.glGetUniformLocation(pTileTwo, "eA[0]")
        uT2EL = GLES30.glGetUniformLocation(pTileTwo, "eL")
        uT2EB = GLES30.glGetUniformLocation(pTileTwo, "eB[0]")
        uT2Side = GLES30.glGetUniformLocation(pTileTwo, "side")
    }

    private fun linkLevel1Programs() {
        pSoft1 = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_soft_low)
        GLES30.glUseProgram(pSoft1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSoft1, "N"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSoft1, "W"), 1)
        uS1U = GLES30.glGetUniformLocation(pSoft1, "U[0]")
        uS1T = GLES30.glGetUniformLocation(pSoft1, "t")
        uS1Z1 = GLES30.glGetUniformLocation(pSoft1, "z1")
        uS1Z2 = GLES30.glGetUniformLocation(pSoft1, "z2")
        uS1Bump = GLES30.glGetUniformLocation(pSoft1, "bump")
        uS1Halo = GLES30.glGetUniformLocation(pSoft1, "halo")
        uS1Hr = GLES30.glGetUniformLocation(pSoft1, "hr")
        uS1Kr = GLES30.glGetUniformLocation(pSoft1, "kR[0]")
        uS1Far = GLES30.glGetUniformLocation(pSoft1, "far[0]")
        uS1Rest = GLES30.glGetUniformLocation(pSoft1, "rest")
        uS1OldRest = GLES30.glGetUniformLocation(pSoft1, "oldRest")
        uS1Pan = GLES30.glGetUniformLocation(pSoft1, "pan")
        uS1Rail = GLES30.glGetUniformLocation(pSoft1, "rail")
        uS1Ct = GLES30.glGetUniformLocation(pSoft1, "ct")
        uS1ColX = GLES30.glGetUniformLocation(pSoft1, "colX")

        pCol1 = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_col_low)
        GLES30.glUseProgram(pCol1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pCol1, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pCol1, "L"), 1)
        uColEA = GLES30.glGetUniformLocation(pCol1, "eA[0]")
        uColEL = GLES30.glGetUniformLocation(pCol1, "eL")
        uColEB = GLES30.glGetUniformLocation(pCol1, "eB[0]")

        pCull = GlLive.linkProgram(app, R.raw.look_glow_full, R.raw.look_glow_cull)
        GLES30.glUseProgram(pCull)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pCull, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pCull, "C"), 1)
        uCullEA = GLES30.glGetUniformLocation(pCull, "eA[0]")
        uCullEL = GLES30.glGetUniformLocation(pCull, "eL")

        pTileFar = GlLive.linkProgram(app, R.raw.look_glow_tile_far_v, R.raw.look_glow_tile_far_f)
        GLES30.glUseProgram(pTileFar)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileFar, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileFar, "C"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileFar, "G"), 2)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileFar, "M"), 3)
        uTFarSide = GLES30.glGetUniformLocation(pTileFar, "side")

        pTileNear = GlLive.linkProgram(app, R.raw.look_glow_tile_near_v, R.raw.look_glow_tile_near_f)
        GLES30.glUseProgram(pTileNear)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileNear, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileNear, "M"), 3)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileNear, "L"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileNear, "G"), 2)
        uTNearEA = GLES30.glGetUniformLocation(pTileNear, "eA[0]")
        uTNearEL = GLES30.glGetUniformLocation(pTileNear, "eL")
        uTNearEB = GLES30.glGetUniformLocation(pTileNear, "eB[0]")
        uTNearSide = GLES30.glGetUniformLocation(pTileNear, "side")

        pTileOld = GlLive.linkProgram(app, R.raw.look_glow_tile_old_v, R.raw.look_glow_tile_old_f)
        GLES30.glUseProgram(pTileOld)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOld, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOld, "M"), 3)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOld, "L"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pTileOld, "G"), 2)
        uTOldEA = GLES30.glGetUniformLocation(pTileOld, "eA[0]")
        uTOldEL = GLES30.glGetUniformLocation(pTileOld, "eL")
        uTOldEB = GLES30.glGetUniformLocation(pTileOld, "eB[0]")
        uTOldSide = GLES30.glGetUniformLocation(pTileOld, "side")
    }

    private fun ensureTargetsFor(want: LookLevel) {
        if (want == LookLevel.STILL) return
        val wantLight = want.isLight
        if (targetsLevel != null && targetsLevel!!.isLight == wantLight && softTarget != null) return
        releaseTargets()
        if (wantLight) {
            softTarget = GlLive.target(240, 135, GLES30.GL_RGBA8)
            colTarget = GlLive.target(240, 135, GLES30.GL_RGB10_A2)
            cullTarget = GlLive.target(48, 27, GLES30.GL_RGBA8, GLES30.GL_NEAREST)
        } else {
            v0 = GlLive.target(160, 90, GLES30.GL_RG16F)
            v1 = GlLive.target(160, 90, GLES30.GL_RG16F)
            dv = GlLive.target(160, 90, GLES30.GL_R16F)
            p0 = GlLive.target(160, 90, GLES30.GL_R16F, GLES30.GL_LINEAR, GLES30.GL_MIRRORED_REPEAT)
            p1 = GlLive.target(160, 90, GLES30.GL_R16F, GLES30.GL_LINEAR, GLES30.GL_MIRRORED_REPEAT)
            d0 = GlLive.target(480, 270, GLES30.GL_RG16F)
            d1 = GlLive.target(480, 270, GLES30.GL_RG16F)
            softTarget = GlLive.target(480, 270, GLES30.GL_RGBA16F)
            clearFluid()
            needsSmokeWarm = true
        }
        targetsLevel = want
        softDue = true
    }

    private fun clearFluid() {
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        for (target in arrayOf(v0, v1, dv, p0, p1, d0, d1)) {
            target?.bind()
            if (target != null) GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun warmSmokeSync() {
        clearFluid()
        for (i in 0 until 60) {
            state.warmStep(1f / 30f, i / 30f - 2f)
            fluidStep(1f / 30f)
        }
        needsSmokeWarm = false
        smokeWarmedScreen = activeScreen
        smokeWarmedHasColumn = activeHasColumn
    }

    /** Draws 1x1 pixel per linked program on its real target and blend mode so driver compilation finishes ahead of time. */
    private fun rehearsePrograms() {
        val tNoise = noiseTex ?: return
        for (unit in 0 until 3) GlLive.bindTex(unit, tNoise.texture)
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(0, 0, 1, 1)
        GLES30.glBindVertexArray(emptyVao)

        fun touchOffscreen(prog: Int, target: GlTarget?) {
            if (prog == 0 || target == null) return
            target.bind()
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUseProgram(prog)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }

        touchOffscreen(pVel, v1)
        touchOffscreen(pDiv, dv)
        touchOffscreen(pPrs, p1)
        touchOffscreen(pGrad, v0)
        touchOffscreen(pDye, d1)
        touchOffscreen(pSoft0, if (targetsLevel == LookLevel.FULL) softTarget else null)
        touchOffscreen(pSoft1, if (targetsLevel?.isLight == true) softTarget else null)
        touchOffscreen(pCol1, colTarget)
        touchOffscreen(pCull, cullTarget)

        veilTarget?.let { target ->
            if (pVeil != 0) {
                target.bind()
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendEquation(GLES30.GL_MAX)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
                GLES30.glUseProgram(pVeil)
                GLES30.glBindVertexArray(veilVao)
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, 6, 1)
                GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            }
        }

        // Rehearse all screen-space programs on a 1x1 offscreen RGBA8 target in their real blend modes.
        val probe = GlLive.target(1, 1, GLES30.GL_RGBA8)
        try {
            probe.bind()
            GLES30.glBindVertexArray(emptyVao)
            if (pPanel != 0) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glUseProgram(pPanel)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }
            setLightBlend()
            if (pBead != 0) {
                GLES30.glUseProgram(pBead)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }
            GLES30.glBindVertexArray(tileVao)
            for (prog in intArrayOf(pTileOne, pTileTwo, pTileFar, pTileNear, pTileOld)) {
                if (prog == 0) continue
                GLES30.glUseProgram(prog)
                GLES30.glDrawElements(GLES30.GL_TRIANGLES, 6, GLES30.GL_UNSIGNED_SHORT, 0)
            }
        } finally {
            GLES30.glBindVertexArray(0)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            probe.release()
        }
    }

    private fun releaseLevel0Targets() {
        v0?.release(); v0 = null
        v1?.release(); v1 = null
        dv?.release(); dv = null
        p0?.release(); p0 = null
        p1?.release(); p1 = null
        d0?.release(); d0 = null
        d1?.release(); d1 = null
        if (targetsLevel == LookLevel.FULL) {
            softTarget?.release(); softTarget = null
            targetsLevel = null
        }
        needsSmokeWarm = false
        smokeWarmedScreen = null
    }

    private fun releaseLevel1Targets() {
        colTarget?.release(); colTarget = null
        cullTarget?.release(); cullTarget = null
        if (targetsLevel?.isLight == true) {
            softTarget?.release(); softTarget = null
            targetsLevel = null
        }
    }

    override fun releaseTargets() {
        releaseLevel0Targets()
        releaseLevel1Targets()
        softTarget?.release(); softTarget = null
        targetsLevel = null
    }

    override fun release() {
        releaseTargets()
        noiseTex?.release(); noiseTex = null
        veilTarget?.release(); veilTarget = null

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

        grainTex = delTex(grainTex)
        lutTex = delTex(lutTex)
        tileVbo = delBuf(tileVbo)
        tileEbo = delBuf(tileEbo)
        veilVbo = delBuf(veilVbo)
        emptyVao = delVao(emptyVao)
        tileVao = delVao(tileVao)
        veilVao = delVao(veilVao)

        pNoise = delProg(pNoise)
        pVeil = delProg(pVeil)
        pPanel = delProg(pPanel)
        pBead = delProg(pBead)
        pVel = delProg(pVel)
        pDiv = delProg(pDiv)
        pPrs = delProg(pPrs)
        pGrad = delProg(pGrad)
        pDye = delProg(pDye)
        pSoft0 = delProg(pSoft0)
        pTileOne = delProg(pTileOne)
        pTileTwo = delProg(pTileTwo)
        pSoft1 = delProg(pSoft1)
        pCol1 = delProg(pCol1)
        pCull = delProg(pCull)
        pTileFar = delProg(pTileFar)
        pTileNear = delProg(pTileNear)
        pTileOld = delProg(pTileOld)
        isWarm = false
    }

    private companion object {
        const val PREF_KEY = "GLOW"
        const val WARM_STEPS = 10
        const val WARM_SLICE = 18
        const val MAX_VEIL_BOXES = 16
        const val GRAIN_BYTES = 256 * 256
        const val DEFAULT_COL_FROM = 148f
        const val DEFAULT_COL_TO = 596f

        fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    }
}
