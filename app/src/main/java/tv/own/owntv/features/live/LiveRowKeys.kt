package tv.own.owntv.features.live

import tv.own.owntv.core.i18n.HorizontalDirection

/** The two places the focus can be in a channel's row. */
internal enum class RowPart { CHANNEL, HEART }

/** Where an arrow to the side leads from a channel's row. */
internal enum class RowMove { TO_HEART, TO_CHANNEL, OUT_START, OUT_END }

/**
 * An arrow to the side on [part] of a row. The heart is one press towards the end, and the way back is the
 * same press the other way. Past either of them the list decides what is there. Without a heart
 * ([hasHeart] false) both arrows leave the row.
 */
internal fun rowMove(direction: HorizontalDirection, part: RowPart, hasHeart: Boolean = true): RowMove = when {
    direction == HorizontalDirection.START -> if (part == RowPart.HEART) RowMove.TO_CHANNEL else RowMove.OUT_START
    part == RowPart.CHANNEL && hasHeart -> RowMove.TO_HEART
    else -> RowMove.OUT_END
}

/** The time a programme still takes, as a row says it. */
internal sealed interface TimeLeft {
    data class Minutes(val minutes: Int) : TimeLeft
    data class Hours(val hours: Int) : TimeLeft
}

/**
 * Minutes as long as they have two digits, whole hours above that. The place at the end of a row is narrow,
 * and nobody counts the minutes of something that takes hours.
 */
internal fun timeLeftInRow(minutes: Long): TimeLeft =
    if (minutes < 100) TimeLeft.Minutes(minutes.toInt()) else TimeLeft.Hours(((minutes + 30) / 60).toInt())

/** The row to focus when the one at [index] is gone from a list that now has [count] rows; null when it is empty. */
internal fun rowAfterLoss(index: Int, count: Int): Int? = if (count <= 0) null else index.coerceIn(0, count - 1)
