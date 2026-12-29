package tv.own.owntv.features.sources

import android.content.res.Resources
import tv.own.owntv.R

/** Says that another version of [title] plays now: in which [quality], and from which playlist or group. */
data class SourceMessage(val title: String, val reason: SwitchReason, val quality: String?, val from: String?) {

    fun text(res: Resources): String {
        val what = res.getString(
            if (reason == SwitchReason.KEPT_STOPPING) R.string.source_switch_kept_stopping else R.string.source_switch_did_not_work,
            title,
        )
        val now = when {
            quality != null && from != null -> res.getString(R.string.source_switch_now_quality_from, quality, from)
            quality != null -> res.getString(R.string.source_switch_now_quality, quality)
            from != null -> res.getString(R.string.source_switch_now_from, from)
            else -> res.getString(R.string.source_switch_now)
        }
        return "$what $now"
    }

    companion object {
        /** Long enough to read two sentences. */
        const val SHOWN_MS = 7_000L

        /** The mark for core's quality [rank]; null when the name has none, or the same as the version before it. */
        fun quality(rank: Int, before: Int): String? = QUALITY.getOrNull(rank - 1)?.takeIf { rank != before }

        private val QUALITY = listOf("SD", "HD", "FHD", "4K", "8K")
    }
}
