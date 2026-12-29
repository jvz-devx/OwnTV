package tv.own.owntv.ui.format

import android.util.LruCache
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.live.ProviderTags

/** Names that were taken apart before. Every list has the same ones again, and a row asks for its name while it comes on screen. */
private val names = LruCache<String, ProviderName>(1_000)

/** [ProviderTags.parse], with the last names kept. */
internal fun providerName(raw: String): ProviderName = names[raw] ?: ProviderTags.parse(raw).also { names.put(raw, it) }
