package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import tv.own.owntv.R

/*
 * OpenGL ES 3.0 live Ribbed glass renderer running on LookThread (Step A: no blur, no page picture).
 *
 * Level 0 (FULL, Shield / strong GPUs):
 *   - 480x270 RGB10_A2 light field (scissored to lit corner at rest, 30 Hz at rest / 60 Hz in transitions).
 *   - Direct 1920x1080 25-slat instanced glass mesh with per-vertex wide soft room light (`room`).
 *   - Breathing fine menu ribs (`148x270` baked from LookRecipes.ribbedStrip) + 4x14 cell-by-cell column panel.
 *
 * Level 1 (LIGHT / LIGHT_HALF, Mali-G31 / G52 TV boxes):
 *   - 240x135 RGB10_A2 light field, 1920x270 RGB10_A2 glass target (`GT`) with folded single-read LUT,
 *     copied tightly over the lit area onto the 1920x1080 surface.
 *   - Zero float render targets required on either level (RGB10_A2 + RG8 + core ES 3.0 RGBA32F NEAREST grid).
 *
 * Light theme stores complementary absorption in the LUT and blends glass/copy with GL_ZERO, GL_ONE_MINUS_SRC_COLOR.
 * Zero per-frame heap allocations inside draw().
 */
internal class RibbedLive(
    private val app: Context,
    private val chip: LookChip,
    private val preferences: LookPreferences,
    initialStyle: LookStyle,
) : LookLive {

    override val pattern: LookPattern = LookPattern.RIBBED
    override var level: LookLevel = LookLevel.STILL
        private set
    override var isWarm: Boolean = false
        private set
    override val isChanging: Boolean
        get() = state.isChanging
    override val wantsHalfRate: Boolean
        get() = level == LookLevel.LIGHT_HALF && !state.isChanging
    override val drawsColumn: Boolean = true
    override val warmSteps: Int = WARM_STEPS

    private var style: LookStyle = initialStyle
    private var tintHue: LookHue? = null
    private var activePage: LookPage = LookPage(LookScreen.HOME)
    private var activeHasColumn: Boolean = false
    private var device: String = ""
    private var cachedLevel: LookLevel? = null

    private val state = RibbedState()
    override val lean get() = state.lean
    private var tracker = LookQualityTracker(LookLevel.STILL)
    private val lutBundle = RibbedLut.Bundle()
    private var lutUploadedLight: Boolean? = null

    private var softClock = 0f
    private var softDue = true

    // Pre-allocated direct upload buffers (zero per-frame GC).
    private val lutDirect = ByteBuffer.allocateDirect(RibbedLut.LUT_SIZE * 4).order(ByteOrder.nativeOrder())
    private val lutIntBuf: IntBuffer = lutDirect.asIntBuffer()
    private val gridDirect = ByteBuffer.allocateDirect(RibbedState.N * 16).order(ByteOrder.nativeOrder())
    private val gridFloatBuf: FloatBuffer = gridDirect.asFloatBuffer()
    private val stripBytes = ByteArray(RibbedLut.STRIP_WIDTH * RibbedLut.STRIP_HEIGHT * 4)
    private val stripDirect = ByteBuffer.allocateDirect(stripBytes.size).order(ByteOrder.nativeOrder())
    private val zero26 = FloatArray(26)
    private val tmpIds = IntArray(4)
    private val colorAttachment = intArrayOf(GLES30.GL_COLOR_ATTACHMENT0)

    // Static GL resources.
    private var emptyVao = 0
    private var lutTex = 0
    private var edgeTex = 0
    private var noiseTex = 0
    private var grainTex = 0
    private var gridTex = 0
    private var menuStripTex = 0

    // Offscreen targets (freed in releaseTargets when video covers the screen).
    private var fieldTarget: GlTarget? = null
    private var glassTarget: GlTarget? = null
    private var targetsLevel: LookLevel? = null

    // Linked programs and cached uniform locations.
    private class FieldProg(
        val prog: Int,
        val uD0: Int,
        val uD1: Int,
        val uLeft: Int,
        val uDs: Int,
        val uTime: Int,
        val uFa: Int,
        val uFb: Int,
        val uFc: Int,
    )

    private class GlassProg(
        val prog: Int,
        val hasLines: Boolean,
        val uSd: Int,
        val uRb: Int,
        val uLe: Int,
        val uSpan: Int,
        val uDp: Int,
        val uReg: Int,
        val uLine: Int,
        val uFire: Int,
        val uKk: Int,
        val uPaleT: Int,
        val uPaleF: Int,
        val uKind: Int,
        val uSh: Int,
        val uSk: Int,
        val uLens: Int,
        val uJit: Int,
        val uFlipX: Int,
    )

    private var pFDisc: FieldProg? = null
    private var pFCurtain: FieldProg? = null
    private var pFBlade: FieldProg? = null
    private var pFBack: FieldProg? = null

    private var pG00: GlassProg? = null
    private var pG10: GlassProg? = null
    private var pG01: GlassProg? = null
    private var pG11: GlassProg? = null

    private var pGL00: GlassProg? = null
    private var pGL10: GlassProg? = null
    private var pGL01: GlassProg? = null
    private var pGL11: GlassProg? = null

    private var pCopy = 0
    private var uCopyBx = -1
    private var uCopyFlipX = -1

    private var pMenu = 0
    private var uMenuColFrom = -1
    private var uMenuFlipX = -1
    private var uMenuTime = -1
    private var uMenuA = -1

    private var pPanel = 0
    private var uPanelPa = -1
    private var uPanelC = -1
    private var uPanelColX = -1
    private var uPanelFlipX = -1

    // ---- Incremental warm-up --------------------------------------------------------------------------------

    override fun warmStep(step: Int) {
        when (step) {
            0 -> {
                device = chip.deviceOf(SCREEN_WIDTH, SCREEN_HEIGHT)
                cachedLevel = preferences.levelOf(PREF_KEY, device)
                if (cachedLevel != LookLevel.STILL) buildStaticGeometryAndTextures()
            }
            1 -> if (cachedLevel != LookLevel.STILL) linkFieldPrograms()
            2 -> if (cachedLevel == null || cachedLevel == LookLevel.FULL) linkLevel0GlassPrograms()
            3 -> if (cachedLevel != LookLevel.STILL) {
                linkOverlayPrograms()
                if (cachedLevel?.isLight == true) linkLevel1GlassPrograms()
            }
            4 -> {
                if (cachedLevel == LookLevel.STILL) return
                val targetLvl = when {
                    cachedLevel == LookLevel.FULL -> LookLevel.FULL
                    cachedLevel?.isLight == true -> cachedLevel!!
                    else -> LookLevel.FULL
                }
                ensureTargetsFor(targetLvl)
                ensureLutFor(targetLvl.isLight)
            }
            5 -> {
                if (cachedLevel == LookLevel.STILL) return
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
        tracker = LookQualityTracker(chosen)
        if (chosen == LookLevel.STILL) {
            releaseTargets()
            isWarm = true
            return false
        }

        val tierChanged = targetsLevel == null || targetsLevel!!.isLight != chosen.isLight
        if (chosen.isLight && pGL00 == null) linkLevel1GlassPrograms()
        if (!chosen.isLight && pG00 == null) linkLevel0GlassPrograms()
        ensureTargetsFor(chosen)
        ensureLutFor(chosen.isLight)
        if (tierChanged) rehearsePrograms()
        state.reset(activePage, activeHasColumn)
        softDue = true
        softClock = 0f
        isWarm = true
        return true
    }

    private fun measureAndChoose(preferences: LookPreferences): LookLevel {
        var ms0 = Float.MAX_VALUE
        var ms1 = Float.MAX_VALUE

        // Heaviest transition frame: Menu Up to Live TV at ~217 ms (falling blade + splitting lines + full wall + panel).
        val from = LookPage(LookScreen.LISTS, id = 2, place = 4, originY = 542f)
        val to = LookPage(LookScreen.LIVE, id = 1, place = 1, originY = 264f)

        ensureTargetsFor(LookLevel.FULL)
        ensureLutFor(false)
        state.reset(from, hasColumn = true)
        state.transition(from, to, hasColumn = true)
        repeat(13) { state.step(1f / 60f) }
        ms0 = try {
            GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = false, runSoft = true, targetFbo = fbo)
            }
        } catch (e: LookGraphicsException) {
            Log.w(LOOK_TAG, "ribbed level 0 benchmark failed", e)
            chip.forgetErrors()
            Float.MAX_VALUE
        }
        Log.i(LOOK_TAG, "ribbed level 0 measured: $ms0 ms")

        if (ms0 > LookLevel.FULL_BUDGET_MS) {
            if (pGL00 == null) linkLevel1GlassPrograms()
            ensureTargetsFor(LookLevel.LIGHT)
            ensureLutFor(true)
            state.reset(from, hasColumn = true)
            state.transition(from, to, hasColumn = true)
            repeat(13) { state.step(1f / 60f) }
            ms1 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = true, runSoft = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "ribbed level 1 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "ribbed level 1 measured: $ms1 ms")
        }

        val chosen = LookLevel.choose(
            level0Ms = ms0,
            level1Ms = ms1,
            hasFloatTargets = true,
            isSmall = false,
            fullNeedsFloat = false,
            lightNeedsFloat = false,
        )
        val measured = chosen != LookLevel.STILL || (ms1 > 0f && ms1 < Float.MAX_VALUE)
        if (measured) preferences.keepLevel(pattern, PREF_KEY, device, chosen)
        Log.i(LOOK_TAG, "ribbed level chosen: $chosen (measured=$measured)")
        return chosen
    }

    // ---- Style, tint & page events --------------------------------------------------------------------------

    override fun updateStyle(style: LookStyle) {
        if (this.style == style) return
        val colorChanged = this.style.choice != style.choice || this.style.tokens != style.tokens
        this.style = style
        if (colorChanged) {
            rebuildLut()
            uploadMenuStrip()
            softDue = true
        }
    }

    override fun setColumn(hasColumn: Boolean) {
        activeHasColumn = hasColumn
        state.setColumn(hasColumn)
    }

    override fun setTint(hue: LookHue?) {
        if (tintHue == hue) return
        tintHue = hue
        rebuildLut()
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
        Log.i(LOOK_TAG, "ribbed quality lowered: $level -> $next")
        level = next
        preferences.keepLevel(pattern, PREF_KEY, device, next)
        if (next == LookLevel.STILL) {
            releaseTargets()
            return true
        }
        val tierChanged = targetsLevel == null || targetsLevel!!.isLight != next.isLight
        if (next.isLight && pGL00 == null) linkLevel1GlassPrograms()
        ensureTargetsFor(next)
        ensureLutFor(next.isLight)
        if (tierChanged) rehearsePrograms()
        softDue = true
        return true
    }

    // ---- Per-frame rendering (zero allocation) --------------------------------------------------------------

    override fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean) {
        if (level == LookLevel.STILL) return
        ensureTargetsFor(level)
        ensureLutFor(level.isLight)

        val dt = dtSec.coerceIn(0f, 0.05f)
        if (moving || state.isChanging) {
            state.step(dt)
        }

        softClock += dt
        val runSoft = if (!state.atRest || softDue) {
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
        val e = state.since
        val big = state.type != RibbedState.TYPE_NONE
        val hasFront = state.hasFrontLight()
        val full = big && e < (if (isLightLevel && activePage.screen == LookScreen.DETAILS) 0.75f else 1.35f)
        val lines = state.linesActive

        state.fillGrid(allLit = hasFront)
        if (lines) state.prepareEdges()

        val hasLit = state.litK1 >= 0
        if (hasLit) {
            uploadGrid(full || hasFront)
            if (runSoft) {
                renderField(hasFront)
            }
        }

        val flipX = if (isRtl) -1f else 1f
        val isLightTheme = style.tokens.isLight
        val q = floor(state.time * 24f)
        val jx = RibbedState.ribRand(q)
        val jy = RibbedState.ribRand(q + 0.5f)
        val lens = when {
            state.type == RibbedState.TYPE_UP -> 1.15f + 0.35f * smooth(0.7f, 1.4f, e)
            big -> 1.5f + 0.9f * smooth(0.03f, 0.10f, e) * (1f - smooth(0.5f, 1.4f, e))
            else -> 1.5f
        }

        // Compute tight rest bounds (or full wall during transitions).
        var k0 = 16
        var k1 = RibbedState.NS
        var ya = 720f
        if (full) {
            k0 = 0
            ya = 0f
        } else if (!hasFront && hasLit) {
            k0 = state.litK0
            k1 = state.litK1 + 1
            ya = floor(state.litY0 / 4f) * 4f
        } else if (activePage.screen == LookScreen.DETAILS) {
            k0 = 0
            ya = 780f
        }
        val drawLit = hasLit && k1 > k0

        val old = full && e < 0.17f && lines
        val gone = 1f - smooth(0f, 0.075f, e)
        val drawOld = old && gone > 0.004f
        val sides = if (lines) state.sd else RibbedState.SIDE
        val edgeBright = if (lines) state.eb else zero26

        // Level 1 renders glass into GT (1920x270 RGB10_A2) first, then blits tightly onto the window surface.
        if (isLightLevel && drawLit) {
            val tGlass = glassTarget
            val gp = selectGlassProg(isLightLevel = true, hasFront = hasFront, hasLines = lines)
            if (tGlass != null && gp != null) {
                tGlass.bind()
                GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glClearColor(0f, 0f, 0f, 0f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                bindWallCommon(gp, lens, jx, jy, flipX = 1f)
                if (full) {
                    if (drawOld) {
                        drawGlassSlice(gp, 16, RibbedState.NS, 720f, RibbedState.H, RibbedState.SIDE, zero26, -gone, -1f, true)
                        GLES30.glEnable(GLES30.GL_BLEND)
                        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
                    }
                    drawGlassSlice(gp, 0, RibbedState.NS, 0f, RibbedState.H, sides, edgeBright, if (old) 1f else 0f, -1f, true)
                } else {
                    drawGlassSlice(gp, k0, k1, ya, RibbedState.H, RibbedState.SIDE, zero26, 0f, -1f, true)
                }
            }
        }

        // Bind final target (window surface or benchmark FBO) and clear to exact page color.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GlLive.clearArgb(style.tokens.page)

        // 1. Ribbed glass light wall (Level 0 direct, Level 1 copy from GT).
        if (drawLit) {
            setLightBlend(isLightTheme)
            if (isLightLevel) {
                val tGlass = glassTarget
                if (tGlass != null && pCopy != 0) {
                    GLES30.glUseProgram(pCopy)
                    GlLive.bindTex(0, tGlass.texture)
                    GLES30.glUniform1f(uCopyFlipX, flipX)
                    if (full) {
                        GLES30.glUniform4f(uCopyBx, 0f, 0f, RibbedState.W, RibbedState.H)
                    } else {
                        val x0 = RibbedState.SIDE[k0]
                        val x1 = RibbedState.SIDE[k1]
                        GLES30.glUniform4f(uCopyBx, x0, ya, x1 - x0, RibbedState.H - ya)
                    }
                    GLES30.glBindVertexArray(emptyVao)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                }
            } else {
                val gp = selectGlassProg(isLightLevel = false, hasFront = hasFront, hasLines = lines)
                if (gp != null) {
                    bindWallCommon(gp, lens, jx, jy, flipX = flipX)
                    if (full) {
                        if (drawOld) {
                            drawGlassSlice(gp, 16, RibbedState.NS, 720f, RibbedState.H, RibbedState.SIDE, zero26, -gone, 1f, false)
                        }
                        drawGlassSlice(gp, 0, RibbedState.NS, 0f, RibbedState.H, sides, edgeBright, if (old) 1f else 0f, 1f, false)
                    } else {
                        drawGlassSlice(gp, k0, k1, ya, RibbedState.H, RibbedState.SIDE, zero26, 0f, 1f, false)
                    }
                }
            }
        }

        // 2. Fine breathing ribs on the left menu strip.
        val stripA = state.stripAlpha
        if (stripA > 0.003f && pMenu != 0 && menuStripTex != 0) {
            if (stripA >= 0.998f) {
                GLES30.glDisable(GLES30.GL_BLEND)
            } else {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            }
            val menuW = if (style.columnFrom > 0) style.columnFrom.toFloat() else DEFAULT_COL_FROM
            GLES30.glUseProgram(pMenu)
            GlLive.bindTex(0, menuStripTex)
            GLES30.glUniform1f(uMenuColFrom, menuW)
            GLES30.glUniform1f(uMenuFlipX, flipX)
            GLES30.glUniform1f(uMenuTime, state.time)
            GLES30.glUniform1f(uMenuA, stripA)
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }

        // 3. Column panel revealed cell-by-cell behind the light wave (solid at rest, matching Compose).
        if (pPanel != 0 && (!state.panelUniform || state.pap[0] > 0.002f)) {
            if (state.panelUniform && state.pap[0] >= 0.998f) {
                GLES30.glDisable(GLES30.GL_BLEND)
            } else {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            }
            val colFrom = if (style.columnTo > style.columnFrom) style.columnFrom.toFloat() else DEFAULT_COL_FROM
            val colTo = if (style.columnTo > style.columnFrom) style.columnTo.toFloat() else DEFAULT_COL_TO
            val panel = style.tokens.panel
            GLES30.glUseProgram(pPanel)
            GLES30.glUniform1fv(uPanelPa, 56, state.pap, 0)
            GLES30.glUniform3f(
                uPanelC,
                (panel shr 16 and 255) / 255f,
                (panel shr 8 and 255) / 255f,
                (panel and 255) / 255f,
            )
            GLES30.glUniform2f(uPanelColX, colFrom, colTo)
            GLES30.glUniform1f(uPanelFlipX, flipX)
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 8, 13)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun uploadGrid(fullUpload: Boolean) {
        if (gridTex == 0) return
        val r0 = if (fullUpload) 0 else max(0, state.litK0 - 1)
        val r1 = if (fullUpload) RibbedState.NS - 1 else min(RibbedState.NS - 1, state.litK1 + 1)
        val rows = r1 - r0 + 1
        if (rows <= 0) return

        val offset = r0 * RibbedState.NJ * 4
        val floats = rows * RibbedState.NJ * 4
        gridFloatBuf.clear()
        gridFloatBuf.put(state.gridData, offset, floats)
        gridDirect.position(0)
        GlLive.bindTex(UNIT_GRID, gridTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, r0, RibbedState.NJ, rows,
            GLES30.GL_RGBA, GLES30.GL_FLOAT, gridDirect,
        )
    }

    private fun renderField(hasFront: Boolean) {
        val ft = fieldTarget ?: return
        val variant = state.fieldVariant()
        val fp = when (variant) {
            RibbedState.FIELD_CURTAIN -> pFCurtain
            RibbedState.FIELD_BLADE -> pFBlade
            RibbedState.FIELD_BACK -> pFBack
            else -> pFDisc
        } ?: return

        ft.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, colorAttachment, 0)

        var scissored = false
        if (!hasFront) {
            val a = max(0, floor((RibbedState.SIDE[state.litK0] - 85f - 250f * state.litTwist) / 2160f * ft.width).toInt() - 1)
            val b = max(0, floor((state.litY0 - 35f - 150f * state.litTwist) / 1280f * ft.height).toInt() - 1)
            val sw = ft.width - a
            val sh = ft.height - b
            if (sw <= 0 || sh <= 0) return
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(a, b, sw, sh)
            scissored = true
        }

        drawFieldProgram(fp, variant)

        if (scissored) {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
    }

    private fun drawFieldProgram(fp: FieldProg, variant: Int) {
        val d0 = state.discs[0]
        val d1 = state.discs[1]
        val front = state.front

        GLES30.glUseProgram(fp.prog)
        GlLive.bindTex(UNIT_NOISE, noiseTex)
        GLES30.glUniform4f(fp.uD0, d0.x, d0.y, d0.radius, max(30f, d0.halo))
        GLES30.glUniform4f(fp.uD1, d1.x, d1.y, d1.radius, max(30f, d1.halo))
        GLES30.glUniform4f(fp.uLeft, 230f, 1190f, 0.36f * state.leftGlow, 0f)
        GLES30.glUniform4f(fp.uDs, d0.stretch, d1.stretch, 0f, 0f)
        GLES30.glUniform1f(fp.uTime, state.time)

        when (variant) {
            RibbedState.FIELD_CURTAIN -> {
                GLES30.glUniform4f(fp.uFa, front.x, front.y, front.h, 0f)
                GLES30.glUniform4f(fp.uFb, max(30f, front.halo), 60f, front.bow, front.skew)
                GLES30.glUniform4f(fp.uFc, max(40f, front.tall), front.amp, 1f, front.tilt)
            }
            RibbedState.FIELD_BLADE -> {
                GLES30.glUniform4f(fp.uFa, front.x, front.y, max(1f, front.h), front.amp)
                GLES30.glUniform4f(fp.uFb, state.ph[0], state.ph[1], state.ph[2], state.ph[3])
                GLES30.glUniform4f(fp.uFc, state.bladeInnerStart, state.bladeInnerEnd, 0f, 0f)
            }
            RibbedState.FIELD_BACK -> {
                GLES30.glUniform4f(fp.uFa, front.x, front.y, front.hx, front.hy)
                GLES30.glUniform4f(fp.uFb, max(20f, front.halo), front.rad, front.dir, front.mx)
                GLES30.glUniform4f(fp.uFc, if (state.gate > 0f) state.gate else -900f, front.amp, 70f, 90f)
            }
        }
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun selectGlassProg(isLightLevel: Boolean, hasFront: Boolean, hasLines: Boolean): GlassProg? = if (isLightLevel) {
        when {
            !hasFront && !hasLines -> pGL00
            hasFront && !hasLines -> pGL10
            !hasFront -> pGL01
            else -> pGL11
        }
    } else {
        when {
            !hasFront && !hasLines -> pG00
            hasFront && !hasLines -> pG10
            !hasFront -> pG01
            else -> pG11
        }
    }

    private fun bindWallCommon(gp: GlassProg, lens: Float, jx: Float, jy: Float, flipX: Float) {
        val ft = fieldTarget ?: return
        val d = state.discs[state.act]

        GLES30.glUseProgram(gp.prog)
        GlLive.bindTex(UNIT_F, ft.texture)
        GlLive.bindTex(UNIT_LUT, lutTex)
        GlLive.bindTex(UNIT_GRAIN, grainTex)
        GlLive.bindTex(UNIT_GRID, gridTex)
        GlLive.bindTex(UNIT_EDGE, edgeTex)

        GLES30.glUniform4f(gp.uDp, d.x, d.y, 300f + 1.4f * max(0f, d.radius), 1f - state.spread)
        if (gp.hasLines && gp.uLine >= 0) {
            GLES30.glUniform4f(gp.uLine, state.line[0], state.line[1], state.line[2], max(1f, state.line[3]))
        }
        GLES30.glUniform4f(gp.uFire, state.fire, state.fireX, state.fireY, state.fireMode.toFloat())
        GLES30.glUniform4f(gp.uKk, state.tip * 0.5f, state.menuThere, state.rid, state.liveShade)
        GLES30.glUniform3f(gp.uPaleT, lutBundle.paleBase[0], lutBundle.paleBase[1], lutBundle.paleBase[2])
        GLES30.glUniform3f(gp.uPaleF, lutBundle.paleTint[0], lutBundle.paleTint[1], lutBundle.paleTint[2])
        GLES30.glUniform4f(gp.uSh, state.sh[0], state.sh[1], state.sh[2], state.sh[3])
        GLES30.glUniform4f(gp.uSk, state.sk[0], max(1f, state.sk[1]), max(1f, state.sk[2]), state.sk[3])
        GLES30.glUniform1f(gp.uLens, lens)
        GLES30.glUniform2f(gp.uJit, jx, jy)
        GLES30.glUniform1f(gp.uFlipX, flipX)
        GLES30.glUniform2fv(gp.uSpan, 25, state.span, 0)
        if (gp.hasLines && gp.uLe >= 0) {
            GLES30.glUniform1fv(gp.uLe, 26, state.le, 0)
        }
    }

    private fun drawGlassSlice(
        gp: GlassProg,
        k0: Int,
        k1: Int,
        ya: Float,
        yb: Float,
        sides: FloatArray,
        rb: FloatArray,
        part: Float,
        flipY: Float,
        isLightLevel: Boolean,
    ) {
        if (k1 <= k0 || yb <= ya) return
        val n = max(4, ceil((yb - ya) / (if (isLightLevel) 20f else 14f)).toInt())
        GLES30.glUniform1fv(gp.uSd, 26, sides, 0)
        if (gp.hasLines && gp.uRb >= 0) {
            GLES30.glUniform1fv(gp.uRb, 26, rb, 0)
        }
        GLES30.glUniform4f(gp.uReg, k0.toFloat(), ya, yb, n.toFloat())
        GLES30.glUniform2f(gp.uKind, part, flipY)
        GLES30.glBindVertexArray(emptyVao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 2 * (n + 1), k1 - k0)
    }

    private fun setLightBlend(isLightTheme: Boolean) {
        GLES30.glEnable(GLES30.GL_BLEND)
        if (isLightTheme) {
            GLES30.glBlendFunc(GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_COLOR)
        } else {
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        }
    }

    // ---- Resource creation & lifecycle ----------------------------------------------------------------------

    private fun buildStaticGeometryAndTextures() {
        GLES30.glGenVertexArrays(1, tmpIds, 0)
        emptyVao = tmpIds[0]

        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        // 1. 256x32 RGB10_A2 LUT (sharp glass upper half + soft room lower half / folded for Level 1).
        GLES30.glGenTextures(1, tmpIds, 0)
        lutTex = tmpIds[0]
        GlLive.bindTex(UNIT_LUT, lutTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, RibbedLut.LUT_WIDTH, RibbedLut.LUT_HEIGHT)
        RibbedLut.fill(style.choice, tintHue, style.tokens, lutBundle)
        lutUploadedLight = null

        // 2. 1024x1 RGB10_A2 slat edge profile (glint, splitting line, haze).
        val edgeData = IntArray(RibbedLut.EDGE_WIDTH)
        RibbedLut.fillEdge(edgeData)
        val edgeBuf = ByteBuffer.allocateDirect(edgeData.size * 4).order(ByteOrder.nativeOrder())
        edgeBuf.asIntBuffer().put(edgeData)
        edgeBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        edgeTex = tmpIds[0]
        GlLive.bindTex(UNIT_EDGE, edgeTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, RibbedLut.EDGE_WIDTH, 1)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, RibbedLut.EDGE_WIDTH, 1,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, edgeBuf,
        )

        // 3. 128x128 RG8 seamless 3-octave value noise tile for the light field.
        val noiseBytes = ByteArray(RibbedLut.NOISE_SIZE * RibbedLut.NOISE_SIZE * 2)
        RibbedLut.fillNoise(noiseBytes)
        val noiseBuf = ByteBuffer.allocateDirect(noiseBytes.size).order(ByteOrder.nativeOrder())
        noiseBuf.put(noiseBytes)
        noiseBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        noiseTex = tmpIds[0]
        GlLive.bindTex(UNIT_NOISE, noiseTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RG8, RibbedLut.NOISE_SIZE, RibbedLut.NOISE_SIZE)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, RibbedLut.NOISE_SIZE, RibbedLut.NOISE_SIZE,
            GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, noiseBuf,
        )

        // 4. 256x256 R8 grain tile (reuses assets/look/grain.tile).
        val tileAll = lookFile(app, LOOK_NOISE)
        val grainBuf = ByteBuffer.allocateDirect(GRAIN_BYTES).order(ByteOrder.nativeOrder())
        grainBuf.put(tileAll, 0, minOf(tileAll.size, GRAIN_BYTES))
        grainBuf.position(0)
        GLES30.glGenTextures(1, tmpIds, 0)
        grainTex = tmpIds[0]
        GlLive.bindTex(UNIT_GRAIN, grainTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, 256, 256)
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 256, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, grainBuf)

        // 5. 40x25 RGBA32F NEAREST slat grid texture (read via texelFetch in vertex shaders).
        GLES30.glGenTextures(1, tmpIds, 0)
        gridTex = tmpIds[0]
        GlLive.bindTex(UNIT_GRID, gridTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA32F, RibbedState.NJ, RibbedState.NS)
        val zeroGrid = ByteBuffer.allocateDirect(RibbedState.N * 16).order(ByteOrder.nativeOrder())
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, RibbedState.NJ, RibbedState.NS,
            GLES30.GL_RGBA, GLES30.GL_FLOAT, zeroGrid,
        )

        // 6. 148x270 RGBA8 menu strip baked from LookRecipes.ribbedStrip.
        GLES30.glGenTextures(1, tmpIds, 0)
        menuStripTex = tmpIds[0]
        GlLive.bindTex(0, menuStripTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, RibbedLut.STRIP_WIDTH, RibbedLut.STRIP_HEIGHT)
        uploadMenuStrip()
    }

    private fun rebuildLut() {
        RibbedLut.fill(style.choice, tintHue, style.tokens, lutBundle)
        val wantLight = lutUploadedLight ?: (targetsLevel?.isLight == true)
        lutUploadedLight = null
        ensureLutFor(wantLight)
    }

    private fun ensureLutFor(wantLight: Boolean) {
        if (lutTex == 0 || lutUploadedLight == wantLight) return
        val src = if (wantLight) lutBundle.lutLight else lutBundle.lutFull
        lutIntBuf.clear()
        lutIntBuf.put(src)
        lutDirect.position(0)
        GlLive.bindTex(UNIT_LUT, lutTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, RibbedLut.LUT_WIDTH, RibbedLut.LUT_HEIGHT,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, lutDirect,
        )
        lutUploadedLight = wantLight
    }

    private fun uploadMenuStrip() {
        if (menuStripTex == 0) return
        RibbedLut.bakeMenuStrip(style.choice, style.tokens, { lookFile(app, it) }, stripBytes)
        stripDirect.clear()
        stripDirect.put(stripBytes)
        stripDirect.position(0)
        GlLive.bindTex(0, menuStripTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, 0, RibbedLut.STRIP_WIDTH, RibbedLut.STRIP_HEIGHT,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, stripDirect,
        )
    }

    private fun linkFieldPrograms() {
        pFDisc = bindField(GlLive.linkProgram(app, R.raw.look_ribbed_field_v, R.raw.look_ribbed_field_disc_f))
        pFCurtain = bindField(GlLive.linkProgram(app, R.raw.look_ribbed_field_v, R.raw.look_ribbed_field_curtain_f))
        pFBlade = bindField(GlLive.linkProgram(app, R.raw.look_ribbed_field_v, R.raw.look_ribbed_field_blade_f))
        pFBack = bindField(GlLive.linkProgram(app, R.raw.look_ribbed_field_v, R.raw.look_ribbed_field_back_f))
    }

    private fun bindField(prog: Int): FieldProg {
        GLES30.glUseProgram(prog)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "noise"), UNIT_NOISE)
        return FieldProg(
            prog = prog,
            uD0 = GLES30.glGetUniformLocation(prog, "d0"),
            uD1 = GLES30.glGetUniformLocation(prog, "d1"),
            uLeft = GLES30.glGetUniformLocation(prog, "left_"),
            uDs = GLES30.glGetUniformLocation(prog, "ds"),
            uTime = GLES30.glGetUniformLocation(prog, "time"),
            uFa = GLES30.glGetUniformLocation(prog, "fa"),
            uFb = GLES30.glGetUniformLocation(prog, "fb"),
            uFc = GLES30.glGetUniformLocation(prog, "fc"),
        )
    }

    private fun linkLevel0GlassPrograms() {
        pG00 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_s_v, R.raw.look_ribbed_glass_00_f), hasLines = false)
        pG10 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_sf_v, R.raw.look_ribbed_glass_10_f), hasLines = false)
        pG01 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_s_v, R.raw.look_ribbed_glass_01_f), hasLines = true)
        pG11 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_sf_v, R.raw.look_ribbed_glass_11_f), hasLines = true)
    }

    private fun linkLevel1GlassPrograms() {
        pGL00 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_low_v, R.raw.look_ribbed_glass_low_00_f), hasLines = false)
        pGL10 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_low_v, R.raw.look_ribbed_glass_low_10_f), hasLines = false)
        pGL01 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_low_v, R.raw.look_ribbed_glass_low_01_f), hasLines = true)
        pGL11 = bindGlass(GlLive.linkProgram(app, R.raw.look_ribbed_glass_low_v, R.raw.look_ribbed_glass_low_11_f), hasLines = true)

        pCopy = GlLive.linkProgram(app, R.raw.look_ribbed_copy_v, R.raw.look_ribbed_copy_f)
        GLES30.glUseProgram(pCopy)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pCopy, "T"), UNIT_T)
        uCopyBx = GLES30.glGetUniformLocation(pCopy, "bx")
        uCopyFlipX = GLES30.glGetUniformLocation(pCopy, "flipX")
    }

    private fun linkOverlayPrograms() {
        pMenu = GlLive.linkProgram(app, R.raw.look_ribbed_menu_v, R.raw.look_ribbed_menu_f)
        GLES30.glUseProgram(pMenu)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pMenu, "T"), UNIT_T)
        uMenuColFrom = GLES30.glGetUniformLocation(pMenu, "colFrom")
        uMenuFlipX = GLES30.glGetUniformLocation(pMenu, "flipX")
        uMenuTime = GLES30.glGetUniformLocation(pMenu, "time")
        uMenuA = GLES30.glGetUniformLocation(pMenu, "a")

        pPanel = GlLive.linkProgram(app, R.raw.look_ribbed_panel_v, R.raw.look_ribbed_panel_f)
        uPanelPa = GLES30.glGetUniformLocation(pPanel, "pa[0]")
        uPanelC = GLES30.glGetUniformLocation(pPanel, "c")
        uPanelColX = GLES30.glGetUniformLocation(pPanel, "colX")
        uPanelFlipX = GLES30.glGetUniformLocation(pPanel, "flipX")
    }

    private fun bindGlass(prog: Int, hasLines: Boolean): GlassProg {
        GLES30.glUseProgram(prog)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "F"), UNIT_F)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "U"), UNIT_LUT)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "grain"), UNIT_GRAIN)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "grid"), UNIT_GRID)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "E"), UNIT_EDGE)
        return GlassProg(
            prog = prog,
            hasLines = hasLines,
            uSd = GLES30.glGetUniformLocation(prog, "sd[0]"),
            uRb = GLES30.glGetUniformLocation(prog, "rb[0]"),
            uLe = GLES30.glGetUniformLocation(prog, "le[0]"),
            uSpan = GLES30.glGetUniformLocation(prog, "span[0]"),
            uDp = GLES30.glGetUniformLocation(prog, "dp"),
            uReg = GLES30.glGetUniformLocation(prog, "reg"),
            uLine = GLES30.glGetUniformLocation(prog, "line"),
            uFire = GLES30.glGetUniformLocation(prog, "fire"),
            uKk = GLES30.glGetUniformLocation(prog, "kk"),
            uPaleT = GLES30.glGetUniformLocation(prog, "paleT"),
            uPaleF = GLES30.glGetUniformLocation(prog, "paleF"),
            uKind = GLES30.glGetUniformLocation(prog, "kind"),
            uSh = GLES30.glGetUniformLocation(prog, "sh"),
            uSk = GLES30.glGetUniformLocation(prog, "sk"),
            uLens = GLES30.glGetUniformLocation(prog, "lens"),
            uJit = GLES30.glGetUniformLocation(prog, "jit"),
            uFlipX = GLES30.glGetUniformLocation(prog, "flipX"),
        )
    }

    private fun ensureTargetsFor(want: LookLevel) {
        if (want == LookLevel.STILL) return
        val wantLight = want.isLight
        if (targetsLevel != null && targetsLevel!!.isLight == wantLight && fieldTarget != null) return
        releaseTargets()

        fieldTarget = GlLive.target(
            width = if (wantLight) 240 else 480,
            height = if (wantLight) 135 else 270,
            internalFormat = GLES30.GL_RGB10_A2,
        )
        if (wantLight) {
            glassTarget = GlLive.target(
                width = SCREEN_WIDTH,
                height = 270,
                internalFormat = GLES30.GL_RGB10_A2,
            )
        }
        targetsLevel = want
        softDue = true
    }

    /** Draws 1x1 pixel per program on its real target and blend mode so driver compilation finishes ahead of time. */
    private fun rehearsePrograms() {
        val ft = fieldTarget ?: return
        val isLightLevel = targetsLevel?.isLight == true
        val isLightTheme = style.tokens.isLight
        if (!isWarm) state.reset(activePage, activeHasColumn)
        state.fillGrid(allLit = true)
        uploadGrid(fullUpload = true)

        GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
        GLES30.glScissor(0, 0, 1, 1)

        // 1. Rehearse all 4 light-field shaders into FT.
        ft.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        pFDisc?.let { drawFieldProgram(it, RibbedState.FIELD_DISC) }
        pFCurtain?.let { drawFieldProgram(it, RibbedState.FIELD_CURTAIN) }
        pFBlade?.let { drawFieldProgram(it, RibbedState.FIELD_BLADE) }
        pFBack?.let { drawFieldProgram(it, RibbedState.FIELD_BACK) }

        // 2. Rehearse Level 1 glass shaders into GT if active.
        val gt = glassTarget
        if (isLightLevel && gt != null) {
            gt.bind()
            for (gp in arrayOf(pGL00, pGL10, pGL01, pGL11)) {
                if (gp == null) continue
                bindWallCommon(gp, 1.5f, 0f, 0f, 1f)
                GLES30.glDisable(GLES30.GL_BLEND)
                drawGlassSlice(gp, 0, 1, 0f, 64f, RibbedState.SIDE, zero26, 0f, -1f, true)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
                drawGlassSlice(gp, 0, 1, 0f, 64f, RibbedState.SIDE, zero26, 0f, -1f, true)
            }
        }

        // 3. Rehearse screen-space programs on a 1x1 offscreen RGBA8 target in their real blend modes.
        val probe = GlLive.target(1, 1, GLES30.GL_RGBA8)
        try {
            probe.bind()
            setLightBlend(isLightTheme)
            if (isLightLevel && gt != null && pCopy != 0) {
                GLES30.glUseProgram(pCopy)
                GlLive.bindTex(0, gt.texture)
                GLES30.glUniform4f(uCopyBx, 0f, 0f, RibbedState.W, RibbedState.H)
                GLES30.glUniform1f(uCopyFlipX, 1f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            } else if (!isLightLevel) {
                for (gp in arrayOf(pG00, pG10, pG01, pG11)) {
                    if (gp == null) continue
                    bindWallCommon(gp, 1.5f, 0f, 0f, 1f)
                    drawGlassSlice(gp, 0, 1, 0f, 64f, RibbedState.SIDE, zero26, 0f, 1f, false)
                }
            }
            if (pMenu != 0 && menuStripTex != 0) {
                GLES30.glUseProgram(pMenu)
                GlLive.bindTex(0, menuStripTex)
                GLES30.glUniform1f(uMenuColFrom, DEFAULT_COL_FROM)
                GLES30.glUniform1f(uMenuFlipX, 1f)
                GLES30.glUniform1f(uMenuTime, 0f)
                GLES30.glUniform1f(uMenuA, 1f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
            if (pPanel != 0) {
                GLES30.glUseProgram(pPanel)
                GLES30.glUniform1fv(uPanelPa, 56, state.pap, 0)
                GLES30.glUniform3f(uPanelC, 0.05f, 0.05f, 0.05f)
                GLES30.glUniform2f(uPanelColX, DEFAULT_COL_FROM, DEFAULT_COL_TO)
                GLES30.glUniform1f(uPanelFlipX, 1f)
                GLES30.glBindVertexArray(emptyVao)
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 8, 1)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 8, 1)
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
        fieldTarget?.release()
        fieldTarget = null
        glassTarget?.release()
        glassTarget = null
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
        fun delProg(id: Int): Int {
            if (id != 0) GLES30.glDeleteProgram(id)
            return 0
        }

        lutTex = delTex(lutTex)
        edgeTex = delTex(edgeTex)
        noiseTex = delTex(noiseTex)
        grainTex = delTex(grainTex)
        gridTex = delTex(gridTex)
        menuStripTex = delTex(menuStripTex)
        lutUploadedLight = null

        if (emptyVao != 0) {
            tmpIds[0] = emptyVao
            GLES30.glDeleteVertexArrays(1, tmpIds, 0)
            emptyVao = 0
        }

        pFDisc?.let { delProg(it.prog) }; pFDisc = null
        pFCurtain?.let { delProg(it.prog) }; pFCurtain = null
        pFBlade?.let { delProg(it.prog) }; pFBlade = null
        pFBack?.let { delProg(it.prog) }; pFBack = null

        pG00?.let { delProg(it.prog) }; pG00 = null
        pG10?.let { delProg(it.prog) }; pG10 = null
        pG01?.let { delProg(it.prog) }; pG01 = null
        pG11?.let { delProg(it.prog) }; pG11 = null

        pGL00?.let { delProg(it.prog) }; pGL00 = null
        pGL10?.let { delProg(it.prog) }; pGL10 = null
        pGL01?.let { delProg(it.prog) }; pGL01 = null
        pGL11?.let { delProg(it.prog) }; pGL11 = null

        pCopy = delProg(pCopy)
        pMenu = delProg(pMenu)
        pPanel = delProg(pPanel)
        isWarm = false
    }

    private companion object {
        const val PREF_KEY = "RIBBED_LIVE"
        const val WARM_STEPS = 6
        const val GRAIN_BYTES = 256 * 256
        const val SOFT_REST_PERIOD_SEC = 0.03f // 30 Hz, a little under two frames so a rounding never makes it three
        const val DEFAULT_COL_FROM = 148f
        const val DEFAULT_COL_TO = 596f

        const val UNIT_F = 0
        const val UNIT_T = 0
        const val UNIT_LUT = 1
        const val UNIT_GRAIN = 2
        const val UNIT_GRID = 3
        const val UNIT_EDGE = 4
        const val UNIT_NOISE = 5
    }
}
