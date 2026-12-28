package tv.own.owntv.ui.look

/** The numbers of the looks. Made by tools/look/make.mjs from its recipes: do not edit by hand. */
internal object LookRecipes {
    val silkDark = LookList(
        rows = listOf(
            LookRow(light = 0.15567f, chroma = 0f, turn = 0f),
            LookRow(light = 0.23f, chroma = 0.55f, turn = -1f),
            LookRow(light = 0.36f, chroma = 0.85f, turn = -0.6f),
            LookRow(light = 0.52f, chroma = 1f, turn = 0f),
            LookRow(light = 0.45f, chroma = 0.95f, turn = 0.6f),
            LookRow(light = 0.26f, chroma = 0.7f, turn = 1f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.135f, mostChroma = 1f, spread = 30f, turn = 8f, warm = 0f,
    )

    val silkLight = LookList(
        rows = listOf(
            LookRow(light = 0.96473f, chroma = 0f, turn = 0f),
            LookRow(light = 0.93f, chroma = 0.288f, turn = -1f),
            LookRow(light = 0.88f, chroma = 0.54f, turn = -0.6f),
            LookRow(light = 0.82f, chroma = 0.72f, turn = 0f),
            LookRow(light = 0.87f, chroma = 0.576f, turn = 0.6f),
            LookRow(light = 0.93f, chroma = 0.324f, turn = 1f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.09f, mostChroma = 0.115f, spread = 22f, turn = 8f, warm = 0f,
    )

    val silkStage = LookPicture(
        dark = "silk-stage-dark.look", light = "silk-stage-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 1f,
    )

    val silkShow = LookPicture(
        dark = "silk-show-dark.look", light = "silk-show-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    val silkQuiet = LookPicture(
        dark = "silk-quiet-dark.look", light = "silk-quiet-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    /** Large, over the whole screen, for the introduction. It has only a net and a far picture. */
    val silkOpen = LookPicture(
        dark = "silk-open-dark.look", light = "silk-open-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    val grainDark = LookList(
        rows = listOf(
            LookRow(light = 0.15567f, chroma = 0f, turn = 0f),
            LookRow(light = 0.199f, chroma = 0.45f, turn = 0.9f),
            LookRow(light = 0.2885f, chroma = 0.8f, turn = 0.8f),
            LookRow(light = 0.4314f, chroma = 1.05f, turn = 0.4f),
            LookRow(light = 0.6307f, chroma = 1.1f, turn = 0f),
            LookRow(light = 0.82f, chroma = 0.85f, turn = -0.35f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.13f, mostChroma = 0.17f, spread = 26f, turn = 0f, warm = 0.3f,
    )

    val grainLight = LookList(
        rows = listOf(
            LookRow(light = 0.96473f, chroma = 0f, turn = 0f),
            LookRow(light = 0.945f, chroma = 0.25f, turn = -0.5f),
            LookRow(light = 0.9153f, chroma = 0.5f, turn = -0.3f),
            LookRow(light = 0.8791f, chroma = 0.72f, turn = -0.1f),
            LookRow(light = 0.8395f, chroma = 0.86f, turn = 0.1f),
            LookRow(light = 0.8f, chroma = 0.95f, turn = 0.3f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.085f, mostChroma = 0.115f, spread = 26f, turn = 0f, warm = 0.3f,
    )

    val grainHero = LookPicture(
        dark = "grain-hero-dark.look", light = "grain-hero-light.look",
        left = 0, top = 180, width = 1920, height = 900, column = 0f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.22f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val grainStart = LookPicture(
        dark = "grain-start-dark.look", light = "grain-start-light.look",
        left = 0, top = 840, width = 1920, height = 240, column = 1f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.22f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val grainLow = LookPicture(
        dark = "grain-low-dark.look", light = "grain-low-light.look",
        left = 596, top = 740, width = 1324, height = 340, column = 0f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.22f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    /** Large, over the whole screen, for the introduction. It has only a net and a far picture. */
    val grainOpen = LookPicture(
        dark = "grain-open-dark.look", light = "grain-open-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.22f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val ribbedDark = LookList(
        rows = listOf(
            LookRow(light = 0.15567f, chroma = 0f, turn = 0f),
            LookRow(light = 0.25f, chroma = 0.62f, turn = 0f),
            LookRow(light = 0.43f, chroma = 0.95f, turn = 0f),
            LookRow(light = 0.65f, chroma = 0.34f, turn = 0f),
            LookRow(light = 0.47f, chroma = 0.8f, turn = 180f),
            LookRow(light = 0.165f, chroma = 0.2f, turn = 180f),
        ),
        places = floatArrayOf(0f, 0.26f, 0.5f, 0.6f, 0.67f, 0.8f),
        leastChroma = 0.135f, mostChroma = 1f, spread = 0f, turn = 0f, warm = 0f,
    )

    val ribbedLight = LookList(
        rows = listOf(
            LookRow(light = 0.96473f, chroma = 0f, turn = 0f),
            LookRow(light = 0.925f, chroma = 0.26f, turn = 0f),
            LookRow(light = 0.85f, chroma = 0.5525f, turn = 0f),
            LookRow(light = 0.985f, chroma = 0.052f, turn = 0f),
            LookRow(light = 0.88f, chroma = 0.3575f, turn = 180f),
            LookRow(light = 0.952f, chroma = 0.065f, turn = 180f),
        ),
        places = floatArrayOf(0f, 0.26f, 0.5f, 0.6f, 0.67f, 0.8f),
        leastChroma = 0.09f, mostChroma = 0.115f, spread = 0f, turn = 0f, warm = 0f,
    )

    val ribbedWide = LookPicture(
        dark = "ribbed-wide-dark.look", light = "ribbed-wide-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    val ribbedStrip = LookPicture(
        dark = "ribbed-strip-dark.look", light = "ribbed-strip-light.look",
        left = 0, top = 0, width = 148, height = 1080, column = 0f,
    )

    val ribbedFoot = LookPicture(
        dark = "ribbed-foot-dark.look", light = "ribbed-foot-light.look",
        left = 1360, top = 840, width = 560, height = 240, column = 0f,
    )

    /** Where the far picture of a pattern begins on the screen: tools/look/glide.mjs. */
    val farPlaces = mapOf(
        "silk-stage-dark" to LookFarPlace(-336, -656),
        "silk-show-dark" to LookFarPlace(-112, 0),
        "silk-quiet-dark" to LookFarPlace(-32, 0),
        "silk-open-dark" to LookFarPlace(-512, -1040),
        "silk-stage-light" to LookFarPlace(-336, -656),
        "silk-show-light" to LookFarPlace(-112, 0),
        "silk-quiet-light" to LookFarPlace(-32, 0),
        "silk-open-light" to LookFarPlace(-512, -1040),
        "grain-hero-dark" to LookFarPlace(-48, -224),
        "grain-start-dark" to LookFarPlace(-48, 0),
        "grain-low-dark" to LookFarPlace(-48, 0),
        "grain-open-dark" to LookFarPlace(-48, -1040),
        "grain-hero-light" to LookFarPlace(-48, -224),
        "grain-start-light" to LookFarPlace(-48, 0),
        "grain-low-light" to LookFarPlace(-48, 0),
        "grain-open-light" to LookFarPlace(-48, -1040),
    )
}
