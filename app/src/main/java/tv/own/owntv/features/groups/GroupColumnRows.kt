package tv.own.owntv.features.groups

import tv.own.owntv.core.live.LiveKey
import tv.own.owntv.core.live.ProviderName
import tv.own.owntv.core.live.ProviderTags
import tv.own.owntv.core.live.serialize
import tv.own.owntv.features.live.LiveRailItem
import tv.own.owntv.ui.format.providerName

/** How many groups of a language are shown before "Show 5 more", so the next language stays in sight. */
internal const val GROUPS_SHOWN_FIRST = 8

/**
 * A group of the column. Its name is taken apart the first time it is on screen: of the thousands in a large
 * playlist most never are.
 */
internal class ColumnGroup(val item: LiveRailItem, private val sharedCountry: Lazy<String?>) {
    val id: String = item.key.serialize()

    /** A playlist's group or a category of the user's, not one of the app's own lists. */
    val isGroup: Boolean get() = item.key is LiveKey.Folder || item.key is LiveKey.Custom
    val isFavourite: Boolean get() = item.section == GroupSection.Favourites

    private val parsed: ProviderName? by lazy(LazyThreadSafetyMode.NONE) { item.title?.takeIf { isGroup }?.let(::providerName) }

    /** The name without what its heading already says; null for the app's own lists, which are named in the app's language. */
    val label: String? by lazy(LazyThreadSafetyMode.NONE) {
        parsed?.let { ProviderTags.groupLabel(it, sharedCountry.value) } ?: item.title
    }
    val tags: String by lazy(LazyThreadSafetyMode.NONE) { parsed?.tags.orEmpty().joinToString(" ") }
}

/** The groups under one heading. */
internal class ColumnPart(val section: GroupSection, val groups: List<ColumnGroup>)

/** A group list cut into the parts of the column. Made once when the list changes, not when something in it opens. */
internal class ColumnGroups(items: List<LiveRailItem>) {
    /** What stands above the first heading: Favorites, the favourite groups, then the app's other lists. */
    val lead: List<ColumnGroup>

    /** Everything else by heading, in the order of the list. */
    val parts: List<ColumnPart>

    /** False while every group is in one plain list because no language was chosen. */
    val languagesChosen: Boolean = items.any { it.section is GroupSection.Language || it.section is GroupSection.OtherLanguage }

    /** The country every group has in that one plain list, which its heading then says instead of each row. */
    val plainCountry: String? by lazy(LazyThreadSafetyMode.NONE) {
        if (languagesChosen) null else parts.firstOrNull { it.section == GroupSection.General }?.let { sharedCountry(it.groups.map(ColumnGroup::item)) }
    }

    init {
        val none = lazyOf<String?>(null)
        val bySection = items.groupBy { it.section }
        val (favorites, lists) = bySection[null].orEmpty().map { ColumnGroup(it, none) }.partition { it.item.key == LiveKey.Favorites }
        val favourites = bySection[GroupSection.Favourites].orEmpty()
        val favouriteCountry = lazy(LazyThreadSafetyMode.NONE) { sharedCountry(favourites) }
        lead = favorites + favourites.map { ColumnGroup(it, favouriteCountry) } + lists
        parts = bySection.mapNotNull { (section, groups) ->
            if (section == null || section == GroupSection.Favourites) return@mapNotNull null
            val country: Lazy<String?> = when (section) {
                is GroupSection.Language, is GroupSection.OtherLanguage -> lazy(LazyThreadSafetyMode.NONE) { sharedCountry(groups) }
                GroupSection.General -> lazy(LazyThreadSafetyMode.NONE) { plainCountry }
                else -> none
            }
            ColumnPart(section, groups.map { ColumnGroup(it, country) })
        }
    }

    fun partOf(key: LiveKey): ColumnPart? = parts.firstOrNull { part -> part.groups.any { it.item.key == key } }

