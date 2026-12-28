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
        left = 0, top = 0, width = 1920, height = 1080, column = 0.66f,
    )

    val silkShow = LookPicture(
        dark = "silk-show-dark.look", light = "silk-show-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    val silkQuiet = LookPicture(
        dark = "silk-quiet-dark.look", light = "silk-quiet-light.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
    )

    val grainDark = LookList(
        rows = listOf(
            LookRow(light = 0.15567f, chroma = 0f, turn = 0f),
            LookRow(light = 0.195f, chroma = 0.45f, turn = 0.9f),
            LookRow(light = 0.285f, chroma = 0.8f, turn = 0.8f),
            LookRow(light = 0.43f, chroma = 1.05f, turn = 0.4f),
            LookRow(light = 0.63f, chroma = 1.15f, turn = 0f),
            LookRow(light = 0.82f, chroma = 0.95f, turn = -0.35f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.13f, mostChroma = 0.17f, spread = 26f, turn = 0f, warm = 0.12f,
    )

    val grainLight = LookList(
        rows = listOf(
            LookRow(light = 0.96473f, chroma = 0f, turn = 0f),
            LookRow(light = 0.94f, chroma = 0.3f, turn = -0.5f),
            LookRow(light = 0.895f, chroma = 0.7f, turn = -0.3f),
            LookRow(light = 0.845f, chroma = 1.05f, turn = -0.1f),
            LookRow(light = 0.785f, chroma = 1.25f, turn = 0.1f),
            LookRow(light = 0.715f, chroma = 1.4f, turn = 0.3f),
        ),
        places = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f),
        leastChroma = 0.085f, mostChroma = 0.115f, spread = 26f, turn = 0f, warm = 0.12f,
    )

    val grainHero = LookPicture(
        dark = "grain-hero.look", light = "grain-hero.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 0f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.24f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val grainStart = LookPicture(
        dark = "grain-start.look", light = "grain-start.look",
        left = 0, top = 0, width = 1920, height = 1080, column = 1f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.24f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val grainLow = LookPicture(
        dark = "grain-low.look", light = "grain-low.look",
        left = 0, top = 660, width = 1920, height = 420, column = 0f,
        darkGrain = LookGrain(amount = 0.16f, dark = 0.3f, full = 0.35f, hue = 26f),
        lightGrain = LookGrain(amount = 0.24f, dark = 0.6f, full = 0.35f, hue = 34f),
    )

    val ribbedDark = LookList(
        rows = listOf(
            LookRow(light = 0.15567f, chroma = 0f, turn = 0f),
            LookRow(light = 0.27f, chroma = 0.65f, turn = 0f),
            LookRow(light = 0.47f, chroma = 0.95f, turn = 0f),
            LookRow(light = 0.82f, chroma = 0.1f, turn = 0f),
            LookRow(light = 0.55f, chroma = 0.774f, turn = 180f),
            LookRow(light = 0.27f, chroma = 0.516f, turn = 180f),
        ),
        places = floatArrayOf(0f, 0.24f, 0.5f, 0.61f, 0.74f, 1f),
        leastChroma = 0.135f, mostChroma = 1f, spread = 0f, turn = 0f, warm = 0f,
    )

    val ribbedLight = LookList(
        rows = listOf(
            LookRow(light = 0.96473f, chroma = 0f, turn = 0f),
            LookRow(light = 0.90495f, chroma = 0.4176f, turn = 0f),
            LookRow(light = 0.84895f, chroma = 0.696f, turn = 0f),
            LookRow(light = 0.96895f, chroma = 0.08352f, turn = 0f),
            LookRow(light = 0.88095f, chroma = 0.522f, turn = 180f),
            LookRow(light = 0.93695f, chroma = 0.2436f, turn = 180f),
        ),
        places = floatArrayOf(0f, 0.24f, 0.5f, 0.61f, 0.74f, 1f),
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

    val ribbedBar = LookPicture(
        dark = "ribbed-bar-dark.look", light = "ribbed-bar-light.look",
        left = 0, top = 744, width = 1920, height = 336, column = 0f,
    )
}
