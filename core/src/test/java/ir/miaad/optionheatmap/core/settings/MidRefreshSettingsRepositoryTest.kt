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

class MidRefreshSettingsRepositoryTest {
    @Test fun midSettingsPersistAndRestoreIndependently()=runBlocking{
        val dir=Files.createTempDirectory("mid-settings-test").toFile()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val dataStore=PreferenceDataStoreFactory.create(scope=scope,produceFile={File(dir,"settings.preferences_pb")})
        SettingsRepository.initializeForTests(dataStore)
        SettingsRepository.save(AppSettings(flowMidRefreshSeconds=75,smartMidRefreshSeconds=90))
        val restored=SettingsRepository.settings.first()
        assertEquals(75,restored.flowMidRefreshSeconds);assertEquals(90,restored.smartMidRefreshSeconds)
        scope.cancel()
    }
    @Test fun invalidMidSettingsAreRejectedBeforePersistence()=runBlocking{
        val dir=Files.createTempDirectory("mid-settings-invalid").toFile()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val dataStore=PreferenceDataStoreFactory.create(scope=scope,produceFile={File(dir,"settings.preferences_pb")})
        SettingsRepository.initializeForTests(dataStore)
        assertThrows(IllegalArgumentException::class.java){runBlocking{SettingsRepository.save(AppSettings(flowMidRefreshSeconds=301))}}
        scope.cancel()
    }
}
