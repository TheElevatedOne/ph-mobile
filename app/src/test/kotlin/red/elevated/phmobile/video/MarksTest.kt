package red.elevated.phmobile.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import red.elevated.phmobile.extractor.model.ActionMark

class MarksTest {
    private val marks = listOf(ActionMark("Clouds", 4), ActionMark("Harbor", 9))

    @Test
    fun thePresentPart() {
        assertNull(marks.at(3))
        assertEquals("Clouds", marks.at(4)?.name)
        assertEquals("Clouds", marks.at(8)?.name)
        assertEquals("Harbor", marks.at(500)?.name)
        assertNull(emptyList<ActionMark>().at(5))
    }

    @Test
    fun theLineIsCutWhereAPartBegins() {
        assertEquals(listOf(0f to 1f), parts(emptyList()))
        assertEquals(listOf(0f to 0.2f, 0.2f to 0.5f, 0.5f to 1f), parts(listOf(0.5f, 0f, 0.2f, 0.2f, 1f)))
    }
}
