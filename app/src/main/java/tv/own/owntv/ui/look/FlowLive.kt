package tv.own.owntv.ui.look

import android.content.Context
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import tv.own.owntv.R

/*
 * Live OpenGL ES 3.0 renderer for the approved Flow background (Step A: straight onto the screen, zero offscreen FBOs).
 *
 * Pass 1 (Transform Feedback, GL_RASTERIZER_DISCARD): evaluates ~19k line midpoints into bMid (32 bytes/point).
 *   Uses look_flow_calc_move during transitions and the lighter look_flow_calc_rest at rest.
 * Pass 2 (Instanced Catmull-Rom ribbons): draws straight onto the cleared page with premultiplied blending.
 *   Level 0 (FULL at 60 Hz, or FULL_HALF at 30 Hz on Mali-G31 class boxes): SUB = 3, full line density at native 1080p.
 *   Level 1 (LIGHT / LIGHT_HALF): SUB = 2 (look_flow_line_low_v) and 0.72 density if even 30 Hz full exceeds budget.
 * Pass 3 (optional): 8 instanced spark ribbons on film/details openings.
 *
 * Runs solely on LookThread. Zero heap allocations inside draw().
 */
internal class FlowLive(
    private val app: Context,
    private val chip: LookChip,
    private val preferences: LookPreferences,
    initialStyle: LookStyle,
) : LookLive {

    override val pattern: LookPattern = LookPattern.FLOW
    override var level: LookLevel = LookLevel.STILL
        private set
    override var isWarm: Boolean = false
        private set
    override val isChanging: Boolean get() = core.isChanging
    override val wantsHalfRate: Boolean get() = tracker.isHalfRate
    override val drawsColumn: Boolean get() = false
    override val restIntervalMs: Long = REST_INTERVAL_MS
    override val warmSteps: Int = WARM_STEPS

    private val core = FlowCore()
    override val lean get() = core.lean
    private var tracker = newTracker(LookLevel.STILL)
    private var style: LookStyle = initialStyle
    private var tintHue: LookHue? = null
    private var device: String = ""
    private var cachedLevel: LookLevel? = null
    private var pointCount = 0
    private var midAllocated = false

    // Kept CPU buffers for zero-GC uploads.
    private val tableInts = IntArray(FlowColors.TABLE_SIZE)
    private val tableDirect: ByteBuffer = ByteBuffer.allocateDirect(FlowColors.TABLE_SIZE * 4).order(ByteOrder.nativeOrder())
    private val tableIntBuf: IntBuffer = tableDirect.asIntBuffer()
    private val sparkK = FloatArray(4)
    private val sparkR = FloatArray(4)
    private val tmpIds = IntArray(4)

    // GL objects
    private var bCalc = 0
    private var bShow = 0
    private var bMid = 0
    private var vaCalc = 0
    private var vaLine = 0
    private var emptyVao = 0
    private var tfObj = 0
    private var tableTex = 0

    // Programs + cached uniform locations
    private var pMove = 0
    private var uMoveP = -1; private var uMoveQ = -1; private var uMoveO = -1; private var uMoveU = -1
    private var uMoveK = -1; private var uMoveS = -1; private var uMoveF = -1; private var uMoveH = -1
    private var uMoveZ = -1; private var uMoveT0 = -1; private var uMoveFin = -1; private var uMoveAir = -1
    private var uMovePx = -1; private var uMovePg = -1

    private var pRest = 0
    private var uRestP = -1; private var uRestU = -1; private var uRestH = -1; private var uRestZ = -1
    private var uRestPx = -1; private var uRestPg = -1

    private var pLine = 0
    private var uLinePx = -1; private var uLinePage = -1; private var uLineEd = -1; private var uLineSide = -1

    private var pLineLow = 0
    private var uLineLowPx = -1; private var uLineLowPage = -1; private var uLineLowEd = -1; private var uLineLowSide = -1

    private var pSpark = 0
    private var uSparkQ = -1; private var uSparkK = -1; private var uSparkR = -1
    private var uSparkPx = -1; private var uSparkPg = -1; private var uSparkPage = -1; private var uSparkSide = -1

    // ---- Incremental warm-up --------------------------------------------------------------------------------

    override fun warmStep(step: Int) {
        when (step) {
            0 -> {
                device = chip.deviceOf(SCREEN_WIDTH, SCREEN_HEIGHT)
                cachedLevel = preferences.levelOf(PREF_KEY, device)
            }
            1 -> if (cachedLevel != LookLevel.STILL) buildStaticGeometry()
            2 -> if (cachedLevel != LookLevel.STILL) linkPrograms()
            3 -> if (cachedLevel != LookLevel.STILL) buildColorTable()
            4 -> if (cachedLevel != LookLevel.STILL) rehearsePrograms()
        }
    }

    override fun finishWarm(preferences: LookPreferences, isSmall: Boolean): Boolean {
        if (isSmall) {
            level = LookLevel.STILL
            tracker = newTracker(LookLevel.STILL)
            isWarm = true
            return false
        }
        val stored = preferences.levelOf(PREF_KEY, device)
        cachedLevel = stored
        val chosen = stored ?: measureAndChoose(preferences)
        level = chosen
        tracker = newTracker(chosen)
        Log.i(
            LOOK_TAG,
            "flow level active: $chosen (cached=${stored != null}, halfRate=${chosen.isHalfRate}, light=${chosen.isLight})",
        )
        if (chosen == LookLevel.STILL) {
            releaseTargets()
            isWarm = true
            return false
        }
        core.setDensity(if (chosen.isLight) LIGHT_DENSITY else 1f)
        if (chosen.isLight && pLineLow == 0) linkLineLowProgram()
        if (!chosen.isLight && pLine == 0) linkLineProgram()
        core.stand(core.scene, core.seed)
        isWarm = true
        return true
    }

    private fun measureAndChoose(preferences: LookPreferences): LookLevel {
        if (pMove == 0 || pRest == 0 || pSpark == 0) linkPrograms()
        if (pLine == 0) linkLineProgram()
        ensureMidBuffer()

        val from = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
        val to = LookPage(LookScreen.LISTS, id = 1, place = 3, originY = 480f)

        core.setDensity(1f)
        core.stand(FlowScene.HOME, 1)
        core.go(from, to, explicitSeed = 2, wallX = wallX())
        repeat(9) { core.step(1f / 60f, moving = true, wallX = wallX()) }
        val ms0 = try {
            GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = false, moving = true, targetFbo = fbo)
            }
        } catch (e: LookGraphicsException) {
            Log.w(LOOK_TAG, "flow level 0 benchmark failed", e)
            chip.forgetErrors()
            Float.MAX_VALUE
        }
        Log.i(LOOK_TAG, "flow level 0 measured: $ms0 ms")

        var ms1 = Float.MAX_VALUE
        if (ms0 > FLOW_FULL_HALF_BUDGET_MS) {
            if (pLineLow == 0) linkLineLowProgram()
            core.setDensity(LIGHT_DENSITY)
            core.stand(FlowScene.HOME, 1)
            core.go(from, to, explicitSeed = 2, wallX = wallX())
            repeat(9) { core.step(1f / 60f, moving = true, wallX = wallX()) }
            ms1 = try {
                GlLive.timeOffscreen(SCREEN_WIDTH, SCREEN_HEIGHT, times = 4) { fbo ->
                    renderFrame(SCREEN_WIDTH, SCREEN_HEIGHT, isRtl = false, isLightLevel = true, moving = true, targetFbo = fbo)
                }
            } catch (e: LookGraphicsException) {
                Log.w(LOOK_TAG, "flow level 1 benchmark failed", e)
                chip.forgetErrors()
                Float.MAX_VALUE
            }
            Log.i(LOOK_TAG, "flow level 1 measured: $ms1 ms")
        }

        val chosen = LookLevel.choose(
            level0Ms = ms0,
            level1Ms = ms1,
            hasFloatTargets = false,
            isSmall = false,
            fullNeedsFloat = false,
            lightNeedsFloat = false,
            preferFullHalf = true,
            fullHalfBudgetMs = FLOW_FULL_HALF_BUDGET_MS,
        )
        val measured = chosen != LookLevel.STILL || (ms1 > 0f && ms1 < Float.MAX_VALUE)
        if (measured) preferences.keepLevel(pattern, PREF_KEY, device, chosen)
        Log.i(LOOK_TAG, "flow level chosen: $chosen (measured=$measured)")
        return chosen
    }

    // ---- Style, tint & page events --------------------------------------------------------------------------

    override fun updateStyle(style: LookStyle) {
        if (this.style == style) return
        this.style = style
        uploadColorHalf(isTide = false)
    }

    override fun setColumn(hasColumn: Boolean) = Unit

    override fun setTint(hue: LookHue?) {
        if (tintHue == hue) return
        tintHue = hue
        uploadColorHalf(isTide = core.tideOn && core.run >= 0f)
    }

    override fun stand(page: LookPage, hasColumn: Boolean) {
        // Match FlowStillPainter's exact resting seed so the still-to-live handoff never jumps to another form.
        core.stand(FlowScene.of(page), FlowStillPainter.REST_SEED)
    }

    override fun go(from: LookPage?, to: LookPage, hasColumn: Boolean) {
        core.go(from, to, wallX = wallX())
    }

    override fun tookFrame(ms: Float) {
        tracker.took(ms)
    }

    override fun endChange(preferences: LookPreferences): Boolean {
        if (!tracker.endChange()) return false
        val next = tracker.level
        Log.i(LOOK_TAG, "flow quality lowered: $level -> $next")
        level = next
        preferences.keepLevel(pattern, PREF_KEY, device, next)
        if (next == LookLevel.STILL) {
            releaseTargets()
            return true
        }
        if (next.isLight) {
            if (pLineLow == 0) linkLineLowProgram()
            core.setDensity(LIGHT_DENSITY)
        }
        return true
    }

    // ---- Per-frame rendering (zero allocations) -------------------------------------------------------------

    override fun draw(dtSec: Float, width: Int, height: Int, isRtl: Boolean, moving: Boolean) {
        if (level == LookLevel.STILL) return
        ensureMidBuffer()
        core.step(dtSec, moving = moving, wallX = wallX())
        renderFrame(width, height, isRtl, level.isLight, moving, targetFbo = 0)
    }

    private fun renderFrame(
        width: Int,
        height: Int,
        isRtl: Boolean,
        isLightLevel: Boolean,
        moving: Boolean,
        targetFbo: Int,
    ) {
        core.prepareUniforms(moving)
        val px = SCREEN_WIDTH.toFloat() / width.coerceAtLeast(1)
        val side = if (isRtl) -1f else 1f
        val pNow = core.pageNow

        // Step 1: Transform Feedback vertex calculation into bMid (no rasterization).
        val move = core.needsMoveShader
        if (move) {
            GLES30.glUseProgram(pMove)
            GLES30.glUniform4fv(uMoveP, 6, core.seen, 0)
            GLES30.glUniform4fv(uMoveQ, 6, core.seenF, 0)
            GLES30.glUniform4fv(uMoveO, 6, core.old, 0)
            GLES30.glUniform4fv(uMoveU, 36, core.uni, 0)
            GLES30.glUniform4f(uMoveK, core.since, core.ebb.toFloat(), core.inv, core.drain)
            GLES30.glUniform4fv(uMoveS, 3, core.stoneU, 0)
            GLES30.glUniform4fv(uMoveF, 10, core.frontU, 0)
            GLES30.glUniform4fv(uMoveH, 3, core.lampH, 0)
            GLES30.glUniform4fv(uMoveZ, 1, core.rip, 0)
            val gate = core.gateParams()
            GLES30.glUniform4f(uMoveT0, FlowCore.OLD_0, FlowCore.OLD_1, gate[0], 1f / gate[1])
            val endCur = if (core.kind == FlowKind.BACK) 1f else core.frontU[0]
            GLES30.glUniform4f(uMoveFin, core.fin, core.finOld, endCur, core.endOld)
            GLES30.glUniform1f(uMoveAir, 0f)
            GLES30.glUniform1f(uMovePx, px)
            GLES30.glUniform3f(uMovePg, pNow[0], pNow[1], pNow[2])
        } else {
            GLES30.glUseProgram(pRest)
            GLES30.glUniform4fv(uRestP, 6, core.seen, 0)
            GLES30.glUniform4fv(uRestU, 18, core.uni, 0)
            GLES30.glUniform4fv(uRestH, 3, core.lampH, 0)
            GLES30.glUniform4fv(uRestZ, 1, core.rip, 0)
            GLES30.glUniform1f(uRestPx, px)
            GLES30.glUniform3f(uRestPg, pNow[0], pNow[1], pNow[2])
        }

        GlLive.bindTex(0, tableTex)
        GLES30.glBindVertexArray(vaCalc)
        GLES30.glEnable(GLES30.GL_RASTERIZER_DISCARD)
        GLES30.glBindTransformFeedback(GLES30.GL_TRANSFORM_FEEDBACK, tfObj)
        GLES30.glBindBufferBase(GLES30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, bMid)
        GLES30.glBeginTransformFeedback(GLES30.GL_POINTS)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, pointCount)
        GLES30.glEndTransformFeedback()
        GLES30.glBindBufferBase(GLES30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0)
        GLES30.glBindTransformFeedback(GLES30.GL_TRANSFORM_FEEDBACK, 0)
        GLES30.glDisable(GLES30.GL_RASTERIZER_DISCARD)

        // Step 2: Instanced Catmull-Rom ribbons straight onto screen over plain page color.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(pNow[0], pNow[1], pNow[2], 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        val useLow = (isLightLevel && pLineLow != 0) || pLine == 0
        if (useLow) {
            GLES30.glUseProgram(pLineLow)
            GLES30.glUniform1f(uLineLowPx, px)
            GLES30.glUniform4f(uLineLowPage, pNow[0], pNow[1], pNow[2], 1f)
            GLES30.glUniform4f(uLineLowEd, -1e4f, 1f, 1f, 0f)
            GLES30.glUniform1f(uLineLowSide, side)
        } else {
            GLES30.glUseProgram(pLine)
            GLES30.glUniform1f(uLinePx, px)
            GLES30.glUniform4f(uLinePage, pNow[0], pNow[1], pNow[2], 1f)
            GLES30.glUniform4f(uLineEd, -1e4f, 1f, 1f, 0f)
            GLES30.glUniform1f(uLineSide, side)
        }
        val vertsPerSeg = (if (useLow) FlowCore.SUB_LIGHT else FlowCore.SUB_FULL) * 2 + 2
        GLES30.glBindVertexArray(vaLine)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, vertsPerSeg, pointCount - 3)

        // Step 3: Optional transition spark ribbons (8 instances x 80 strip vertices).
        if (core.fillSparkParams(sparkK, sparkR)) {
            GLES30.glUseProgram(pSpark)
            GlLive.bindTex(0, tableTex)
            GLES30.glUniform4fv(uSparkQ, 40, core.sparkQ, 0)
            GLES30.glUniform4f(uSparkK, sparkK[0], sparkK[1], sparkK[2], sparkK[3])
            GLES30.glUniform4f(uSparkR, sparkR[0], sparkR[1], sparkR[2], sparkR[3])
            GLES30.glUniform1f(uSparkPx, px)
            GLES30.glUniform3f(uSparkPg, pNow[0], pNow[1], pNow[2])
            GLES30.glUniform4f(uSparkPage, pNow[0], pNow[1], pNow[2], 1f)
            GLES30.glUniform1f(uSparkSide, side)
            GLES30.glBindVertexArray(emptyVao)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 80, 8)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    // ---- GL resource setup & teardown -----------------------------------------------------------------------

    private fun buildStaticGeometry() {
        val mesh = FlowCore.buildMesh(11)
        pointCount = mesh.points

        GLES30.glGenBuffers(3, tmpIds, 0)
        bCalc = tmpIds[0]
        bShow = tmpIds[1]
        bMid = tmpIds[2]

        val calcBuf = ByteBuffer.allocateDirect(mesh.calc.size * 4).order(ByteOrder.nativeOrder())
        calcBuf.asFloatBuffer().put(mesh.calc)
        calcBuf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bCalc)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.calc.size * 4, calcBuf, GLES30.GL_STATIC_DRAW)

        val showBuf = ByteBuffer.allocateDirect(mesh.show.size * 4).order(ByteOrder.nativeOrder())
        showBuf.asFloatBuffer().put(mesh.show)
        showBuf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bShow)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mesh.show.size * 4, showBuf, GLES30.GL_STATIC_DRAW)

        ensureMidBuffer()

        GLES30.glGenVertexArrays(3, tmpIds, 0)
        vaCalc = tmpIds[0]
        vaLine = tmpIds[1]
        emptyVao = tmpIds[2]

        // VAO for step 1 (transform feedback): 14 floats (56 bytes) per point.
        GLES30.glBindVertexArray(vaCalc)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bCalc)
        for (i in 0 until 3) {
            GLES30.glEnableVertexAttribArray(i)
            GLES30.glVertexAttribPointer(i, 4, GLES30.GL_FLOAT, false, 56, i * 16)
        }
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 56, 48)

        // VAO for step 2 (instanced Catmull-Rom segments from bMid and bShow).
        GLES30.glBindVertexArray(vaLine)
        fun attr(index: Int, buf: Int, size: Int, stride: Int, offset: Int) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buf)
            GLES30.glEnableVertexAttribArray(index)
            GLES30.glVertexAttribPointer(index, size, GLES30.GL_FLOAT, false, stride, offset)
            GLES30.glVertexAttribDivisor(index, 1)
        }
        attr(0, bMid, 2, 32, 0)
        attr(1, bMid, 4, 32, 32)
        attr(2, bMid, 4, 32, 64)
        attr(3, bMid, 2, 32, 96)
        attr(4, bMid, 4, 32, 48)
        attr(5, bMid, 4, 32, 80)
        attr(6, bShow, 1, 4, 4)
        attr(7, bShow, 1, 4, 8)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        GLES30.glGenTransformFeedbacks(1, tmpIds, 0)
        tfObj = tmpIds[0]
    }

    private fun ensureMidBuffer() {
        if (midAllocated || bMid == 0 || pointCount <= 0) return
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bMid)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, pointCount * 32, null, GLES30.GL_DYNAMIC_COPY)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        midAllocated = true
    }

    private fun linkPrograms() {
        val tfOut = arrayOf("a", "b")
        pMove = GlLive.linkProgram(app, R.raw.look_flow_calc_move, R.raw.look_flow_calc_f, tfOut)
        GLES30.glUseProgram(pMove)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pMove, "colors"), 0)
        uMoveP = GLES30.glGetUniformLocation(pMove, "P[0]")
        uMoveQ = GLES30.glGetUniformLocation(pMove, "Q[0]")
        uMoveO = GLES30.glGetUniformLocation(pMove, "O[0]")
        uMoveU = GLES30.glGetUniformLocation(pMove, "U[0]")
        uMoveK = GLES30.glGetUniformLocation(pMove, "K")
        uMoveS = GLES30.glGetUniformLocation(pMove, "S[0]")
        uMoveF = GLES30.glGetUniformLocation(pMove, "F[0]")
        uMoveH = GLES30.glGetUniformLocation(pMove, "H[0]")
        uMoveZ = GLES30.glGetUniformLocation(pMove, "Z")
        uMoveT0 = GLES30.glGetUniformLocation(pMove, "T0")
        uMoveFin = GLES30.glGetUniformLocation(pMove, "FIN")
        uMoveAir = GLES30.glGetUniformLocation(pMove, "AIR")
        uMovePx = GLES30.glGetUniformLocation(pMove, "px")
        uMovePg = GLES30.glGetUniformLocation(pMove, "PG")

        pRest = GlLive.linkProgram(app, R.raw.look_flow_calc_rest, R.raw.look_flow_calc_f, tfOut)
        GLES30.glUseProgram(pRest)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pRest, "colors"), 0)
        uRestP = GLES30.glGetUniformLocation(pRest, "P[0]")
        uRestU = GLES30.glGetUniformLocation(pRest, "U[0]")
        uRestH = GLES30.glGetUniformLocation(pRest, "H[0]")
        uRestZ = GLES30.glGetUniformLocation(pRest, "Z")
        uRestPx = GLES30.glGetUniformLocation(pRest, "px")
        uRestPg = GLES30.glGetUniformLocation(pRest, "PG")

        if (cachedLevel == null || cachedLevel == LookLevel.FULL || cachedLevel == LookLevel.FULL_HALF) {
            linkLineProgram()
        }
        if (cachedLevel?.isLight == true) {
            linkLineLowProgram()
        }

        pSpark = GlLive.linkProgram(app, R.raw.look_flow_spark_v, R.raw.look_flow_line_f)
        GLES30.glUseProgram(pSpark)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(pSpark, "colors"), 0)
        uSparkQ = GLES30.glGetUniformLocation(pSpark, "Q[0]")
        uSparkK = GLES30.glGetUniformLocation(pSpark, "K")
        uSparkR = GLES30.glGetUniformLocation(pSpark, "R")
        uSparkPx = GLES30.glGetUniformLocation(pSpark, "px")
        uSparkPg = GLES30.glGetUniformLocation(pSpark, "PG")
        uSparkPage = GLES30.glGetUniformLocation(pSpark, "page")
        uSparkSide = GLES30.glGetUniformLocation(pSpark, "side")
    }

    private fun linkLineProgram() {
        pLine = GlLive.linkProgram(app, R.raw.look_flow_line_v, R.raw.look_flow_line_f)
        uLinePx = GLES30.glGetUniformLocation(pLine, "px")
        uLinePage = GLES30.glGetUniformLocation(pLine, "page")
        uLineEd = GLES30.glGetUniformLocation(pLine, "ed")
        uLineSide = GLES30.glGetUniformLocation(pLine, "side")
    }

    private fun linkLineLowProgram() {
        pLineLow = GlLive.linkProgram(app, R.raw.look_flow_line_low_v, R.raw.look_flow_line_f)
        uLineLowPx = GLES30.glGetUniformLocation(pLineLow, "px")
        uLineLowPage = GLES30.glGetUniformLocation(pLineLow, "page")
        uLineLowEd = GLES30.glGetUniformLocation(pLineLow, "ed")
        uLineLowSide = GLES30.glGetUniformLocation(pLineLow, "side")
    }

    private fun buildColorTable() {
        GLES30.glGenTextures(1, tmpIds, 0)
        tableTex = tmpIds[0]
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tableTex)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGB10_A2, FlowColors.TABLE_WIDTH, FlowColors.TABLE_ROWS * 2)

        core.updateLook(style.tokens.isLight, style.choice.strength, style.tokens.page)
        FlowColors.packTable(style.choice, tintHue, style.tokens, tableInts)
        tableIntBuf.clear()
        tableIntBuf.put(tableInts)
        tableDirect.position(0)
        for (h in 0 until 2) {
            GLES30.glTexSubImage2D(
                GLES30.GL_TEXTURE_2D, 0, 0, h * FlowColors.TABLE_ROWS, FlowColors.TABLE_WIDTH, FlowColors.TABLE_ROWS,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, tableDirect,
            )
        }
    }

    private fun uploadColorHalf(isTide: Boolean) {
        if (tableTex == 0) return
        core.updateLook(style.tokens.isLight, style.choice.strength, style.tokens.page, isTide)
        FlowColors.packTable(style.choice, tintHue, style.tokens, tableInts)
        tableIntBuf.clear()
        tableIntBuf.put(tableInts)
        tableDirect.position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tableTex)
        GLES30.glTexSubImage2D(
            GLES30.GL_TEXTURE_2D, 0, 0, core.half * FlowColors.TABLE_ROWS, FlowColors.TABLE_WIDTH, FlowColors.TABLE_ROWS,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, tableDirect,
        )
    }

    /** Rehearses MOVE, REST, LINE, LINE_LOW, and SPARK on a 16x16 offscreen target so driver compilation never stalls a change. */
    private fun rehearsePrograms() {
        val probe = GlLive.target(16, 16, GLES30.GL_RGBA8)
        try {
            val from = LookPage(LookScreen.HOME, id = 0, place = 0, originY = 260f)
            val to = LookPage(LookScreen.DETAILS, id = 1, place = 1, originY = 360f)
            core.stand(FlowScene.HOME, 1)
            core.go(from, to, explicitSeed = 1, wallX = wallX())
            core.step(1f / 60f, moving = true, wallX = wallX())
            if (pLine != 0) renderFrame(16, 16, isRtl = false, isLightLevel = false, moving = true, targetFbo = probe.framebuffer)
            if (pLineLow != 0) renderFrame(16, 16, isRtl = false, isLightLevel = true, moving = true, targetFbo = probe.framebuffer)
            core.stand(FlowScene.HOME, 1)
            renderFrame(16, 16, isRtl = false, isLightLevel = pLine == 0, moving = false, targetFbo = probe.framebuffer)
        } finally {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            probe.release()
        }
    }

    private fun wallX(): Float = if (style.columnFrom > 0) style.columnFrom.toFloat() else 148f

    override fun releaseTargets() {
        // Free the ~610 KB dynamic transform feedback buffer when video covers the screen.
        if (midAllocated && bMid != 0) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bMid)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 0, null, GLES30.GL_DYNAMIC_COPY)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
            midAllocated = false
        }
    }

    override fun release() {
        releaseTargets()
        fun delBuf(id: Int): Int {
            if (id != 0) { tmpIds[0] = id; GLES30.glDeleteBuffers(1, tmpIds, 0) }
            return 0
        }
        fun delVao(id: Int): Int {
            if (id != 0) { tmpIds[0] = id; GLES30.glDeleteVertexArrays(1, tmpIds, 0) }
            return 0
        }
        fun delProg(id: Int): Int {
            if (id != 0) GLES30.glDeleteProgram(id)
            return 0
        }
        if (tfObj != 0) { tmpIds[0] = tfObj; GLES30.glDeleteTransformFeedbacks(1, tmpIds, 0); tfObj = 0 }
        if (tableTex != 0) { tmpIds[0] = tableTex; GLES30.glDeleteTextures(1, tmpIds, 0); tableTex = 0 }
        bCalc = delBuf(bCalc)
        bShow = delBuf(bShow)
        bMid = delBuf(bMid)
        vaCalc = delVao(vaCalc)
        vaLine = delVao(vaLine)
        emptyVao = delVao(emptyVao)
        pMove = delProg(pMove)
        pRest = delProg(pRest)
        pLine = delProg(pLine)
        pLineLow = delProg(pLineLow)
        pSpark = delProg(pSpark)
        isWarm = false
    }

    private fun newTracker(initial: LookLevel) = LookQualityTracker(
        initial = initial,
        fullHalfBudgetMs = FLOW_FULL_HALF_BUDGET_MS,
        preferFullHalf = true,
    )

    private companion object {
        const val PREF_KEY = "FLOW_LIVE"
        const val WARM_STEPS = 5
        const val REST_INTERVAL_MS = 20L // the next frame after this: 30 Hz at rest
        const val LIGHT_DENSITY = 0.72f
        /** Budget for native 1080p full-density Flow at 30 Hz (33.3 ms slot), leaving ~9 ms headroom on Mali-G31. */
        const val FLOW_FULL_HALF_BUDGET_MS = 24f
    }
}
