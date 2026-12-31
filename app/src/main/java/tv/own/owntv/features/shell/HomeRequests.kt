package tv.own.owntv.features.shell

/**
 * When the shell [ask]s Home for its rows. At a start, or while the focus rests on Home in the menu, it does so
 * [early], so the rows are read off the main thread before the page opens. The effect that runs after that ([now])
 * does not ask again for the same profile and playlist while that request is still fresh, because a second request
 * stops the first one and starts all over.
 */
internal class HomeRequests(
    private val ask: (profileId: Long) -> Unit,
    private val clock: () -> Long,
) {
    constructor(ask: (profileId: Long) -> Unit) : this(ask, System::nanoTime)

    /** The profile and the playlist of the early request, until the effect has run once. */
    private var early: Pair<Long, Long>? = null
    private var askedAt = 0L

    fun early(profileId: Long, playlistId: Long) {
        early = profileId to playlistId
        askedAt = clock()
        ask(profileId)
    }

    /** [profileId] is null while something else than Home is on screen. */
    fun now(profileId: Long?, playlistId: Long) {
        val asked = early
        early = null
        val fresh = asked == (profileId to playlistId) && clock() - askedAt < FRESH_NANOS
        if (profileId != null && !fresh) ask(profileId)
    }

    private companion object {
        const val FRESH_NANOS = 5_000_000_000L
    }
}
