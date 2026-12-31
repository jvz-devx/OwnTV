package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.floor
import kotlin.math.max
import tv.own.owntv.R

/*
 * Live OpenGL ES 3.0 renderer for the approved Silk background (Step A: living cloth, lit thread, bloom,
 * Live TV rising reflection, and column panel under the Compose window).
 *
 * Level 0 (FULL, Shield class): 256x272 RGB10_A2 cloth strips, 480x270 -> 60x34 R11F_G11F_B10F bloom pyramid
 *   with moving grain tile (9 target switches; 1 switch on alternate rest frames).
 * Level 1 (LIGHT / LIGHT_HALF, Mali-G31 class): 192x224 RGB10_A2 cloth strips, 240x135 -> 60x34 RGB10_A2 bloom
 *   pyramid with IGN dither and no grain reads (8 target switches; 1 switch on alternate rest frames).
 *
 * Runs solely on LookThread. Zero heap allocations inside draw().
 */
internal class SilkLive(
    private val app: Context,
    private val chip: LookChip,
    private val preferences: LookPreferences,
    initialStyle: LookStyle,
) : LookLive {

    override val pattern: LookPattern = LookPattern.SILK
    override var level: LookLevel = LookLevel.STILL
        private set
    override var isWarm: Boolean = false
        private set
    override val isChanging: Boolean get() = state.isChanging
    override val wantsHalfRate: Boolean get() = tracker.isHalfRate
    override val drawsColumn: Boolean get() = true
    override val warmSteps: Int = WARM_STEPS

    private val state = SilkState()
    private val palette = SilkLut.Palette()
    private var tracker = LookQualityTracker(LookLevel.STILL)
    private var style: LookStyle = initialStyle
    private var tintHue: LookHue? = null
    private var device: String = ""
    private var hasR11FTargets = false
    private var cachedLevel: LookLevel? = null
    private var activePage: LookPage = LookPage(LookScreen.HOME)
    private var activeHasColumn = false

    // Soft cloth/bloom cadence: 60 Hz during changes, 30 Hz at rest (PERF.md rule 4).
    private var softClock = 0f
    private var softDue = true

    // Kept CPU buffers for zero-GC uploads.
    private val lutDirect: ByteBuffer = ByteBuffer.allocateDirect(SilkLut.SIZE * 4).order(ByteOrder.nativeOrder())
    private val lutIntBuf: IntBuffer = lutDirect.asIntBuffer()
    private val ribbonDirect: ByteBuffer = ByteBuffer.allocateDirect(SilkState.N * SilkState.ROWS * 4 * 4).order(ByteOrder.nativeOrder())
    private val ribbonFloatBuf: FloatBuffer = ribbonDirect.asFloatBuffer()
    private val tmpIds = IntArray(4)
    private val colorAttachment = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0)

    // Static GL meshes (VAO, VBO, EBO, indexCount) kept across video playback while EGL context stays parked.
    private class StaticMesh(val vao: Int, val vbo: Int, val ebo: Int, val indexCount: Int)

    private var emptyVao = 0
    private var vStrip: StaticMesh? = null
    private var vVeil: StaticMesh? = null
    private var vEdge: StaticMesh? = null
    private var vVeilGlow: StaticMesh? = null
    private var vEdgeGlow: StaticMesh? = null

    // Static textures.
    private var lutTex = 0
    private var ribbonTex = 0
    private var calmTex = 0
    private var grainTex = 0

    // Offscreen FBO targets (released under memory pressure / when video covers the screen via releaseTargets()).
    private var stripTarget: GlTarget? = null
    private var bloomBase: GlTarget? = null
    private val bloomDown = arrayOfNulls<GlTarget>(3)
    private val bloomUp = arrayOfNulls<GlTarget>(3)
    private var targetsLevel: LookLevel? = null

    // Compiled programs + cached uniform locations (looked up once per program).
    private var pStrip = 0
    private var uStripRow = -1
    private var uStripSide = -1
    private var uStripT = -1
    private var uStripSeed = -1
    private var uStripLum = -1
    private var uStripRoll = -1
    private var uStripPool = -1
    private var uStripPadScale = -1
    private var uStripFlash = -1

    private var pVeil = 0
    private var uVeilRow = -1
    private var uVeilSide = -1
    private var uVeilFlipX = -1
    private var uVeilPadScale = -1
    private var uVeilCw = -1
    private var uVeilHal = -1
    private var uVeilDen = -1

    private var pVeilGlow = 0
    private var uVGRow = -1
    private var uVGSide = -1
    private var uVGFlipX = -1
    private var uVGPadScale = -1
    private var uVGCw = -1

    private var pEdge = 0
    private var uEdgeRow = -1
    private var uEdgeSide = -1
    private var uEdgeFlipX = -1
    private var uEdgeLum = -1
    private var uEdgeHw = -1
    private var uEdgeCw = -1
    private var uEdgeFlash = -1
    private var uEdgeCore = -1
    private var uEdgeGlint = -1

    private var pEdgeGlow = 0
    private var uEGRow = -1
    private var uEGSide = -1
    private var uEGFlipX = -1
    private var uEGLum = -1
    private var uEGHw = -1
    private var uEGCw = -1
    private var uEGFlash = -1
    private var uEGCore = -1
    private var uEGGlint = -1
    private var uEGInvHw2 = -1
    private var uEGGain = -1

    private var pDown = 0
    private var uDownPx = -1

    private var pUp = 0
    private var uUpPx = -1
    private var uUpK = -1

    private var pBloom0 = 0
    private var uB0Sp = -1
    private var uB0FlipX = -1
    private var uB0Go = -1

    private var pBloom1 = 0
    private var uB1Sp = -1
    private var uB1FlipX = -1

    private var pPoint = 0
    private var uPtBx = -1
    private var uPtFlipX = -1
    private var uPtG = -1
    private var uPtCol = -1

    private var pHaze0 = 0
    private var uH0G = -1
    private var uH0FlipX = -1
    private var uH0Col = -1

    private var pHaze1 = 0
    private var uH1G = -1
    private var uH1FlipX = -1
    private var uH1Col = -1

    private var pPanel = 0
    private var uPanelColX = -1
    private var uPanelFlipX = -1
    private var uPanelCol = -1

    // ---- Incremental warm-up --------------------------------------------------------------------------------

    override fun warmStep(step: Int) {
        when (step) {
            0 -> {
                device = chip.deviceOf(SCREEN_WIDTH, SCREEN_HEIGHT)
                hasR11FTargets = probeR11FTarget()
                cachedLevel = preferences.levelOf(PREF_KEY, device)
                if (cachedLevel != LookLevel.STILL) buildStaticGeometry()
            }
            1 -> if (cachedLevel != LookLevel.STILL) linkCorePrograms()
            2 -> if (cachedLevel != LookLevel.STILL) linkTierPrograms()
            3 -> if (cachedLevel != LookLevel.STILL) buildStaticTextures()
            4 -> {
                if (cachedLevel == LookLevel.STILL) return
                val targetLvl = when {
                    cachedLevel == LookLevel.FULL && hasR11FTargets -> LookLevel.FULL
                    cachedLevel?.isLight == true -> cachedLevel!!
                    hasR11FTargets -> LookLevel.FULL
                    else -> LookLevel.LIGHT
                }
                ensureTargetsFor(targetLvl)
            }
            5 -> {
                if (cachedLevel == LookLevel.STILL) return
                state.reset(activePage, activeHasColumn)
                uploadRibbons()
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

        val chosen = if (stored != null && (stored != LookLevel.FULL || hasR11FTargets)) {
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

        ensureTargetsFor(chosen)
        state.reset(activePage, activeHasColumn)
        softDue = true
        softClock = 0f
        isWarm = true
        return true
    }

    private fun measureAndChoose(preferences: LookPreferences): LookLevel {
        var ms0 = Float.MAX_VALUE
        var ms1 = Float.MAX_VALUE

        // Heaviest transition frame: Menu Up to Live TV at ~220 ms (2 ribbons + rising Live TV haze + bloom + panel).
        val from = LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 542f)
        val to = LookPage(LookScreen.LIVE, id = 1, place = 1, originY = 358f)

        if (hasR11FTargets) {
            ensureTargetsFor(LookLevel.FULL)
            state.reset(from, hasColumn = true)
            state.transition(from, to, hasColumn = true)
            repeat(13) { state.step(1f / 60f) }
            ms0 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = false, runSoft = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "silk level 0 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "silk level 0 measured: $ms0 ms")
        }

        if (ms0 > LookLevel.FULL_BUDGET_MS) {
            ensureTargetsFor(LookLevel.LIGHT)
            state.reset(from, hasColumn = true)
            state.transition(from, to, hasColumn = true)
            repeat(13) { state.step(1f / 60f) }
            ms1 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = true, runSoft = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "silk level 1 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "silk level 1 measured: $ms1 ms")
        }

        val chosen = LookLevel.choose(
            level0Ms = ms0,
            level1Ms = ms1,
            hasFloatTargets = hasR11FTargets,
            isSmall = false,
            fullNeedsFloat = true,
            lightNeedsFloat = false,
        )
        preferences.keepLevel(PREF_KEY, device, chosen)
        Log.i(LOOK_TAG, "silk level chosen: $chosen")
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
        activePage = page
        activeHasColumn = hasColumn
        state.reset(page, hasColumn)
        softDue = true
        softClock = 0f
    }

    override fun go(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        activePage = to
        activeHasColumn = hasColumn
        state.transition(from, to, hasColumn)
        softDue = true
        softClock = 0f
    }

    override fun tookFrame(ms: Float) {
        tracker.took(ms)
    }

    override fun endChange(preferences: LookPreferences): Boolean {
        if (!tracker.endChange()) return false
        val next = tracker.level
        Log.i(LOOK_TAG, "silk quality lowered: $level -> $next")
        level = next
        preferences.keepLevel(PREF_KEY, device, next)
        if (next == LookLevel.STILL) {
            releaseTargets()
            return true
        }
        ensureTargetsFor(next)
        softDue = true
        return true
    }

    // ---- Per-frame rendering (zero allocation) --------------------------------------------------------------

    override fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean) {
        if (level == LookLevel.STILL) return
        ensureTargetsFor(level)

        val dt = dtSec.coerceIn(0f, 0.05f)
        if (moving || state.isChanging) {
            state.step(dt)
        }

        softClock += dt
        val runSoft = if (!state.isLying() || softDue) {
            true
        } else {
            softClock >= SOFT_REST_PERIOD_SEC
        }
        if (runSoft) {
            softClock = 0f
            softDue = false
        }

        renderFrame(width, height, isRtl, level.isLight, runSoft)
    }

    private fun renderFrame(
        width: Int,
        height: Int,
        isRtl: Boolean,
        isLightLevel: Boolean,
        runSoft: Boolean,
        targetFbo: Int = 0,
    ) {
        state.pack()
        uploadRibbons()

        if (state.anyShown && runSoft) {
            renderClothAndBloom(isLightLevel)
        }

        // Bind window surface (or offscreen benchmark FBO) and clear to exact page color.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GlLive.clearArgb(style.tokens.page)

        val flipX = if (isRtl) -1f else 1f
        val isLightTheme = style.tokens.isLight
        val padScale = if (isLightLevel) PAD_SCALE_LIGHT else PAD_SCALE_FULL

        if (state.anyShown) {
            // 1. Cloth veil + lit edge + bright tip spark per active ribbon.
            for (k in 0 until SilkState.NR) {
                if (!state.ribbonDrawn[k]) continue
                val r = state.ribbons[k]
                setVeilEdgeBlend(isLightTheme)
                drawVeil(r, flipX, padScale)
                drawEdge(r, flipX)

                val restFade = if (r.landed) smooth(0f, 0.45f, r.t - r.land) else 0f
                val homeIn = if (r.mode == SilkRibbon.MODE_HOME) smooth(0f, 0.09f, r.t) else 1f
                val tipA = r.tip * r.light * (1f - restFade) * homeIn * 0.5f
                if (tipA > 0.01f) {
                    val h = max(r.hue(r.s), state.tintMix)
                    val px = (5f * r.x[0] + r.x[1]) / 6f
                    val py = (5f * r.y[0] + r.y[1]) / 6f
                    drawPointGlow(
                        px, py, 46f, 46f,
                        mix(palette.baseSpark[0], palette.tintSpark[0], h),
                        mix(palette.baseSpark[1], palette.tintSpark[1], h),
                        mix(palette.baseSpark[2], palette.tintSpark[2], h),
                        tipA, flipX, isLightTheme,
                    )
                }
            }

            // 2. Wide bloom over tight 17-row bounding spans.
            val topBloom = bloomUp[0]
            if (topBloom != null) {
                setLightBlend(isLightTheme)
                if (isLightLevel) {
                    GLES30.glUseProgram(pBloom1)
                    GlLive.bindTex(0, topBloom.texture)
                    GLES30.glUniform2fv(uB1Sp, SilkState.BLOOM_ROWS, state.bloomSpans, 0)
                    GLES30.glUniform1f(uB1FlipX, flipX)
                } else {
                    GLES30.glUseProgram(pBloom0)
                    GlLive.bindTex(0, topBloom.texture)
                    GlLive.bindTex(1, grainTex)
                    val f = floor(state.time * 24f)
                    GLES30.glUniform2f(uB0Go, silkHash(f) * 0.5f + 0.5f, silkHash(f + 77f) * 0.5f + 0.5f)
                    GLES30.glUniform2fv(uB0Sp, SilkState.BLOOM_ROWS, state.bloomSpans, 0)
                    GLES30.glUniform1f(uB0FlipX, flipX)
                }
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, SilkState.BLOOM_ROWS * 6)
            }
        }

        // 3. Launch glow at the pressed menu tile or film poster.
        if (state.launchGlowAlpha > 0.004f) {
            val h = state.launchGlowTint
            drawPointGlow(
                state.launchGlowX, state.launchGlowY, state.launchGlowRx, state.launchGlowRy,
                mix(palette.baseHalo[0], palette.tintHalo[0], h),
                mix(palette.baseHalo[1], palette.tintHalo[1], h),
                mix(palette.baseHalo[2], palette.tintHalo[2], h),
                state.launchGlowAlpha, flipX, isLightTheme,
            )
        }

        // 4. Rising Live TV reflection (bridges the sweeping fold up to the first channel row at y=218).
        if (state.hazeActive && state.hazeAlpha > 0.002f) {
            setLightBlend(isLightTheme)
            val a = state.hazeAlpha
            if (isLightLevel) {
                GLES30.glUseProgram(pHaze1)
                GLES30.glUniform4f(uH1G, state.hazeX, state.hazeY, state.hazeRx, state.hazeRy)
                GLES30.glUniform1f(uH1FlipX, flipX)
                GLES30.glUniform3f(uH1Col, palette.hazeColor[0] * a, palette.hazeColor[1] * a, palette.hazeColor[2] * a)
            } else {
                GLES30.glUseProgram(pHaze0)
                GlLive.bindTex(0, grainTex)
                GLES30.glUniform4f(uH0G, state.hazeX, state.hazeY, state.hazeRx, state.hazeRy)
                GLES30.glUniform1f(uH0FlipX, flipX)
                GLES30.glUniform3f(uH0Col, palette.hazeColor[0] * a, palette.hazeColor[1] * a, palette.hazeColor[2] * a)
            }
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 24)
        }

        // 5. Column panel drawn over Silk (fades briefly at transition start so the thread launches visibly from x=138).
        val panAlpha = state.columnAlpha.coerceIn(0f, 1f)
        val colFrom = if (style.columnTo > style.columnFrom) style.columnFrom.toFloat() else DEFAULT_COL_FROM
        val colTo = if (style.columnTo > style.columnFrom) style.columnTo.toFloat() else DEFAULT_COL_TO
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
            GLES30.glUniform1f(uPanelFlipX, flipX)
            GLES30.glUniform4f(uPanelCol, pr, pg, pb, panAlpha)
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun uploadRibbons() {
        if (!state.anyShown || ribbonTex == 0) return
        GlLive.bindTex(0, ribbonTex)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        val stride = SilkState.ROWS * SilkState.N * 4
        for (k in 0 until SilkState.NR) {
            if (!state.ribbonDrawn[k]) continue
            ribbonFloatBuf.clear()
            ribbonFloatBuf.put(state.ribbonData, k * stride, stride)
            ribbonDirect.position(0)
            GLES30.glTexSubImage2D(
                GLES30.GL_TEXTURE_2D, 0, 0, k * SilkState.ROWS, SilkState.N, SilkState.ROWS,
                GLES30.GL_RGBA, GLES30.GL_FLOAT, ribbonDirect,
            )
        }
    }

    private fun renderClothAndBloom(isLightLevel: Boolean) {
        val tStrip = stripTarget ?: return
        val tBase = bloomBase ?: return
        val stripMesh = vStrip ?: return
        val veilGlowMesh = vVeilGlow ?: return
        val edgeGlowMesh = vEdgeGlow ?: return
        val padScale = if (isLightLevel) PAD_SCALE_LIGHT else PAD_SCALE_FULL

        // 1. Cloth folds in each active ribbon's own band of stripTarget (1 target switch).
        tStrip.bind()
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(pStrip)
        GlLive.bindTex(0, ribbonTex)
        GlLive.bindTex(1, lutTex)
        GLES30.glUniform1f(uStripT, state.time)
        GLES30.glUniform1f(uStripPadScale, padScale)
        GLES30.glUniform3f(uStripFlash, palette.flashColor[0], palette.flashColor[1], palette.flashColor[2])
        GLES30.glBindVertexArray(stripMesh.vao)
        for (k in 0 until SilkState.NR) {
            if (!state.ribbonDrawn[k]) continue
            val r = state.ribbons[k]
            GLES30.glUniform1i(uStripRow, r.id)
            GLES30.glUniform1f(uStripSide, r.side)
            GLES30.glUniform1f(uStripSeed, r.id * 3.7f + r.seed * 2f)
            GLES30.glUniform1f(uStripLum, r.lum)
            val isLivePool = r.rest === state.restLive && !r.rev
            GLES30.glUniform1f(uStripPool, if (isLivePool) 1f else 0f)
            if (isLivePool) {
                GLES30.glUniform2f(uStripRoll, state.poolAt(r), 0.6f)
            } else {
                GLES30.glUniform2f(uStripRoll, 1.15f - (r.t - r.roll) * 2.1f, r.rollA)
            }
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, stripMesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }

        // 2. Bloom seed (PO veil light + PX edge light) into bloomBase in LTR space (1 target switch).
        tBase.bind()
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)

        val egHw = if (isLightLevel) 17f else 9.4f
        val egInvHw2 = 1f / (egHw * egHw)
        val egGain = if (isLightLevel) 0.10f else 0.18f

        for (k in 0 until SilkState.NR) {
            if (!state.ribbonDrawn[k]) continue
            val r = state.ribbons[k]

            GLES30.glUseProgram(pVeilGlow)
            GlLive.bindTex(0, ribbonTex)
            GlLive.bindTex(1, calmTex)
            GlLive.bindTex(2, tStrip.texture)
            GLES30.glUniform1i(uVGRow, r.id)
            GLES30.glUniform1f(uVGSide, r.side)
            GLES30.glUniform1f(uVGFlipX, 1f)
            GLES30.glUniform1f(uVGPadScale, padScale)
            GLES30.glUniform4fv(uVGCw, 1, state.calmWeights, 0)
            GLES30.glBindVertexArray(veilGlowMesh.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, veilGlowMesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)

            GLES30.glUseProgram(pEdgeGlow)
            GlLive.bindTex(0, ribbonTex)
            GlLive.bindTex(1, calmTex)
            GlLive.bindTex(2, lutTex)
            GLES30.glUniform1i(uEGRow, r.id)
            GLES30.glUniform1f(uEGSide, r.side)
            GLES30.glUniform1f(uEGFlipX, 1f)
            GLES30.glUniform1f(uEGLum, r.lum)
            GLES30.glUniform1f(uEGHw, egHw)
            GLES30.glUniform4fv(uEGCw, 1, state.calmWeights, 0)
            GLES30.glUniform3f(uEGFlash, palette.flashColor[0], palette.flashColor[1], palette.flashColor[2])
            GLES30.glUniform3f(uEGCore, palette.coreColor[0], palette.coreColor[1], palette.coreColor[2])
            GLES30.glUniform3f(uEGGlint, palette.glintColor[0], palette.glintColor[1], palette.glintColor[2])
            GLES30.glUniform1f(uEGInvHw2, egInvHw2)
            GLES30.glUniform1f(uEGGain, egGain)
            GLES30.glBindVertexArray(edgeGlowMesh.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, edgeGlowMesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        }

        // 3. Bloom pyramid down + up (3+3 switches at L0, 2+3 switches at L1).
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(emptyVao)
        val d0 = bloomDown[0] ?: return
        val d1 = bloomDown[1] ?: return
        val d2 = bloomDown[2] ?: return
        if (!isLightLevel) downSample(tBase, d0)
        downSample(d0, d1)
        downSample(d1, d2)

        for (i in 2 downTo 0) {
            val dst = bloomUp[i] ?: continue
            val lo = if (i == 2) d2 else bloomUp[i + 1] ?: continue
            val src = bloomDown[i] ?: continue
            val w = if (i == 2) 1.25f else 0.5f
            dst.bind()
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)
            GLES30.glUseProgram(pUp)
            GlLive.bindTex(0, lo.texture)
            GlLive.bindTex(1, src.texture)
            GLES30.glUniform2f(uUpPx, w / lo.width, w / lo.height)
            GLES30.glUniform1f(uUpK, if (i == 0) BLOOM_GAIN else 0f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
    }

    private fun downSample(src: GlTarget, dst: GlTarget) {
        dst.bind()
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)
        GLES30.glUseProgram(pDown)
        GlLive.bindTex(0, src.texture)
        GLES30.glUniform2f(uDownPx, 1f / src.width, 1f / src.height)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun drawVeil(r: SilkRibbon, flipX: Float, padScale: Float) {
        val tStrip = stripTarget ?: return
        val mesh = vVeil ?: return
        val h = max(r.hue(r.si(20)), state.tintMix)
        GLES30.glUseProgram(pVeil)
        GlLive.bindTex(0, ribbonTex)
        GlLive.bindTex(1, calmTex)
        GlLive.bindTex(2, tStrip.texture)
        GLES30.glUniform1i(uVeilRow, r.id)
        GLES30.glUniform1f(uVeilSide, r.side)
        GLES30.glUniform1f(uVeilFlipX, flipX)
        GLES30.glUniform1f(uVeilPadScale, padScale)
        GLES30.glUniform4fv(uVeilCw, 1, state.calmWeights, 0)
        GLES30.glUniform3f(
            uVeilHal,
            mix(palette.baseHalo[0], palette.tintHalo[0], h) * r.lum,
            mix(palette.baseHalo[1], palette.tintHalo[1], h) * r.lum,
            mix(palette.baseHalo[2], palette.tintHalo[2], h) * r.lum,
        )
        GLES30.glUniform3f(uVeilDen, mix(0.8f, 1.087f, h), 1f - 0.403f * h, 0.936f * h)
        GLES30.glBindVertexArray(mesh.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun drawEdge(r: SilkRibbon, flipX: Float) {
        val mesh = vEdge ?: return
        GLES30.glUseProgram(pEdge)
        GlLive.bindTex(0, ribbonTex)
        GlLive.bindTex(1, calmTex)
        GlLive.bindTex(2, lutTex)
        GLES30.glUniform1i(uEdgeRow, r.id)
        GLES30.glUniform1f(uEdgeSide, r.side)
        GLES30.glUniform1f(uEdgeFlipX, flipX)
        GLES30.glUniform1f(uEdgeLum, r.lum)
        GLES30.glUniform1f(uEdgeHw, 17f)
        GLES30.glUniform4fv(uEdgeCw, 1, state.calmWeights, 0)
        GLES30.glUniform3f(uEdgeFlash, palette.flashColor[0], palette.flashColor[1], palette.flashColor[2])
        GLES30.glUniform3f(uEdgeCore, palette.coreColor[0], palette.coreColor[1], palette.coreColor[2])
        GLES30.glUniform3f(uEdgeGlint, palette.glintColor[0], palette.glintColor[1], palette.glintColor[2])
        GLES30.glBindVertexArray(mesh.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

    private fun drawPointGlow(
        x: Float, y: Float, rx: Float, ry: Float,
        r: Float, g: Float, b: Float, a: Float,
        flipX: Float, isLightTheme: Boolean,
    ) {
        setLightBlend(isLightTheme)
        GLES30.glUseProgram(pPoint)
        GLES30.glUniform4f(uPtBx, x - rx, y - ry, rx * 2f, ry * 2f)
        GLES30.glUniform1f(uPtFlipX, flipX)
        GLES30.glUniform4f(uPtG, x, y, rx, ry)
        GLES30.glUniform4f(uPtCol, r, g, b, a)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
    }

    private fun setVeilEdgeBlend(isLightTheme: Boolean) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        if (isLightTheme) {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
        } else {
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        }
    }

    private fun setLightBlend(isLightTheme: Boolean) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        if (isLightTheme) {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
        } else {
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_COLOR)
        }
    }

    // ---- Resource creation & lifecycle ----------------------------------------------------------------------

    private fun probeR11FTarget(): Boolean {
        val exts = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        if (!exts.contains("EXT_color_buffer_float")) return false
        val fbo = IntArray(1)
        val tex = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glGenTextures(1, tex, 0)
        var ok = false
        try {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R11F_G11F_B10F, 4, 4)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0,
            )
            ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE &&
                GLES30.glGetError() == GLES30.GL_NO_ERROR
        } catch (_: Throwable) {
            ok = false
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
            repeat(4) { if (GLES30.glGetError() == GLES30.GL_NO_ERROR) return@repeat }
        }
        return ok
    }

    private fun buildStaticGeometry() {
        GLES30.glGenVertexArrays(1, tmpIds, 0)
        emptyVao = tmpIds[0]
        // Triangle counts tuned so up to 3 active ribbons stay <= 7,150 triangles (under 8,000 budget).
        vStrip = buildGridMesh(SilkState.N - 1, 6, signedY = false)
        vVeil = buildGridMesh(108, 4, signedY = false)
        vEdge = buildGridMesh(108, 1, signedY = true)
        vVeilGlow = buildGridMesh(SilkState.N - 1, 2, signedY = false)
        vEdgeGlow = buildGridMesh(SilkState.N - 1, 1, signedY = true)
    }

    private fun buildGridMesh(segX: Int, segY: Int, signedY: Boolean): StaticMesh {
        val vertCount = (segX + 1) * (segY + 1)
        val indexCount = segX * segY * 6
        val vBuf = ByteBuffer.allocateDirect(vertCount * 2 * 4).order(ByteOrder.nativeOrder())
        val vFloat = vBuf.asFloatBuffer()
        for (j in 0..segX) {
            val gx = (1f - j.toFloat() / segX) * (SilkState.N - 1f)
            for (k in 0..segY) {
                val gy = if (signedY) k.toFloat() / segY * 2f - 1f else k.toFloat() / segY
                vFloat.put(gx)
                vFloat.put(gy)
            }
        }
        vBuf.position(0)

        val iBuf = ByteBuffer.allocateDirect(indexCount * 2).order(ByteOrder.nativeOrder())
        val iShort = iBuf.asShortBuffer()
        for (j in 0 until segX) {
            for (k in 0 until segY) {
                val a = j * (segY + 1) + k
                val b = a + segY + 1
                iShort.put(a.toShort())
                iShort.put(b.toShort())
                iShort.put((a + 1).toShort())
                iShort.put((a + 1).toShort())
                iShort.put(b.toShort())
                iShort.put((b + 1).toShort())
            }
        }
        iBuf.position(0)

        GLES30.glGenVertexArrays(1, tmpIds, 0)
        val vao = tmpIds[0]
        GLES30.glGenBuffers(2, tmpIds, 0)
        val vbo = tmpIds[0]
        val ebo = tmpIds[1]
        GLES30.glBindVertexArray(vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vBuf.capacity(), vBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, iBuf.capacity(), iBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        return StaticMesh(vao, vbo, ebo, indexCount)
    }

    private fun buildStaticTextures() {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        // 1. 256x2 RGB10_A2 LUT (row 0 = user Silk color, row 1 = film tint).
        GLES30.glGenTextures(1, tmpIds, 0)
        lutTex = tmpIds[0]
        GlLive.bindTex(0, lutTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, SilkLut.WIDTH, SilkLut.HEIGHT)
        uploadLut()

        // 2. 72x12 RGBA32F NEAREST ribbon chain texture (read exclusively via texelFetch in vertex shaders).
        GLES30.glGenTextures(1, tmpIds, 0)
        ribbonTex = tmpIds[0]
        GlLive.bindTex(0, ribbonTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA32F, SilkState.N, SilkState.ROWS * SilkState.NR)
        val zeroInit = ByteBuffer.allocateDirect(SilkState.N * SilkState.ROWS * SilkState.NR * 16).order(ByteOrder.nativeOrder())
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, SilkState.N, SilkState.ROWS * SilkState.NR,
            GLES30.GL_RGBA, GLES30.GL_FLOAT, zeroInit,
        )

        // 3. 96x54 RGBA8 calm mask (one channel per page layout).
        val calmBytes = ByteArray(96 * 54 * 4)
        SilkState.buildCalmMask(calmBytes)
        val calmBuf = ByteBuffer.allocateDirect(calmBytes.size).order(ByteOrder.nativeOrder())
        calmBuf.put(calmBytes)
        calmBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        calmTex = tmpIds[0]
        GlLive.bindTex(0, calmTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, 96, 54)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 96, 54, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, calmBuf)

        // 4. 256x256 R8 grain tile (reuses assets/look/grain.tile).
        val tileAll = lookFile(app, LOOK_NOISE)
        val grainBuf = ByteBuffer.allocateDirect(GRAIN_BYTES).order(ByteOrder.nativeOrder())
        grainBuf.put(tileAll, 0, minOf(tileAll.size, GRAIN_BYTES))
        grainBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        grainTex = tmpIds[0]
        GlLive.bindTex(0, grainTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, 256, 256)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, grainBuf)
    }

    private fun uploadLut() {
        SilkLut.fill(style.choice, tintHue, style.tokens, palette)
        if (lutTex == 0) return
        lutIntBuf.clear()
        lutIntBuf.put(palette.texels)
        lutDirect.position(0)
        GlLive.bindTex(0, lutTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, SilkLut.WIDTH, SilkLut.HEIGHT,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, lutDirect,
        )
    }

    private fun linkCorePrograms() {
        pStrip = GlLive.linkProgram(app, R.raw.look_silk_strip_v, R.raw.look_silk_strip_f)
        GLES30.glUseProgram(pStrip)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pStrip, "R"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pStrip, "LUT"), 1)
        uStripRow = GLES30.glGetUniformLocation(pStrip, "row")
        uStripSide = GLES30.glGetUniformLocation(pStrip, "side")
        uStripT = GLES30.glGetUniformLocation(pStrip, "T")
        uStripSeed = GLES30.glGetUniformLocation(pStrip, "seed")
        uStripLum = GLES30.glGetUniformLocation(pStrip, "lum")
        uStripRoll = GLES30.glGetUniformLocation(pStrip, "roll")
        uStripPool = GLES30.glGetUniformLocation(pStrip, "pool")
        uStripPadScale = GLES30.glGetUniformLocation(pStrip, "padScale")
        uStripFlash = GLES30.glGetUniformLocation(pStrip, "flashCol")

        pVeil = GlLive.linkProgram(app, R.raw.look_silk_veil_v, R.raw.look_silk_veil_f)
        GLES30.glUseProgram(pVeil)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeil, "R"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeil, "CM"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeil, "S"), 2)
        uVeilRow = GLES30.glGetUniformLocation(pVeil, "row")
        uVeilSide = GLES30.glGetUniformLocation(pVeil, "side")
        uVeilFlipX = GLES30.glGetUniformLocation(pVeil, "flipX")
        uVeilPadScale = GLES30.glGetUniformLocation(pVeil, "padScale")
        uVeilCw = GLES30.glGetUniformLocation(pVeil, "cw")
        uVeilHal = GLES30.glGetUniformLocation(pVeil, "hal")
        uVeilDen = GLES30.glGetUniformLocation(pVeil, "den")

        pVeilGlow = GlLive.linkProgram(app, R.raw.look_silk_veil_v, R.raw.look_silk_veil_glow_f)
        GLES30.glUseProgram(pVeilGlow)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeilGlow, "R"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeilGlow, "CM"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pVeilGlow, "S"), 2)
        uVGRow = GLES30.glGetUniformLocation(pVeilGlow, "row")
        uVGSide = GLES30.glGetUniformLocation(pVeilGlow, "side")
        uVGFlipX = GLES30.glGetUniformLocation(pVeilGlow, "flipX")
        uVGPadScale = GLES30.glGetUniformLocation(pVeilGlow, "padScale")
        uVGCw = GLES30.glGetUniformLocation(pVeilGlow, "cw")

        pEdge = GlLive.linkProgram(app, R.raw.look_silk_edge_v, R.raw.look_silk_edge_f)
        GLES30.glUseProgram(pEdge)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdge, "R"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdge, "CM"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdge, "LUT"), 2)
        uEdgeRow = GLES30.glGetUniformLocation(pEdge, "row")
        uEdgeSide = GLES30.glGetUniformLocation(pEdge, "side")
        uEdgeFlipX = GLES30.glGetUniformLocation(pEdge, "flipX")
        uEdgeLum = GLES30.glGetUniformLocation(pEdge, "lum")
        uEdgeHw = GLES30.glGetUniformLocation(pEdge, "hw")
        uEdgeCw = GLES30.glGetUniformLocation(pEdge, "cw")
        uEdgeFlash = GLES30.glGetUniformLocation(pEdge, "flashCol")
        uEdgeCore = GLES30.glGetUniformLocation(pEdge, "coreCol")
        uEdgeGlint = GLES30.glGetUniformLocation(pEdge, "glintCol")

        pEdgeGlow = GlLive.linkProgram(app, R.raw.look_silk_edge_v, R.raw.look_silk_edge_glow_f)
        GLES30.glUseProgram(pEdgeGlow)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdgeGlow, "R"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdgeGlow, "CM"), 1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pEdgeGlow, "LUT"), 2)
        uEGRow = GLES30.glGetUniformLocation(pEdgeGlow, "row")
        uEGSide = GLES30.glGetUniformLocation(pEdgeGlow, "side")
        uEGFlipX = GLES30.glGetUniformLocation(pEdgeGlow, "flipX")
        uEGLum = GLES30.glGetUniformLocation(pEdgeGlow, "lum")
        uEGHw = GLES30.glGetUniformLocation(pEdgeGlow, "hw")
        uEGCw = GLES30.glGetUniformLocation(pEdgeGlow, "cw")
        uEGFlash = GLES30.glGetUniformLocation(pEdgeGlow, "flashCol")
        uEGCore = GLES30.glGetUniformLocation(pEdgeGlow, "coreCol")
        uEGGlint = GLES30.glGetUniformLocation(pEdgeGlow, "glintCol")
        uEGInvHw2 = GLES30.glGetUniformLocation(pEdgeGlow, "invHw2")
        uEGGain = GLES30.glGetUniformLocation(pEdgeGlow, "gain")
    }

    private fun linkTierPrograms() {
        pDown = GlLive.linkProgram(app, R.raw.look_silk_full_v, R.raw.look_silk_down_f)
        GLES30.glUseProgram(pDown)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pDown, "S"), 0)
        uDownPx = GLES30.glGetUniformLocation(pDown, "px")

        pUp = GlLive.linkProgram(app, R.raw.look_silk_full_v, R.raw.look_silk_up_f)
        GLES30.glUseProgram(pUp)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pUp, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pUp, "G"), 1)
        uUpPx = GLES30.glGetUniformLocation(pUp, "px")
        uUpK = GLES30.glGetUniformLocation(pUp, "k")

        pBloom0 = GlLive.linkProgram(app, R.raw.look_silk_bloom_v, R.raw.look_silk_bloom_f)
        GLES30.glUseProgram(pBloom0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBloom0, "S"), 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBloom0, "G"), 1)
        uB0Sp = uniformArrayLocation(pBloom0, "sp")
        uB0FlipX = GLES30.glGetUniformLocation(pBloom0, "flipX")
        uB0Go = GLES30.glGetUniformLocation(pBloom0, "go")

        pBloom1 = GlLive.linkProgram(app, R.raw.look_silk_bloom_v, R.raw.look_silk_bloom_low_f)
        GLES30.glUseProgram(pBloom1)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pBloom1, "S"), 0)
        uB1Sp = uniformArrayLocation(pBloom1, "sp")
        uB1FlipX = GLES30.glGetUniformLocation(pBloom1, "flipX")

        pPoint = GlLive.linkProgram(app, R.raw.look_silk_point_v, R.raw.look_silk_point_f)
        uPtBx = GLES30.glGetUniformLocation(pPoint, "bx")
        uPtFlipX = GLES30.glGetUniformLocation(pPoint, "flipX")
        uPtG = GLES30.glGetUniformLocation(pPoint, "g")
        uPtCol = GLES30.glGetUniformLocation(pPoint, "col")

        pHaze0 = GlLive.linkProgram(app, R.raw.look_silk_haze_v, R.raw.look_silk_haze_f)
        GLES30.glUseProgram(pHaze0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pHaze0, "G"), 0)
        uH0G = GLES30.glGetUniformLocation(pHaze0, "g")
        uH0FlipX = GLES30.glGetUniformLocation(pHaze0, "flipX")
        uH0Col = GLES30.glGetUniformLocation(pHaze0, "col")

        pHaze1 = GlLive.linkProgram(app, R.raw.look_silk_haze_low_v, R.raw.look_silk_haze_low_f)
        uH1G = GLES30.glGetUniformLocation(pHaze1, "g")
        uH1FlipX = GLES30.glGetUniformLocation(pHaze1, "flipX")
        uH1Col = GLES30.glGetUniformLocation(pHaze1, "col")

        pPanel = GlLive.linkProgram(app, R.raw.look_silk_panel_v, R.raw.look_silk_panel_f)
        uPanelColX = GLES30.glGetUniformLocation(pPanel, "colX")
        uPanelFlipX = GLES30.glGetUniformLocation(pPanel, "flipX")
        uPanelCol = GLES30.glGetUniformLocation(pPanel, "col")
    }

    private fun ensureTargetsFor(want: LookLevel) {
        if (want == LookLevel.STILL) return
        val wantLight = want.isLight
        if (targetsLevel != null && targetsLevel!!.isLight == wantLight && stripTarget != null) return
        releaseTargets()

        val sw = if (wantLight) SW_LIGHT else SW_FULL
        val sh = if (wantLight) SH_LIGHT else SH_FULL
        val bloomFmt = if (wantLight) GLES30.GL_RGB10_A2 else GLES30.GL_R11F_G11F_B10F

        stripTarget = GlLive.target(sw, sh * SilkState.NR, GLES30.GL_RGB10_A2)
        bloomBase = GlLive.target(if (wantLight) 240 else 480, if (wantLight) 135 else 270, bloomFmt)

        var w = 240
        var h = 135
        for (i in 0 until 3) {
            bloomDown[i] = if (wantLight && i == 0) bloomBase else GlLive.target(w, h, bloomFmt)
            bloomUp[i] = GlLive.target(w, h, bloomFmt)
            w = (w + 1) / 2
            h = (h + 1) / 2
        }
        targetsLevel = want
        softDue = true
    }

    /** Draws 1x1 pixel per program on its real target and blend mode so driver compilation finishes ahead of time. */
    private fun rehearsePrograms() {
        val isLightLevel = targetsLevel?.isLight == true
        val isLightTheme = style.tokens.isLight
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(0, 0, 1, 1)

        renderClothAndBloom(isLightLevel)

        val probe = GlLive.target(1, 1, GLES30.GL_RGBA8)
        try {
            probe.bind()
            val r = state.ribbons[0]
            val padScale = if (isLightLevel) PAD_SCALE_LIGHT else PAD_SCALE_FULL
            setVeilEdgeBlend(isLightTheme)
            drawVeil(r, 1f, padScale)
            drawEdge(r, 1f)

            setLightBlend(isLightTheme)
            val topBloom = bloomUp[0]
            if (topBloom != null) {
                GLES30.glBindVertexArray(emptyVao)
                if (pBloom0 != 0) {
                    GLES30.glUseProgram(pBloom0)
                    GlLive.bindTex(0, topBloom.texture)
                    GlLive.bindTex(1, grainTex)
                    GLES30.glUniform2fv(uB0Sp, SilkState.BLOOM_ROWS, state.bloomSpans, 0)
                    GLES30.glUniform1f(uB0FlipX, 1f)
                    GLES30.glUniform2f(uB0Go, 0f, 0f)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
                }
                if (pBloom1 != 0) {
                    GLES30.glUseProgram(pBloom1)
                    GlLive.bindTex(0, topBloom.texture)
                    GLES30.glUniform2fv(uB1Sp, SilkState.BLOOM_ROWS, state.bloomSpans, 0)
                    GLES30.glUniform1f(uB1FlipX, 1f)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
                }
            }
            drawPointGlow(8f, 8f, 8f, 8f, 0.01f, 0.01f, 0.01f, 0.01f, 1f, isLightTheme)
            if (pHaze0 != 0) {
                GLES30.glUseProgram(pHaze0)
                GlLive.bindTex(0, grainTex)
                GLES30.glUniform4f(uH0G, 8f, 8f, 8f, 8f)
                GLES30.glUniform1f(uH0FlipX, 1f)
                GLES30.glUniform3f(uH0Col, 0.01f, 0.01f, 0.01f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 24)
            }
            if (pHaze1 != 0) {
                GLES30.glUseProgram(pHaze1)
                GLES30.glUniform4f(uH1G, 8f, 8f, 8f, 8f)
                GLES30.glUniform1f(uH1FlipX, 1f)
                GLES30.glUniform3f(uH1Col, 0.01f, 0.01f, 0.01f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 24)
            }
            if (pPanel != 0) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glUseProgram(pPanel)
                GLES30.glUniform2f(uPanelColX, 0f, 16f)
                GLES30.glUniform1f(uPanelFlipX, 1f)
                GLES30.glUniform4f(uPanelCol, 0f, 0f, 0f, 1f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            }
        } finally {
            GLES30.glBindVertexArray(0)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            probe.release()
        }
    }

    override fun releaseTargets() {
        stripTarget?.release()
        stripTarget = null
        val base = bloomBase
        for (i in 0 until 3) {
            val d = bloomDown[i]
            if (d != null && d !== base) d.release()
            bloomDown[i] = null
            bloomUp[i]?.release()
            bloomUp[i] = null
        }
        base?.release()
        bloomBase = null
        targetsLevel = null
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
        fun delMesh(mesh: StaticMesh?): StaticMesh? {
            if (mesh != null) {
                tmpIds[0] = mesh.vbo
                tmpIds[1] = mesh.ebo
                GLES30.glDeleteBuffers(2, tmpIds, 0)
                tmpIds[0] = mesh.vao
                GLES30.glDeleteVertexArrays(1, tmpIds, 0)
            }
            return null
        }
        fun delProg(id: Int): Int {
            if (id != 0) GLES30.glDeleteProgram(id)
            return 0
        }

        lutTex = delTex(lutTex)
        ribbonTex = delTex(ribbonTex)
        calmTex = delTex(calmTex)
        grainTex = delTex(grainTex)

        vStrip = delMesh(vStrip)
        vVeil = delMesh(vVeil)
        vEdge = delMesh(vEdge)
        vVeilGlow = delMesh(vVeilGlow)
        vEdgeGlow = delMesh(vEdgeGlow)
        if (emptyVao != 0) {
            tmpIds[0] = emptyVao
            GLES30.glDeleteVertexArrays(1, tmpIds, 0)
            emptyVao = 0
        }

        pStrip = delProg(pStrip)
        pVeil = delProg(pVeil)
        pVeilGlow = delProg(pVeilGlow)
        pEdge = delProg(pEdge)
        pEdgeGlow = delProg(pEdgeGlow)
        pDown = delProg(pDown)
        pUp = delProg(pUp)
        pBloom0 = delProg(pBloom0)
        pBloom1 = delProg(pBloom1)
        pPoint = delProg(pPoint)
        pHaze0 = delProg(pHaze0)
        pHaze1 = delProg(pHaze1)
        pPanel = delProg(pPanel)
        isWarm = false
    }

    private companion object {
        const val PREF_KEY = "SILK_LIVE"
        const val WARM_STEPS = 6
        const val GRAIN_BYTES = 256 * 256
        const val SW_FULL = 256
        const val SH_FULL = 68
        const val SW_LIGHT = 192
        const val SH_LIGHT = 56
        const val PAD = 2
        const val PAD_SCALE_FULL = SH_FULL.toFloat() / (SH_FULL - 2 * PAD)
        const val PAD_SCALE_LIGHT = SH_LIGHT.toFloat() / (SH_LIGHT - 2 * PAD)
        const val BLOOM_GAIN = 1.6f
        const val SOFT_REST_PERIOD_SEC = 1f / 45f
        const val DEFAULT_COL_FROM = 148f
        const val DEFAULT_COL_TO = 596f

        fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        fun uniformArrayLocation(program: Int, name: String): Int {
            val loc = GLES30.glGetUniformLocation(program, "$name[0]")
            return if (loc >= 0) loc else GLES30.glGetUniformLocation(program, name)
        }
    }
}
