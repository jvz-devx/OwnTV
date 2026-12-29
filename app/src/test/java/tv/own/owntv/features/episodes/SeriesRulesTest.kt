package tv.own.owntv.features.episodes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.own.owntv.core.customize.SectionCustomizations
import tv.own.owntv.core.database.entity.SeriesEntity
import tv.own.owntv.features.live.ListRules

class SeriesRulesTest {

    private val series = SeriesEntity(id = 1, sourceId = 7, categoryId = 3, name = "The Harbor", remoteId = "42")

    @Test
    fun hiddenSeriesAndGroupsAreLeftOut() {
        assertTrue(ListRules(SectionCustomizations(), emptySet()).shows(series))
        assertTrue(ListRules(SectionCustomizations(), setOf(4)).shows(series))
        assertTrue(ListRules(SectionCustomizations(), setOf(3)).shows(series.copy(categoryId = null)))
        // The user's own choice, a closed lock and a Kids profile all arrive as a group that is hidden.
        assertFalse(ListRules(SectionCustomizations(), setOf(3)).shows(series))
        assertFalse(ListRules(SectionCustomizations(hiddenItems = mapOf("7:42" to "The Harbor")), emptySet()).shows(series))
    }
}