    private companion object {
        /** Reads only the start of each name, and stops at the first that differs. */
        fun sharedCountry(groups: List<LiveRailItem>): String? {
            var shared: String? = null
            for (group in groups) {
                val name = group.title.orEmpty()
                val country = name.dropLast(ProviderTags.withoutCountryPrefix(name).length).takeWhile { it.isLetter() }
                if (country.isEmpty() || (shared != null && shared != country)) return null
                shared = country
            }
            return shared
        }
    }
}

/** Which parts the user opened or closed ([open]), and which show all of their groups ([all]). */
internal data class GroupFolds(val open: Map<GroupSection, Boolean> = emptyMap(), val all: Set<GroupSection> = emptySet()) {

    /** What the user did not touch is open, except the languages they do not watch, unless there is nothing else. */
    fun isOpen(section: GroupSection, groups: ColumnGroups): Boolean = open[section] ?: when (section) {
        is GroupSection.OtherLanguage -> false
        GroupSection.Others -> groups.parts.all { it.section is GroupSection.OtherLanguage }
        else -> true
    }

    /** With [section] opened or closed by the user. */
    fun with(section: GroupSection, open: Boolean) = GroupFolds(this.open + (section to open), all - section)

    fun withAll(section: GroupSection) = copy(all = all + section)

    /**
     * With the group [key] in sight, as far as the user did not close its part. That a part shows [all] its groups
     * is kept, so it does not shrink under the user when they open another.
     */
    fun showing(key: LiveKey?, groups: ColumnGroups): GroupFolds {
        val part = key?.let(groups::partOf) ?: return this
        val parents = listOfNotNull(GroupSection.Others.takeIf { part.section is GroupSection.OtherLanguage }, part.section)
        val opened = open + parents.filter { it !in open && !isOpen(it, groups) }.associateWith { true }
        val hidden = part.section !in all && part.groups.indexOfFirst { it.item.key == key } >= shownFirst(part, groups)
        return if (opened.size == open.size && !hidden) this else GroupFolds(opened, if (hidden) all + part.section else all)
    }
}

/** How many groups [part] shows until the user asks for all of them. One more is not worth a row that says so. */
private fun shownFirst(part: ColumnPart, groups: ColumnGroups): Int {
    val long = part.section is GroupSection.Language || (part.section == GroupSection.General && groups.languagesChosen)
    return if (long && part.groups.size > GROUPS_SHOWN_FIRST + 1) GROUPS_SHOWN_FIRST else part.groups.size
}

/** One row of the column. [id] is its key in the lazy list and stays the same while the list around it changes. */
internal sealed interface GroupColumnRow {
    val id: String

    class Group(val group: ColumnGroup) : GroupColumnRow {
        override val id: String get() = group.id
    }

    /** OK opens and closes it. */
    data class Heading(val section: GroupSection, val open: Boolean, val groups: Int) : GroupColumnRow {
        override val id: String get() = "heading:" + section.rowId

        /** One of the languages under "Other languages". */
        val nested: Boolean get() = section is GroupSection.OtherLanguage
    }

    /** "Show 5 more". */
    data class More(val section: GroupSection, val hidden: Int) : GroupColumnRow {
        override val id: String get() = "more:" + section.rowId
    }

    data object Search : GroupColumnRow {
        override val id: String get() = "search"
    }

    /** Opens the question which languages come first. */
    data object Languages : GroupColumnRow {
        override val id: String get() = "languages"
    }
}

private val GroupSection.rowId: String
    get() = when (this) {
        GroupSection.Favourites -> "favourites"
        GroupSection.Own -> "own"
        GroupSection.General -> "general"
        GroupSection.Others -> "others"
        is GroupSection.Language -> code
        is GroupSection.OtherLanguage -> "other-" + code
    }

/**
 * The rows of the column: the app's lists and the favourite groups, a heading for every part with its groups,
 * and at the end the one heading for all other languages. The search and the languages row stand just above
 * that heading, so from the top of the list they are two or three presses up. Until languages are chosen the
 * languages row leads the groups instead.
 */
