package red.elevated.phmobile.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import red.elevated.phmobile.extractor.model.PhotoSegment.GAY
import red.elevated.phmobile.extractor.model.PhotoSegment.SAPPHIC
import red.elevated.phmobile.extractor.model.PhotoSegment.SOLO_FEMALE
import red.elevated.phmobile.extractor.model.PhotoSegment.STRAIGHT
import red.elevated.phmobile.extractor.model.PhotoSegment.UNCATEGORIZED
import red.elevated.phmobile.extractor.model.Segment

class PhotoKindsTest {
    @Test fun startsLikeTheSite() {
        assertEquals(setOf(SOLO_FEMALE, STRAIGHT), PhotoKinds.shown(Segment.STRAIGHT, searching = false))
        // The site's own search includes the albums nobody has sorted.
        assertEquals(setOf(SOLO_FEMALE, STRAIGHT, UNCATEGORIZED), PhotoKinds.shown(Segment.STRAIGHT, searching = true))
        assertEquals(setOf(GAY), PhotoKinds.shown(Segment.GAY, searching = true))
    }

    @Test fun kindsCombineAndOneStays() {
        assertEquals(setOf(GAY, STRAIGHT), PhotoKinds.toggle(setOf(GAY), STRAIGHT))
        assertEquals(setOf(STRAIGHT), PhotoKinds.toggle(setOf(GAY, STRAIGHT), GAY))
        assertNull(PhotoKinds.toggle(setOf(GAY), GAY))
    }

    @Test fun aChoiceHoldsForItsPartOnly() {
        PhotoKinds.choose(Segment.SAPPHIC, setOf(SAPPHIC))
        assertEquals(setOf(SAPPHIC), PhotoKinds.shown(Segment.SAPPHIC, searching = false))
        assertEquals(setOf(SAPPHIC), PhotoKinds.shown(Segment.SAPPHIC, searching = true))
        assertEquals(setOf(SOLO_FEMALE, STRAIGHT), PhotoKinds.shown(Segment.STRAIGHT, searching = false))
    }
}
