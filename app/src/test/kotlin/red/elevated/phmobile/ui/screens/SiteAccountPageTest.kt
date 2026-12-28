package red.elevated.phmobile.ui.screens

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SiteAccountPageTest {
    private val zone = TimeZone.getDefault()

    @After fun putBack() = TimeZone.setDefault(zone)

    @Test fun signInTimesAreTheOnesHere() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Vienna"))
        val shown = localTime("2026-12-27 23:30:00")
        assertTrue("half past midnight of the next day: $shown", "28" in shown && "27" !in shown && "30" in shown)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertTrue("27" in localTime("2026-12-27 23:30:00"))
    }

    @Test fun anotherFormIsShownAsItCame() {
        assertEquals("2 days ago", localTime("2 days ago"))
        assertEquals("", localTime(""))
    }
}
