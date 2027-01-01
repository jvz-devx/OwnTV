package tv.own.owntv.ui.look

import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** One smooth plane of a pattern: values times 16, one every 2^[across] by 2^[down] pixels. */
internal class LookPlane(val columns: Int, val rows: Int, val across: Int, val down: Int) {
    val values = ShortArray(columns * rows)
    private val line = IntArray(columns)

    /** The values of row [y] of the picture, times 256, a straight line between the ones that are stored. */
    fun row(y: Int, out: IntArray, width: Int) {
        val above = (y shr down) * columns
        val below = minOf((y shr down) + 1, rows - 1) * columns
        val part = y and (1 shl down) - 1
        val rest = (1 shl down) - part
        for (i in 0 until columns) line[i] = values[above + i] * rest + values[below + i] * part
        val size = 1 shl across
        val shift = across + down
        var x = 0
        var i = 0
        while (x < width) {
            val step = line[minOf(i + 1, columns - 1)] - line[i]
            var value = line[i] shl across
            val end = minOf(x + size, width)
            while (x < end) {
                out[x++] = value shl 4 shr shift
                value += step
            }
            i++
        }
    }
}

/** A pattern file, unpacked: everything of a picture but its colors. tools/look/pattern.mjs writes them and says what is in them. */
internal class LookShape(val width: Int, val height: Int, val planes: List<LookPlane>) {
    companion object {
        private const val HEAD = 14
        private const val PLANE = 6
        private const val MOST = 4096

        /** @throws IOException when it is not a pattern file, or one that is cut off. */
        fun read(file: ByteArray): LookShape {
            fun byte(at: Int) = file[at].toInt() and 255
            fun short(at: Int) = byte(at) shl 8 or byte(at + 1)
            if (file.size < HEAD || String(file, 0, 4, Charsets.US_ASCII) != "OWLK" || byte(4) != 1) throw IOException("not a pattern")
            val count = byte(5)
            val width = short(6)
            val height = short(8)
            val packed = short(10) shl 16 or short(12)
            if (count !in 2..3 || file.size < HEAD + count * PLANE || width !in 1..MOST || height !in 1..MOST || packed !in 1..MOST * MOST) throw IOException("damaged pattern")
            val planes = List(count) {
                val at = HEAD + it * PLANE
                val plane = LookPlaneSize(short(at), short(at + 2), byte(at + 4), byte(at + 5))
                if (!plane.covers(width, height)) throw IOException("damaged pattern")
                LookPlane(plane.columns, plane.rows, plane.across, plane.down)
            }
            unpack(inflate(file, HEAD + count * PLANE, packed), planes)
            return LookShape(width, height, planes)
        }

        private class LookPlaneSize(val columns: Int, val rows: Int, val across: Int, val down: Int) {
            fun covers(width: Int, height: Int) = across <= 3 && down <= 3 && columns in 1..MOST && rows in 1..MOST &&
                (columns - 1 shl across) >= width - 1 && (rows - 1 shl down) >= height - 1
        }

        private fun inflate(file: ByteArray, from: Int, size: Int): ByteArray {
            val inflater = Inflater()
            try {
                inflater.setInput(file, from, file.size - from)
                val out = ByteArray(size)
                var filled = 0
                while (filled < size) {
                    val more = inflater.inflate(out, filled, size - filled)
                    if (more == 0) throw IOException("pattern is cut off")
                    filled += more
                }
                return out
            } catch (e: DataFormatException) {
                throw IOException(e)
            } finally {
                inflater.end()
            }
        }

        private fun unpack(from: ByteArray, planes: List<LookPlane>) {
            var i = 0
            try {
                for (plane in planes) {
                    val w = plane.columns
                    val values = plane.values
                    for (y in 0 until plane.rows) {
                        val start = y * w
                        val kind = from[i++].toInt()
                        for (x in 0 until w) {
                            val at = start + x
                            val left = if (x > 0) values[at - 1].toInt() else if (y > 0) values[at - w].toInt() else 0
                            val above = if (y > 0) values[at - w].toInt() else left
                            val change = from[i++].toInt()
                            values[at] = if (change == -128) {
                                i += 2
                                ((from[i - 2].toInt() and 255) shl 8 or (from[i - 1].toInt() and 255)).coerceAtMost(LARGEST).toShort()
                            } else {
                                val expected = when (kind) {
                                    0 -> above
                                    1 -> left
                                    else -> left + above - if (x > 0 && y > 0) values[at - w - 1].toInt() else above
                                }
                                (expected + change).coerceIn(0, LARGEST).toShort()
                            }
                        }
                    }
                }
            } catch (e: IndexOutOfBoundsException) {
                throw IOException(e)
            }
        }

        private const val LARGEST = 255 * 16
    }
}

/**
 * Gives a pattern its colors: per pixel two or three small numbers from the pattern, one look in a table, and a
 * dither of one step of the screen, so that slow dark gradients show no stripes. Plain Kotlin, no Android.
 */
internal class LookPainter {
    private val across = Array(3) { IntArray(0) }
    private var block = IntArray(0)

    /** Part of the picture: from pixel [from] to [to] of every row these colors. */
    class Part(val from: Int, val to: Int, val table: LookTable)