internal fun groupColumnRows(groups: ColumnGroups, folds: GroupFolds, offerSearch: Boolean): List<GroupColumnRow> = buildList {
    fun addPart(part: ColumnPart) {
        val open = folds.isOpen(part.section, groups)
        add(GroupColumnRow.Heading(part.section, open, part.groups.size))
        if (!open) return
        val shown = if (part.section in folds.all) part.groups.size else shownFirst(part, groups)
        part.groups.take(shown).forEach { add(GroupColumnRow.Group(it)) }
        if (shown < part.groups.size) add(GroupColumnRow.More(part.section, part.groups.size - shown))
    }
    groups.lead.forEach { add(GroupColumnRow.Group(it)) }
    if (groups.parts.isEmpty()) return@buildList
    val (others, own) = groups.parts.partition { it.section is GroupSection.OtherLanguage }
    if (!groups.languagesChosen) add(GroupColumnRow.Languages)
    own.forEach(::addPart)
    if (offerSearch) add(GroupColumnRow.Search)
    if (groups.languagesChosen) add(GroupColumnRow.Languages)
    if (others.isNotEmpty()) {
        val open = folds.isOpen(GroupSection.Others, groups)
        add(GroupColumnRow.Heading(GroupSection.Others, open, others.sumOf { it.groups.size }))
        if (open) others.forEach(::addPart)
    }
}

/** What a search for [query] finds, folded away or not. [listName] names the app's own lists. */
internal fun groupSearchRows(groups: ColumnGroups, query: String, listName: (LiveKey) -> String): List<GroupColumnRow> =
    (groups.lead + groups.parts.flatMap { it.groups })
        .filter { (it.item.title ?: listName(it.item.key)).contains(query, ignoreCase = true) }
        .map { GroupColumnRow.Group(it) }

/** The row of the open list [key]: its own, else the closed heading it is under. Null when it is not in the list. */
internal fun openRowOf(rows: List<GroupColumnRow>, key: LiveKey?, groups: ColumnGroups): Int? {
    if (key == null) return null
    fun find(match: (GroupColumnRow) -> Boolean): Int? = rows.indexOfFirst(match).takeIf { it >= 0 }
    find { it is GroupColumnRow.Group && it.group.item.key == key }?.let { return it }
    val section = groups.partOf(key)?.section ?: return null
    return find { it is GroupColumnRow.Heading && it.section == section }
        ?: find { it is GroupColumnRow.Heading && it.section == GroupSection.Others }
}

/** One row up or down. A new press goes round at both ends; a key held down stops there. */
internal fun stepRow(index: Int, size: Int, down: Boolean, held: Boolean): Int {
    val next = if (down) index + 1 else index - 1
    return if (next in 0 until size) next else if (held || size == 0) index else if (down) 0 else size - 1
}

/**
 * Where the focus is after the list changed from [old] to [new] with the focus on [old]'s row [index]. It stays
 * on that row, unless the row is gone or the group was made a favourite or taken out: then it stays at that
 * place in the list, on the next group, so several can be done in one go.
 */
internal fun rowAfterChange(old: List<GroupColumnRow>, index: Int, new: List<GroupColumnRow>): Int {
    val row = old.getOrNull(index) ?: return 0
    val places = HashMap<String, Int>(new.size * 2)
    new.forEachIndexed { i, it -> places[it.id] = i }
    fun stayed(it: GroupColumnRow): Int? = places[it.id]?.takeIf { at ->
        val now = new[at]
        it !is GroupColumnRow.Group || now !is GroupColumnRow.Group || it.group.isFavourite == now.group.isFavourite
    }
    stayed(row)?.let { return it }
    val above = (index - 1 downTo 0).firstNotNullOfOrNull { stayed(old[it]) } ?: -1
    val place = above + 1
    fun isStop(i: Int): Boolean {
        val group = (new.getOrNull(i) as? GroupColumnRow.Group)?.group ?: return false
        return group.id != row.id && (group.isGroup || group.item.key == LiveKey.Favorites)
    }
    return listOf(place, place - 1).firstOrNull(::isStop) ?: place.coerceIn(0, (new.size - 1).coerceAtLeast(0))
}

