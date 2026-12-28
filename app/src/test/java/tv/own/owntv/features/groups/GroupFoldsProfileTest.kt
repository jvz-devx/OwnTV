package tv.own.owntv.features.groups

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.own.owntv.core.model.MediaType

class GroupFoldsProfileTest {

    @Test
    fun `another profile starts with its own folds`() {
        val state = GroupColumnState(MediaType.LIVE)
        val opened = GroupFolds().withAll(GroupSection.General)
        keepGroupFoldsFor(1)
        state.folds = opened
        keepGroupFoldsFor(1)
        assertEquals(opened, state.folds)
        keepGroupFoldsFor(2)
        assertEquals(GroupFolds(), state.folds)
    }
}
