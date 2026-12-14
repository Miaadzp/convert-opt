package ir.miaad.optionheatmap

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ir.miaad.optionheatmap.core.calendar.JalaliDate
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettings
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettingsRepository
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StoragePersistenceInstrumentedTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun watchlistChangesArePersisted() {
        val prefs = context.getSharedPreferences("option_heatmap_watchlist", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().clear().commit())

        WatchlistRepository.initialize(context)
        WatchlistRepository.clear()

        assertTrue(WatchlistRepository.add("ins-100", "نماد", "نام کامل"))
        assertFalse(WatchlistRepository.add("ins-100", "نماد", "نام کامل"))
        assertTrue(WatchlistRepository.setEnabled("ins-100", false))

        val stored = JSONArray(prefs.getString("items", "[]"))
        assertEquals(1, stored.length())
        assertEquals("ins-100", stored.getJSONObject(0).getString("insCode"))
        assertFalse(stored.getJSONObject(0).getBoolean("enabled"))

        assertTrue(WatchlistRepository.remove("ins-100"))
        assertEquals(0, JSONArray(prefs.getString("items", "[]")).length())
    }

    @Test
    fun independentSymbolAlertSwitchesDoNotOverwriteEachOther() {
        val prefs = context.getSharedPreferences(
            "option_heatmap_symbol_alert_settings",
            Context.MODE_PRIVATE
        )
        assertTrue(prefs.edit().clear().commit())

        SymbolAlertSettingsRepository.initialize(context)

        // Simulate two fast changes from UI controls that may have rendered the same old state.
        assertTrue(SymbolAlertSettingsRepository.setInAppEnabled("ins-200", false))
        assertTrue(SymbolAlertSettingsRepository.setSystemNotificationEnabled("ins-200", false))

        assertEquals(
            SymbolAlertSettings(false, false),
            SymbolAlertSettingsRepository.get("ins-200")
        )
        assertFalse(prefs.getBoolean("instrument_ins-200_in_app", true))
        assertFalse(prefs.getBoolean("instrument_ins-200_system_notification", true))
    }

    @Test
    fun calendarManualOverrideIsPersistedAndCanBeRemoved() {
        val prefs = context.getSharedPreferences("work_calendar", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().clear().commit())

        WorkCalendarRepository.initialize(context)
        val date = (1..31)
            .map { JalaliDate(1405, 1, it) }
            .first { !WorkCalendarRepository.isWeekend(it) }

        assertTrue(WorkCalendarRepository.toggleManualOverride(date))
        assertTrue(WorkCalendarRepository.state.value.manualOverrides.containsKey(date.key()))

        val stored = JSONObject(prefs.getString("manual_overrides", "{}"))
        assertTrue(stored.has(date.key()))

        assertTrue(WorkCalendarRepository.toggleManualOverride(date))
        assertFalse(WorkCalendarRepository.state.value.manualOverrides.containsKey(date.key()))
        assertFalse(JSONObject(prefs.getString("manual_overrides", "{}")).has(date.key()))
    }
}
