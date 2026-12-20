package ir.miaad.optionheatmap

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import ir.miaad.optionheatmap.core.alerts.AlertCenter
import ir.miaad.optionheatmap.core.calendar.WorkCalendarRepository
import ir.miaad.optionheatmap.core.settings.SettingsRepository
import ir.miaad.optionheatmap.core.data.WatchlistRepository
import ir.miaad.optionheatmap.core.settings.SymbolAlertSettingsRepository
import ir.miaad.optionheatmap.core.service.DataSyncService
import ir.miaad.optionheatmap.core.monitor.MonitorDataStore
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticStatusCenter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        DiagnosticLog.i(TAG, "POST_NOTIFICATIONS permission result=$isGranted")
    }

    private val createReportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                DiagnosticLog.i(TAG, "DIAGNOSTIC_EXPORT_STARTED")
                val saved = DiagnosticLog.export(this@MainActivity, uri)
                DiagnosticLog.i(TAG, "DIAGNOSTIC_EXPORT_FINISHED success=$saved")
                Toast.makeText(this@MainActivity, if (saved) "گزارش تشخیصی ذخیره شد" else "ذخیره گزارش ناموفق بود", Toast.LENGTH_LONG).show()
            }
        } else {
            DiagnosticLog.w(TAG, "DIAGNOSTIC_EXPORT_CANCELLED")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        DiagnosticLog.initialize(this)
        DiagnosticLog.i(TAG, "APP_CREATED sdk=${Build.VERSION.SDK_INT} packageVersion=1.0")
        SettingsRepository.initialize(this)
        WorkCalendarRepository.initialize(this)
        WatchlistRepository.initialize(this)
        MonitorDataStore.initialize(this)
        DiagnosticStatusCenter.initialize(this)
        SymbolAlertSettingsRepository.initialize(this)
        AlertCenter.initialize(this)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            AppShell(onExportDiagnostic = { createReportLauncher.launch("optionheatmap-diagnostic.txt") })
        }
    }

    override fun onResume() {
        super.onResume()
        DiagnosticLog.i(TAG, "APP_RESUMED")
        lifecycleScope.launch {
            val settings = SettingsRepository.settings.first()
            val serviceActive = DataSyncService.isServiceActive()
            if (settings.monitoringRequested) {
                if (!serviceActive) {
                    val stopReason = SettingsRepository.readServiceStopReason()
                    DiagnosticLog.i(
                        TAG,
                        "Foreground return: requested=${settings.monitoringRequested} runtimeActive=$serviceActive persistedActive=${settings.monitoringEnabled} stopReason=${stopReason ?: "none"}"
                    )
                }
                try {
                    DataSyncService.requestInitialRefresh(this@MainActivity)
                } catch (error: Exception) {
                    DiagnosticLog.e(TAG, "Could not request initial market refresh", error)
                }
            } else {
                DataSyncService.requestStop(this@MainActivity)
            }
        }
    }

    private companion object {
        const val TAG = "OH-DIAG-Main"
    }
}