/**
 * Where every row is, in pixels, and so how far to scroll. The rows have fixed heights ([row], a heading with
 * [gap] above it), so this is plain arithmetic and the list never has to be asked what is on screen.
 *
 * The headings of the languages that would be below the edge stay in sight at the bottom, "Other languages"
 * always among them.
 */
internal class GroupColumnGeometry(private val rows: List<GroupColumnRow>, internal val row: Int, private val gap: Int) {
    private val tops = IntArray(rows.size + 1)

    /** Every main heading, and the ones among them that stay in sight. */
    private val headings = rows.indices.filter { (rows[it] as? GroupColumnRow.Heading)?.nested == false }
    private val pinnable = headings.filter { i ->
        (rows[i] as GroupColumnRow.Heading).section.let { it is GroupSection.Language || it == GroupSection.Others }
    }.takeLast(MAX_PINNED)

    init {
        for (i in rows.indices) tops[i + 1] = tops[i] + row + gapAbove(i)
    }

    val height: Int get() = tops[rows.size]

    fun gapAbove(i: Int): Int = if (i > 0 && (rows[i] as? GroupColumnRow.Heading)?.nested == false) gap else 0

    /** The top of the row itself, below its gap. */
    fun top(i: Int): Int = if (rows.isEmpty()) 0 else tops[i.coerceIn(rows.indices)] + gapAbove(i)

    /** The lazy list's item and offset for a scroll of [y]. */
    fun itemAt(y: Int): Pair<Int, Int> {
        if (rows.isEmpty()) return 0 to 0
        val found = tops.binarySearch(y)
        val i = (if (found >= 0) found else -found - 2).coerceIn(rows.indices)
        return i to (y - tops[i]).coerceAtLeast(0)
    }

    fun scrollOf(item: Int, offset: Int): Int = if (rows.isEmpty()) 0 else tops[item.coerceIn(rows.indices)] + offset

    /** What of [viewport] is free of the headings that stay at the bottom while row [i] has the focus. */
    private fun freeFor(i: Int, viewport: Int): Int {
        val below = pinnable.count { it > i }
        return if (below == 0) viewport else viewport - below * row - gap
    }

    private fun clamp(scroll: Int, viewport: Int) = scroll.coerceIn(0, (height - viewport).coerceAtLeast(0))

    /** The scroll nearest to [scroll] that shows row [i] and one more in both directions. */
    fun scrollFor(i: Int, scroll: Int, viewport: Int): Int {
        if (rows.isEmpty()) return 0
        val top = top(i)
        val lead = top - (if (i > 0) row else 0)
        val next = if (i < rows.lastIndex && (i + 1) !in pinnable) row else 0
        val least = top + row + next - freeFor(i, viewport)
        return clamp(if (scroll > lead) lead else if (scroll < least) least else scroll, viewport)
    }

    /** As [scrollFor], but far enough to show what is under the heading at [i], which was just opened. */
    fun scrollToShowPart(i: Int, scroll: Int, viewport: Int): Int {
        val near = scrollFor(i, scroll, viewport)
        val nested = (rows.getOrNull(i) as? GroupColumnRow.Heading)?.nested ?: return near
        val next = (i + 1..rows.lastIndex).firstOrNull { j -> rows[j].let { it is GroupColumnRow.Heading && (nested || !it.nested) } }
        val end = if (next == null) height else tops[next]
        return clamp(minOf(top(i), maxOf(near, end - freeFor(i, viewport))), viewport)
    }

    /** The headings to draw at the bottom, from top to bottom: those of [pinnable] that are not in sight. */
    fun pinned(scroll: Int, viewport: Int): List<Int> {
        var count = 0
        for (i in pinnable.asReversed()) {
            val edge = if (count == 0) viewport else viewport - count * row - gap
            if (top(i) + row - scroll > edge) count++ else break
        }
        return pinnable.takeLast(count)
    }

    private companion object {
        /** More would leave too little of the list. */
        const val MAX_PINNED = 4
    }
}
