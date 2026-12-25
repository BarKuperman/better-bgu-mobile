package com.betterbgu.app.core.notifications

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnouncementCheckTest {
    @Test fun historyIsBoundedAndDoesNotIncludeErrorDetails() {
        var raw = "invalid"
        val outcome = AnnouncementCheck.outcome(IOException("private"), true, 2, true)
        assertEquals("Partial check · Connection failed · 2 posted · Notifications blocked", outcome)
        for (i in 1L..7L) raw = AnnouncementCheck.append(raw, AnnouncementCheck(i, outcome))
        assertEquals((7L downTo 3L).toList(), AnnouncementCheck.history(raw).map { it.time })
        assertEquals("No changes", AnnouncementCheck.outcome(null, false, 0, false))
    }
}
