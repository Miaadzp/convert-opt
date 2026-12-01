package ir.miaad.optionheatmap.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AppSettingsTest {
    @Test
    fun shortRefreshDefaultsAndBoundariesAreExact() {
        val defaults = AppSettings()
        assertEquals(10, defaults.flowRefreshSeconds)
        assertEquals(15, defaults.smartRefreshSeconds)
        defaults.copy(flowRefreshSeconds = 5, smartRefreshSeconds = 10).validateShortRefreshSettings()
        defaults.copy(flowRefreshSeconds = 120, smartRefreshSeconds = 120).validateShortRefreshSettings()
    }

    @Test
    fun valuesOutsideEachIndependentRangeAreRejected() {
        val defaults = AppSettings()
        assertThrows(IllegalArgumentException::class.java) {
            defaults.copy(flowRefreshSeconds = 4).validateShortRefreshSettings()
        }
        assertThrows(IllegalArgumentException::class.java) {
            defaults.copy(smartRefreshSeconds = 9).validateShortRefreshSettings()
        }
        assertThrows(IllegalArgumentException::class.java) {
            defaults.copy(flowRefreshSeconds = 121).validateShortRefreshSettings()
        }
        assertThrows(IllegalArgumentException::class.java) {
            defaults.copy(smartRefreshSeconds = 121).validateShortRefreshSettings()
        }
    }
}
