package tv.own.owntv.ui.components

import java.text.NumberFormat
import java.util.Locale

/** The last format and its language. Making one costs far more than writing a number with it. */
private var kept: Pair<Locale, NumberFormat>? = null

/**
 * Locale-aware grouped count for presentation helpers that cannot call Compose directly. For any thread, one at a
 * time: a [NumberFormat] cannot write two numbers at once.
 */
@Synchronized
fun formatCount(count: Int): String {
    val locale = Locale.getDefault(Locale.Category.FORMAT)
    val format = kept?.takeIf { it.first == locale }?.second
        ?: NumberFormat.getIntegerInstance(locale).also { kept = locale to it }
    return format.format(count)
}
