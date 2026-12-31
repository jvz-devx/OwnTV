package tv.own.owntv.ui.look

/**
 * Whether a change gets every picture of the screen or every second one. A chip that needs too long for one gets half as
 * many, evenly, and leaves the rest of its time to the page that opens. That is only decided between two changes: one that
 * turns from the one into the other halfway stutters more than either.
 *
 * [known]: how long one takes on this device, in ms, as measured before; 0 when it never was. That was not in a real change,
 * and a poor one may be of a moment in which the device had a lot to do: real changes that go well enough are believed first.
 */
internal class LookStride(known: Float = 0f) {
    var ms = known
        private set
    var isHalf = known > SLOW_MS
        private set

    /** Under this it gets every picture again. */
    private var enoughMs = SLOW_MS

    /** A picture took [ms]. */
    fun took(ms: Float) {
        this.ms = if (this.ms == 0f) ms else this.ms + (ms - this.ms) * WEIGHT
    }

    /** A change is over. True when the next one goes in another way than this one. */
    fun decide(): Boolean {
        val was = isHalf
        isHalf = ms > if (was) enoughMs else SLOW_MS
        // Every picture was too much in a real change. Only a lot of room makes that worth another try.
        if (isHalf && !was) enoughMs = FAST_MS
        return isHalf != was
    }

    private companion object {
        /** From here on a picture takes too long to make one for every picture of the screen. */
        const val SLOW_MS = 11f

        /** And under this there is time enough again. The room between the two keeps it from going back and forth. */
        const val FAST_MS = 8f

        /** The pictures of one change count together, and a single slow one does not. */
        const val WEIGHT = 0.1f
    }
}
