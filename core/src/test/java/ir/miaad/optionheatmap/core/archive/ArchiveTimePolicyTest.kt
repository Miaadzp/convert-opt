package ir.miaad.optionheatmap.core.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ArchiveTimePolicyTest {
    private val tehran = ZoneId.of("Asia/Tehran")

    private fun timestamp(hour: Int, minute: Int): Long =
        LocalDate.of(2026, 1, 5).atTime(hour, minute).atZone(tehran).toInstant().toEpochMilli()

    @Test
    fun sessionContains256MinutesIncluding1300() {
        assertEquals(256, ArchiveTimePolicy.MINUTE_COUNT)
        assertEquals(0, ArchiveTimePolicy.minuteIndexAt(timestamp(8, 45)))
        assertEquals(255, ArchiveTimePolicy.minuteIndexAt(timestamp(13, 0)))
    }

    @Test
    fun timestampsOutsideSessionAreRejected() {
        assertNull(ArchiveTimePolicy.minuteIndexAt(timestamp(8, 44)))
        assertNull(ArchiveTimePolicy.minuteIndexAt(timestamp(13, 1)))
    }
}
