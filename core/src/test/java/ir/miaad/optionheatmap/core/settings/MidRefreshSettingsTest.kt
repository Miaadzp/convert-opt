package ir.miaad.optionheatmap.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MidRefreshSettingsTest {
    @Test fun defaultsAndBoundsAreExact(){
        val d=AppSettings()
        assertEquals(60,d.flowMidRefreshSeconds);assertEquals(60,d.smartMidRefreshSeconds)
        d.copy(flowMidRefreshSeconds=30,smartMidRefreshSeconds=30).validateMidRefreshSettings()
        d.copy(flowMidRefreshSeconds=300,smartMidRefreshSeconds=300).validateMidRefreshSettings()
    }
    @Test fun invalidValuesAreRejectedIndependently(){
        val d=AppSettings()
        assertThrows(IllegalArgumentException::class.java){d.copy(flowMidRefreshSeconds=29).validateMidRefreshSettings()}
        assertThrows(IllegalArgumentException::class.java){d.copy(flowMidRefreshSeconds=301).validateMidRefreshSettings()}
        assertThrows(IllegalArgumentException::class.java){d.copy(smartMidRefreshSeconds=29).validateMidRefreshSettings()}
        assertThrows(IllegalArgumentException::class.java){d.copy(smartMidRefreshSeconds=301).validateMidRefreshSettings()}
    }
}
