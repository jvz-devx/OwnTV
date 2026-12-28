package tv.own.owntv.features.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LookArrivalTest {
    @Test
    fun allPartsAreAwayAtTheStartAndThereAtTheEnd() {
        ExamplePart.entries.forEach {
            assertEquals(0f, arrivalOf(it, 0f), 0f)
            assertEquals(1f, arrivalOf(it, 1f), 0.0001f)
            assertEquals(1f, arrivalOf(it, 1.5f), 0.0001f)
        }
    }

    @Test
    fun theyComeOneAfterTheOtherAndNeverGoBack() {
        val steps = (0..50).map { it / 50f }
        steps.forEach { at ->
            val parts = ExamplePart.entries.map { arrivalOf(it, at) }
            assertEquals("$at", parts.sortedDescending(), parts)
        }
        ExamplePart.entries.forEach { part -> steps.zipWithNext { a, b -> assertTrue(arrivalOf(part, b) >= arrivalOf(part, a)) } }
        assertTrue(arrivalOf(ExamplePart.MENU, 0.2f) > 0.4f)
        assertEquals(0f, arrivalOf(ExamplePart.COLUMN, 0.2f), 0f)
    }
}
