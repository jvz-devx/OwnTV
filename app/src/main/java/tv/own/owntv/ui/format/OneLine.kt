package tv.own.owntv.ui.format

/** Far more than fits on a line across the screen, also in the smallest text size. */
private const val ONE_LINE_CHARS = 600

/**
 * The start of a long text, for a place that shows one line of it. The whole text would be measured each time,
 * and a plot can have thousands of characters. An emoji at the cut is left out, not halved.
 */
internal fun String.forOneLine(): String = when {
    length <= ONE_LINE_CHARS -> this
    this[ONE_LINE_CHARS - 1].isHighSurrogate() -> take(ONE_LINE_CHARS - 1)
    else -> take(ONE_LINE_CHARS)
}
