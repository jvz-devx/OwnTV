package tv.own.owntv.features.home

/**
 * The picture for a Keep watching tile, best first: the backdrop TMDB has, then the provider's backdrop, then
 * its poster. Null when there is none of them.
 */
fun homeStill(tmdbBackdrop: String?, providerBackdrop: String?, poster: String?): String? =
    listOf(tmdbBackdrop, providerBackdrop, poster).firstOrNull { !it.isNullOrBlank() }
