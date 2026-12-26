package io.github.nanomuse.ui.today

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TaskDueDateFormattingTest {
    @Test
    fun offsetTimestampsDisplayInTheDeviceTimeZone() {
        val losAngeles = ZoneId.of("America/Los_Angeles")
        val parsed = parseTaskDueAt("2026-12-26T10:00:00+08:00", losAngeles)
        assertNotNull(parsed)
        assertEquals("2026-12-25 18:00", taskDueAtLabel("2026-12-26T10:00:00+08:00", losAngeles))
    }

    @Test
    fun dateOnlyDeadlinesUseTheExistingNineAmConvention() {
        val zone = ZoneId.of("Asia/Shanghai")
        val parsed = parseTaskDueAt("2026-12-31", zone)
        assertNotNull(parsed)
        assertEquals(9, parsed!!.hour)
        assertEquals("2026-12-31 09:00", taskDueAtLabel("2026-12-31", zone))
        assertEquals("2026-12-31T09:30:00+08:00", taskDueAtISO8601(
            LocalDate.of(2026, 12, 31),
            LocalTime.of(9, 30),
            zone,
        ))
    }

    @Test
    fun reminderClockUsesItsSavedTimezoneInsteadOfTheDeviceTimezone() {
        val timestamp = "2026-12-26T12:00:00+08:00"
        assertEquals("12:00", todayClockLabel(timestamp, "Asia/Shanghai"))
        assertEquals("20:00", todayClockLabel(timestamp, "America/Los_Angeles"))
    }

    @Test
    fun invalidDatesStayVisibleRatherThanBeingSilentlyChanged() {
        assertEquals("next Tuesday", taskDueAtLabel("next Tuesday"))
    }
}
