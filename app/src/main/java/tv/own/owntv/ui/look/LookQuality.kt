package tv.own.owntv.ui.look

/**
 * Quality tier of a live OpenGL ES 3.0 background, chosen once per GPU and app version from an offscreen
 * measurement of its heaviest transition frame (see PERF.md section 4).
 */
internal enum class LookLevel {
    /** Full look at 60 Hz (up to 6 ms on the heaviest transition frame). */
    FULL,

    /** Full look at an even 30 Hz (native resolution, full density/subdivision) for line patterns that degrade on light tier. */
    FULL_HALF,

    /** Light look at 60 Hz (up to 10 ms on the heaviest transition frame). */
    LIGHT,

    /** Light look at an even 30 Hz (up to 20 ms on the heaviest transition frame). */
    LIGHT_HALF,

    /** Too slow, missing required float targets, or low memory: keep today's still picture with its soft change. */
    STILL;

    /** True when the light-tier shader path is used rather than the full one. */
    val isLight: Boolean get() = this == LIGHT || this == LIGHT_HALF

    /** True when changes run at every second display frame (30 Hz on a 60 Hz TV). */
    val isHalfRate: Boolean get() = this == FULL_HALF || this == LIGHT_HALF

    /** Hard per-frame budget for changes at this level, in ms. */
    val budgetMs: Float
        get() = when (this) {
            FULL -> FULL_BUDGET_MS
            FULL_HALF -> HALF_BUDGET_MS
            LIGHT -> LIGHT_BUDGET_MS
            LIGHT_HALF -> HALF_BUDGET_MS
            STILL -> 0f
        }

    /** Next lower quality tier after repeated over-budget changes. */
    fun lower(preferFullHalf: Boolean = false): LookLevel = when (this) {
        FULL -> if (preferFullHalf) FULL_HALF else LIGHT
        FULL_HALF -> LIGHT_HALF
        LIGHT -> LIGHT_HALF
        LIGHT_HALF, STILL -> STILL
    }

    companion object {
        const val FULL_BUDGET_MS = 6f
        const val LIGHT_BUDGET_MS = 10f
        const val HALF_BUDGET_MS = 20f

        /**
         * Picks the highest quality tier that fits the measured frame times:
         * - Low-memory devices always stay on [STILL].
         * - [FULL] requires [hasFloatTargets] (when [fullNeedsFloat]) and [level0Ms] <= [fullBudgetMs]: 6 ms, or more
         *   for a pattern that loses its sharp lines on the light tier.
         * - When [preferFullHalf] is true and [level0Ms] <= [fullHalfBudgetMs], picks [FULL_HALF] (native full quality
         *   at an even 30 Hz) instead of degrading geometry/density to [LIGHT] or [LIGHT_HALF].
         * - [LIGHT] requires [level1Ms] <= 10 ms (and [hasFloatTargets] only if [lightNeedsFloat]).
         * - [LIGHT_HALF] requires [level1Ms] <= 20 ms (even 30 Hz).
         * - Anything slower stays on [STILL].
         */
        fun choose(
            level0Ms: Float,
            level1Ms: Float,
            hasFloatTargets: Boolean,
            isSmall: Boolean,
            fullNeedsFloat: Boolean = true,
            lightNeedsFloat: Boolean = false,
            fullBudgetMs: Float = FULL_BUDGET_MS,
            preferFullHalf: Boolean = false,
            fullHalfBudgetMs: Float = HALF_BUDGET_MS,
        ): LookLevel {
            if (isSmall) return STILL
            val canFull = (!fullNeedsFloat || hasFloatTargets) && level0Ms > 0f
            if (canFull && level0Ms <= fullBudgetMs) return FULL
            if (preferFullHalf && canFull && level0Ms <= fullHalfBudgetMs) return FULL_HALF
            if (lightNeedsFloat && !hasFloatTargets) return STILL
            if (level1Ms > 0f && level1Ms <= LIGHT_BUDGET_MS) return LIGHT
            if (level1Ms > 0f && level1Ms <= HALF_BUDGET_MS) return LIGHT_HALF
            return STILL
        }

        fun named(name: String?): LookLevel? = entries.firstOrNull { it.name == name }
    }
}

/**
 * Runtime frame-time guard for live backgrounds. Only changes rate or quality *between* page changes so an active
 * transition never stutters mid-flight:
 * - Drops from 60 Hz to 30 Hz when the smoothed change time exceeds 11 ms, and returns below 8 ms.
 * - Lowers [level] permanently after two consecutive changes whose smoothed time exceeds [LookLevel.budgetMs].
 */
internal class LookQualityTracker(
    initial: LookLevel,
    private val fullBudgetMs: Float = LookLevel.FULL_BUDGET_MS,
    private val fullHalfBudgetMs: Float = LookLevel.HALF_BUDGET_MS,
    private val preferFullHalf: Boolean = false,
) {
    var level: LookLevel = initial
        private set

    var isHalfRate: Boolean = initial.isHalfRate
        private set

    /** Smoothed frame time of changes, in ms. */
    var ms: Float = 0f
        private set

    private var samplesInChange = 0
    private var overBudgetStreak = 0

    /** Records one measured transition frame in ms. Ignored when unknown (NaN or non-positive). */
    fun took(frameMs: Float) {
        if (frameMs.isNaN() || frameMs <= 0f) return
        ms = if (ms == 0f) frameMs else ms + (frameMs - ms) * WEIGHT
        samplesInChange++
    }

    /**
     * Evaluates the change that just finished. Returns true when [level] itself dropped (the caller should store
     * the new level and rebuild for the lower tier, or fall back to still when [LookLevel.STILL]).
     */
    fun endChange(): Boolean {
        if (samplesInChange < MIN_SAMPLES || level == LookLevel.STILL) {
            samplesInChange = 0
            return false
        }
        samplesInChange = 0

        val budget = when (level) {
            LookLevel.FULL -> fullBudgetMs
            LookLevel.FULL_HALF -> fullHalfBudgetMs
            else -> level.budgetMs
        }
        if (ms > budget) {
            overBudgetStreak++
            if (overBudgetStreak >= STRIKES_TO_LOWER) {
                level = level.lower(preferFullHalf)
                isHalfRate = level.isHalfRate
                overBudgetStreak = 0
                ms = 0f
                return true
            }
        } else {
            overBudgetStreak = 0
        }

        // Between-change 60/30 Hz hysteresis for tiers that normally run at 60 Hz.
        if (!level.isHalfRate) {
            if (!isHalfRate && ms > SLOW_MS) isHalfRate = true
            else if (isHalfRate && ms < FAST_MS) isHalfRate = false
        } else {
            isHalfRate = true
        }
        return false
    }

    private companion object {
        const val SLOW_MS = 11f
        const val FAST_MS = 8f
        const val WEIGHT = 0.15f
        const val MIN_SAMPLES = 3
        const val STRIKES_TO_LOWER = 2
    }
}
