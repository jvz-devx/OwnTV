package tv.own.owntv.features.vod

/** The posters across the main part, in design pixels: how many there are, and the size of the artwork. */
internal data class PosterGrid(val columns: Int, val width: Float, val height: Float)

/** Between two posters, and between two rows of them. */
internal const val POSTER_GAP = 26f

/** The artwork as designed: five across a main part of 1220. */
private const val POSTER_WIDTH = 223.2f
private const val POSTER_HEIGHT = 317f

/** As many posters as fit in [room] at about their designed width. They share out what is left over. */
internal fun posterGrid(room: Float): PosterGrid {
    // The fraction takes up the rounding of dp to pixels, which must not cost a column.
    val columns = ((room + POSTER_GAP) / (POSTER_WIDTH + POSTER_GAP) + 0.01f).toInt().coerceAtLeast(1)
    val width = (room - POSTER_GAP * (columns - 1)) / columns
    return PosterGrid(columns, width, width * POSTER_HEIGHT / POSTER_WIDTH)
}

/** The D-pad in a grid. Start and End rather than left and right, which swap in Arabic and Hebrew. */
internal enum class GridMove { Up, Down, Start, End }

/**
 * Where [move] goes from item [from] in a grid of [count] items. Null when it leaves the grid: up from the first
 * row, or to the start from the first column. At the other two edges it stays where it is. Down to a last row that
 * is not full lands on its last item, so the bottom can be reached from every column.
 */
internal fun gridStep(from: Int, columns: Int, count: Int, move: GridMove): Int? = when (move) {
    GridMove.Up -> if (from < columns) null else from - columns
    GridMove.Down -> when {
        from + columns < count -> from + columns
        from / columns < (count - 1) / columns -> count - 1
        else -> from
    }
    GridMove.Start -> if (from % columns == 0) null else from - 1
    GridMove.End -> if (from % columns == columns - 1 || from >= count - 1) from else from + 1
}

/**
 * How far to scroll to show an item from [top], [height] high, in a view from [start] to [end], with [room] left
 * free above and below it for the focus. Zero when it is in sight already, so the list moves only when it has to.
 */
internal fun scrollToShow(top: Int, height: Int, room: Int, start: Int, end: Int): Int = when {
    top - room < start -> top - room - start
    top + height + room > end -> top + height + room - end
    else -> 0
}
