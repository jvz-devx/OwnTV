package tv.own.owntv.features.live

import kotlinx.coroutines.Job

/**
 * The last thing asked for is what plays: a channel, a programme, a rewind, another app, or nothing any more.
 *
 * Opening a channel or a programme is one job, so a newer one simply cancels the older (LiveTuneController.launch). Two
 * things are left for here. Work that looks something up before it can open anything keeps the number of its pick and
 * asks afterwards whether that is still the [last]. And a rewind, which loads in a job of its own, lets what was picked
 * after it go first ([awaitOpening]).
 *
 * Main thread only. [cancelWaiting] stops what is still waiting to open or to go to another app.
 */
internal class LivePicks(private val cancelWaiting: () -> Unit) {
    var last = 0
        private set

    private var opening: Job? = null

    /** The last pick has not opened yet, nor was it refused: what is on screen is still what was there before it. */
    val isOpening: Boolean get() = opening?.isActive == true

    /** The pick that is being looked up. */
    private var looking: Int? = null

    /** The last pick is still being looked up, or has not opened yet. */
    val isUnderWay: Boolean get() = looking == last || isOpening

    /**
     * Something new is asked for, and [find] looks up what has to be known before it can open. Null when it found
     * nothing, or when something else was asked for meanwhile.
     */
    suspend fun <T : Any> lookUp(find: suspend () -> T?): T? {
        val pick = next()
        looking = pick
        try {
            return find().takeIf { pick == last }
        } finally {
            if (looking == pick) looking = null
        }
    }

    /** Something new is asked for, or the viewer leaves. */
    fun next(): Int {
        cancelWaiting()
        return ++last
    }

    /** [job] opens the channel or programme of the last pick. */
    fun opens(job: Job) { opening = job }

    /**
     * For a rewind that has its archive: waits until what was picked after it has opened, or was refused. When it opened,
     * the rewind was cleared, which cancels the caller here. A pick that made room for another one is not the last.
     */
    suspend fun awaitOpening() { while (isOpening) opening?.join() }
}