    /**
     * Paints [pattern], or every second pixel of it with [half]; [shift] halves it that many times. [rows] gets the pixels in blocks of a few rows:
     * the first row, how many there are, and the pixels as ARGB. [check] is called in between and may throw to stop.
     *
     * @param noise the grain (assets/look/grain.tile) and [gain] how far it moves a pixel at each place in the list;
     *   both only for glow.
     * @param left where the picture begins on the screen, and [top]: the grain belongs to the screen, so it stands still
     *   when one picture changes into another.
     */
    fun paint(
        pattern: LookShape,
        parts: List<Part>,
        noise: ByteArray?,
        gain: IntArray?,
        half: Boolean,
        left: Int = 0,
        top: Int = 0,
        check: () -> Unit,
        shift: Int = if (half) 1 else 0,
        rows: (first: Int, count: Int, pixels: IntArray) -> Unit,
    ) {
        val width = pattern.width shr shift
        val height = pattern.height shr shift
        if (block.size < width * BLOCK) block = IntArray(width * BLOCK)
        pattern.planes.forEachIndexed { i, _ -> if (across[i].size < pattern.width) across[i] = IntArray(pattern.width) }
        var y = 0
        while (y < height) {
            check()
            val count = minOf(BLOCK, height - y)
            for (row in 0 until count) {
                pattern.planes.forEachIndexed { i, plane -> plane.row(y + row shl shift, across[i], pattern.width) }
                for (part in parts) {
                    val from = part.from shr shift
                    val to = minOf(part.to shr shift, width)
                    if (noise != null && gain != null) glow(part.table, noise, gain, y + row, from, to, shift, row * width, left, top)
                    else shaded(part.table, y + row, from, to, shift, row * width)
                }
            }
            rows(y, count, block)
            y += count
        }
    }

    private fun shaded(table: LookTable, y: Int, from: Int, to: Int, shift: Int, start: Int) {
        val full = table.full
        val bare = table.bare
        val (lights, places, shares) = across
        val out = block
        val line = (y and 63) shl 6
        val line2 = (y + 29 and 63) shl 6
        for (x in from until to) {
            val at = x shl shift
            val shade = lights[at] + ORDER[line or (x and 63)] shr 8
            val place = places[at] + ORDER[line2 or (x + 11 and 63)] shr 8
            val share = shares[at] + 128 shr 8
            val color = full[shade shl 8 or place]
            var mixed = color
            if (share < 255) {
                val none = bare[shade]
                val r = none ushr 20
                val g = none shr 10 and 1023
                val b = none and 1023
                mixed = (r + (((color ushr 20) - r) * share * 257 shr 16) shl 20) or
                    (g + (((color shr 10 and 1023) - g) * share * 257 shr 16) shl 10) or
                    (b + (((color and 1023) - b) * share * 257 shr 16))
            }
            val fine = mixed + LAST[line or (x and 63)]
            out[start + x] = OPAQUE or (fine shr 6 and 0xFF0000) or (fine shr 4 and 0xFF00) or (fine shr 2 and 0xFF)
        }
    }

    private fun glow(table: LookTable, noise: ByteArray, gain: IntArray, y: Int, from: Int, to: Int, shift: Int, start: Int, left: Int, top: Int) {
        val full = table.full
        val (places, lefts) = across
        val out = block
        val line = (y and 63) shl 6
        val down = (y shl shift) + top
        val tile = (down and 255) shl 8
        // The square of noise is laid with a jump per row of squares, so the eye finds no rows in it.
        val jump = (down shr 8) * 97 + left
        for (x in from until to) {
            val at = x shl shift
            val i = tile or (at + jump and 255)
            val place = places[at]
            val moved = place + ((gain[place shr 8] * (lefts[at] shr 8) shr 8) * ((noise[i].toInt() and 255) - 128) shr 7)
            val shade = (if (moved < 0) 0 else if (moved > 65535) 65535 else moved) shr 8
            val fine = full[shade shl 8 or (noise[65536 + i].toInt() and 255)] + LAST[line or (x and 63)]
            out[start + x] = OPAQUE or (fine shr 6 and 0xFF0000) or (fine shr 4 and 0xFF00) or (fine shr 2 and 0xFF)
        }
    }

    companion object {
        private const val BLOCK = 16
        private const val OPAQUE = 0xFF shl 24

        /** An even spread of 0..255 over a square of 64 pixels: what decides which way a value is rounded. */
        private val ORDER = IntArray(4096) { spread(it and 63, it shr 6) }

        /** The same for the last step, 0..3 for each of the three colors in ten bits. */
        private val LAST = IntArray(4096) {
            val x = it and 63
            val y = it shr 6
            (spread(x + 5, y + 47) shr 6 shl 20) or (spread(x + 37, y + 17) shr 6 shl 10) or (spread(x + 19, y + 59) shr 6)
        }

        private fun spread(x: Int, y: Int): Int {
            val a = 0.06711056 * x + 0.00583715 * y
            val b = 52.9829189 * (a - a.toInt())
            return ((b - b.toInt()) * 256).toInt()
        }

        /** How far the grain moves a pixel at each of the 256 places of the list, for the largest noise. */
        fun gainOf(grain: LookGrain) = IntArray(256) {
            val place = it / 255f
            val amount = grain.amount * (grain.dark + (1 - grain.dark) * smooth(0f, grain.full, place)) * smooth(0f, 0.05f, place)
            (amount * LookTable.GRAIN_TOP * 255 * 256).toInt()
        }
    }
}
