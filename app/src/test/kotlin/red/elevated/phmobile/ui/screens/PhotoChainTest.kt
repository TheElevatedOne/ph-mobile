package red.elevated.phmobile.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import red.elevated.phmobile.extractor.model.PhotoDetail

/** A photo that was opened by itself goes on through its album, one neighbour after the other. */
class PhotoChainTest {
    private fun photo(id: Long, previous: Long?, next: Long?) =
        PhotoDetail(id, null, 1, "Album", previous, next, null, null, null, null, null, null, false, null, null, null)

    @Test fun growsAtBothEnds() {
        var chain = listOf(5L)
        chain = PhotoViewModel.longer(chain, photo(5, 4, 6)); assertEquals(listOf(4L, 5, 6), chain)
        chain = PhotoViewModel.longer(chain, photo(6, 5, 7)); assertEquals(listOf(4L, 5, 6, 7), chain)
        chain = PhotoViewModel.longer(chain, photo(4, null, 5)); assertEquals(listOf(4L, 5, 6, 7), chain)
        assertSame("one in the middle adds nothing", chain, PhotoViewModel.longer(chain, photo(5, 40, 60)))
    }

    /** The site's last photo leads to the first one again. */
    @Test fun aCircleEnds() {
        var chain = listOf(1L)
        for (p in listOf(photo(1, 3, 2), photo(2, 1, 3), photo(3, 2, 1))) chain = PhotoViewModel.longer(chain, p)
        assertEquals(listOf(3L, 1, 2), chain)
        assertEquals(listOf(2L, 1), PhotoViewModel.longer(listOf(1), photo(1, 2, 2)))
        assertEquals(listOf(1L), PhotoViewModel.longer(listOf(1), photo(1, 1, 1)))
    }
}
