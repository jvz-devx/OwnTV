package tv.own.owntv.features.groups

import tv.own.owntv.core.customize.CategoryMove
import tv.own.owntv.core.customize.CustomizeKeys
import tv.own.owntv.core.customize.CustomizedCategory
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.customize.placePinned
import tv.own.owntv.core.customize.railCategories
import tv.own.owntv.core.database.entity.CategoryEntity
import tv.own.owntv.core.model.MediaType

/** The part of the group list a group is in, in the order the parts are shown. */
sealed interface GroupSection {
    /** Groups the user made a favourite, in the user's order. */
    data object Favourites : GroupSection

    /** Categories the user made. */
    data object Own : GroupSection

    /** One of the user's languages, or countries ([GroupLanguage]). */
    data class Language(val code: String) : GroupSection

    /** Groups whose name does not say a language. */
    data object General : GroupSection

    /** Every language the user did not pick. */
    data object Others : GroupSection
}

internal data class ArrangedGroup<T>(val row: T, val section: GroupSection)

/**
 * The one order of a group list: favourites, the user's own categories, the user's languages in their
 * order, groups that name no language, then every other language. Inside a part the groups keep the order
 * they came in (the playlist's, or A–Z).
 *
 * A group the user moved by hand ([positions]) keeps that place among everything below the favourites, and
 * counts as part of whatever it was put between. With no languages chosen nothing is regrouped.
 */
internal fun <T : Any> arrangeGroups(
    rows: List<T>,
    key: (T) -> String,
    language: (T) -> String?,
    positions: Map<String, Int>,
    favourites: List<String>,
    languages: List<String>,
): List<ArrangedGroup<T>> {
    val byKey = rows.associateBy(key)
    val favouriteRows = favourites.distinct().mapNotNull(byKey::get)
    val favouriteKeys = favouriteRows.mapTo(HashSet(), key)
    val (pinned, free) = rows.filter { key(it) !in favouriteKeys }.partition { key(it) in positions }

    fun sectionOf(row: T): GroupSection {
        if (languages.isEmpty()) return GroupSection.General
        if (CustomizeKeys.isCustom(key(row))) return GroupSection.Own
        val code = language(row) ?: return GroupSection.General
        return if (code in languages) GroupSection.Language(code) else GroupSection.Others
    }
    fun rank(section: GroupSection): Int = when (section) {
        GroupSection.Favourites -> -2
        GroupSection.Own -> -1
        is GroupSection.Language -> languages.indexOf(section.code)
        GroupSection.General -> languages.size
        GroupSection.Others -> languages.size + 1
    }

    val sections: Map<String, GroupSection> = free.associate { key(it) to sectionOf(it) }
    val ordered = free.sortedBy { rank(sections.getValue(key(it))) } // stable: the order inside a part stays
    val placed = placePinned(ordered, pinned.map { it to positions.getValue(key(it)) })

    var current = placed.firstNotNullOfOrNull { sections[key(it)] } ?: GroupSection.General
    return favouriteRows.map { ArrangedGroup(it, GroupSection.Favourites) } + placed.map { row ->
        sections[key(row)]?.let { current = it }
        ArrangedGroup(row, current)
    }
}

/**
 * [railCategories] in the order of [arrangeGroups]. Every group list and every move of a group reads this
 * one, so what is moved is what is on screen.
 */
internal fun List<CategoryEntity>.arrangedRail(
    c: SectionCustomizations,
    kids: Boolean,
    alphabetical: Boolean,
    type: MediaType,
    prefs: GroupPreferences,
): List<ArrangedGroup<CustomizedCategory>> {
    val providerNames = associate { it.id to it.name }
    return arrangeGroups(
        rows = railCategories(c.copy(categoryPositions = emptyMap()), kids, alphabetical),
        key = { it.key },
        // The provider's name first: a group renamed "Sport" is still a Dutch one.
        language = { row -> row.categoryId?.let(providerNames::get)?.let(GroupLanguage::of) ?: GroupLanguage.of(row.displayName) },
        positions = c.categoryPositions,
        favourites = prefs.favourites[type].orEmpty(),
        languages = prefs.languages,
    )
}

/**
 * Starts moving [targetKey]. A favourite moves among the favourites, any other group among the rest: the
 * saved places of the rest do not count the favourites above them.
 */
internal fun List<ArrangedGroup<CustomizedCategory>>.beginMove(targetKey: String): CategoryMove? {
    val favourite = any { it.row.key == targetKey && it.section == GroupSection.Favourites }
    return CategoryMove.begin(filter { (it.section == GroupSection.Favourites) == favourite }.map { it.row }, targetKey)
}
