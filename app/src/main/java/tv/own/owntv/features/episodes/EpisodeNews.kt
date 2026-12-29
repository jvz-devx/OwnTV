package tv.own.owntv.features.episodes

/**
 * How an episode is recognised again: its place in the show, the provider's own [id] for it and its [title]. The
 * last two are short numbers made of the text, 0 when there is none: they are kept for every series someone follows.
 */
internal data class EpisodeMark(val season: Int, val number: Int, val id: Int = 0, val title: Int = 0) {
    val place: Pair<Int, Int> get() = season to number
}

/** An episode as it is stored now. [touched]: this profile watched it, or began to. */
internal data class ListedEpisode(val id: Long, val mark: EpisodeMark, val touched: Boolean = false)

/**
 * The episodes a profile knew of when it last looked: [present] were in the list then, in watching order, and [gone]
 * had been in it before. Those are kept because a provider can take an episode away and put it back.
 */
internal data class KnownEpisodes(val present: List<EpisodeMark>, val gone: List<EpisodeMark> = emptyList())

/** [count] new episodes, of which the first is [season] and [number]. */
internal data class EpisodeNews(val count: Int, val season: Int, val number: Int)

/** What there is to say about a series now, and what to remember of it. */
internal data class EpisodeReading(val known: KnownEpisodes, val news: EpisodeNews?)

/** Episodes that were taken away, no more than this many of them. */
private const val GONE_KEPT = 200

/** Watching order: the Specials after every regular season. */
private val WatchingOrder: Comparator<ListedEpisode> =
    compareBy<ListedEpisode> { it.mark.season.order }.thenBy { it.mark.number }

private val Int.order: Int get() = if (this == 0) Int.MAX_VALUE else this

/**
 * What is new in [episodes] since the profile last looked ([before]). Nothing is, when it never looked: that is where
 * following a series starts.
 *
 * An episode is new when it is not known, comes after the last one the user watched or began, and was not begun
 * itself. When in doubt it is not new: a label that is wrong is worse than one that comes with the next episode.
 */
internal fun readEpisodes(before: KnownEpisodes?, episodes: List<ListedEpisode>): EpisodeReading {
    val list = episodes.sortedWith(WatchingOrder)
    val seen = before?.let { recognise(it, list) }
    // Nothing of what was known is left, so the provider made the whole list again.
    if (before == null || seen == null) return EpisodeReading(KnownEpisodes(marksOf(list), before?.gone.orEmpty()), null)

    val regular = list.filter { it.mark.season != 0 }.ifEmpty { list }
    val watched = regular.filter { it.touched }.mapTo(HashSet()) { it.mark.place }
    val last = regular.indexOfLast { it.mark.place in watched }
    val fresh = regular.drop(last + 1).filter { it.id in seen.unknown }
        .distinctBy { it.mark.place }
        // The same episode a second time in another quality, under a number of its own.
        .distinctBy { if (it.mark.title == 0 || it.mark.title in seen.shared) it.mark.place else it.mark.season to it.mark.title }

    // What the user has gone past is known from now on, also when they clear their history later.
    val passed = regular.take(last + 1).filter { it.id in seen.unknown }
    val known = if (passed.isEmpty()) before else before.copy(present = inOrder(before.present + marksOf(passed)))
    return EpisodeReading(known, fresh.firstOrNull()?.mark?.let { EpisodeNews(fresh.size, it.season, it.number) })
}

/** What is known once the user has looked at [episodes]. */
internal fun lookedAt(before: KnownEpisodes?, episodes: List<ListedEpisode>): KnownEpisodes {
    val list = episodes.sortedWith(WatchingOrder)
    val present = marksOf(list)
    if (before == null) return KnownEpisodes(present)
    val places = present.mapTo(HashSet()) { it.place }
    // One that only got another number is still here, and its old number is free for a real episode.
    val lost = recognise(before, list)?.lost.orEmpty()
    return KnownEpisodes(present, (before.gone + lost).filterNot { it.place in places }.distinctBy { it.place }.takeLast(GONE_KEPT))
}

/**
 * [unknown]: ids of the listed episodes that are not known. [lost]: known ones that were taken off the list.
 * [shared]: titles that more than one known episode has, so they do not say which one it is.
 */
private class Recognised(val unknown: Set<Long>, val lost: List<EpisodeMark>, val shared: Set<Int>)

/** Compares [list] with what was known. Null when they have nothing in common. */
private fun recognise(known: KnownEpisodes, list: List<ListedEpisode>): Recognised? {
    val all = known.present + known.gone
    // A title says something only when one episode had it: a talk show can call every one of them the same.
    val titled = all.filter { it.title != 0 }.distinctBy { it.title to it.place }.groupBy { it.title }
    val shared = titled.filterValues { it.size > 1 }.keys

    val here = Marks(list.map { it.mark }, shared)
    val missing = known.present.filterNot(here::has)
    if (missing.size == known.present.size) return null

    val marks = Marks(all, shared)
    fun sameTitle(mark: EpisodeMark): Boolean {
        val had = titled[mark.title]?.singleOrNull() ?: return false
        return had.season == mark.season || had.place !in here.places
    }
    val unknown = list.filterNot { it.mark.place in marks.places || it.mark.id in marks.ids || sameTitle(it.mark) }

    // Numbers that went away while others came: the same episodes, numbered again. Only the oldest ones going is a
    // list that rolls on, as a daily program has. Whole seasons that went are not, when as much came in their place.
    val oldest = known.present.takeWhile { !here.has(it) }
    val rolls = oldest.isEmpty() || oldest.last().season == known.present[oldest.size].season ||
        unknown.distinctBy { it.mark.place }.size < oldest.size
    val renumbered = if (rolls) missing.drop(oldest.size) else missing
    val same = unknown.map { it.mark.place }.distinct().take(renumbered.size).toSet()
    // With nothing new in their place they were simply taken away.
    val lost = if (same.isEmpty()) missing else missing - renumbered.toSet()
    return Recognised(unknown.filterNot { it.mark.place in same }.mapTo(HashSet()) { it.id }, lost, shared)
}

private class Marks(marks: List<EpisodeMark>, shared: Set<Int>) {
    val places = marks.mapTo(HashSet()) { it.place }
    val ids = marks.mapNotNullTo(HashSet()) { mark -> mark.id.takeIf { it != 0 } }
    private val titles = marks.mapNotNullTo(HashSet()) { mark -> mark.title.takeIf { it != 0 && it !in shared } }

    fun has(mark: EpisodeMark) = mark.place in places || mark.id in ids || mark.title in titles
}

/** One mark per place, for a list that is in order already. */
private fun marksOf(list: List<ListedEpisode>): List<EpisodeMark> = list.map { it.mark }.distinctBy { it.place }

private fun inOrder(marks: List<EpisodeMark>): List<EpisodeMark> =
    marks.sortedWith(compareBy<EpisodeMark> { it.season.order }.thenBy { it.number }).distinctBy { it.place }
