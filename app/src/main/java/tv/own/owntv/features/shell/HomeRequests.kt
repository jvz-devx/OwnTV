package tv.own.owntv.features.shell

/**
 * When the shell [ask]s Home for its rows. At a start it does so [early], while the rest of the shell is still being
 * composed, so the rows are read at the same time. The effect that runs after that ([now]) does not ask again for the
 * same profile and playlist, because a second request stops the first one and starts all over.
 */
internal class HomeRequests(private val ask: (profileId: Long) -> Unit) {
    /** The profile and the playlist of the early request, until the effect has run once. */
    private var early: Pair<Long, Long>? = null

    fun early(profileId: Long, playlistId: Long) {
        early = profileId to playlistId
        ask(profileId)
    }

    /** [profileId] is null while something else than Home is on screen. */
    fun now(profileId: Long?, playlistId: Long) {
        val asked = early
        early = null
        if (profileId != null && asked != (profileId to playlistId)) ask(profileId)
    }
}
