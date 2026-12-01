package ir.miaad.optionheatmap.core.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SettingsRepositoryTest {
    @Test
    fun shortRefreshSettingsArePersistedAndRestored() = runBlocking {
        val directory = Files.createTempDirectory("option-settings-test").toFile()
        val file = File(directory, "settings.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        SettingsRepository.initializeForTests(dataStore)

        SettingsRepository.save(AppSettings(flowRefreshSeconds = 27, smartRefreshSeconds = 43))
        val restored = SettingsRepository.settings.first()

        assertEquals(27, restored.flowRefreshSeconds)
        assertEquals(43, restored.smartRefreshSeconds)
        scope.cancel()
    }

    @Test
    fun repositoryRejectsOutOfRangeRefreshSettingsBeforeWriting() = runBlocking {
        val directory = Files.createTempDirectory("option-settings-invalid-test").toFile()
        val file = File(directory, "settings.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file }
        )
        SettingsRepository.initializeForTests(dataStore)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { SettingsRepository.save(AppSettings(flowRefreshSeconds = 4)) }
        }
        scope.cancel()
    }
}
