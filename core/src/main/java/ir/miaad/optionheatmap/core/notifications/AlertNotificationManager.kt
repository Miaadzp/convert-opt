package ir.miaad.optionheatmap.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import ir.miaad.optionheatmap.core.alerts.AlertEntry
import ir.miaad.optionheatmap.core.alerts.AlertCatalog
import ir.miaad.optionheatmap.core.monitor.AlertKind
import ir.miaad.optionheatmap.core.settings.AppSettings
import ir.miaad.optionheatmap.core.diagnostics.DiagnosticLog

data class AlertNotificationStatus(
    val notificationsAllowed: Boolean,
    val channelBlocked: Boolean
)

object AlertNotificationManager {
    const val CHANNEL_ID = "market_alerts_v1"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "هشدارهای رصد بازار",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "هشدارهای صف و حجم معاملات"
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun status(context: Context): AlertNotificationStatus {
        val appNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val runtimePermissionGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val channelBlocked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java)
                .getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        } else {
            false
        }
        return AlertNotificationStatus(
            notificationsAllowed = appNotificationsEnabled && runtimePermissionGranted,
            channelBlocked = channelBlocked
        )
    }

    fun post(context: Context, entry: AlertEntry, settings: AppSettings) {
        if (!settings.notificationsEnabled || !isKindEnabled(entry.alert.kind, settings)) {
            DiagnosticLog.i("OH-Notifications", "SYSTEM_NOTIFICATION_SKIPPED symbol=${entry.alert.symbol} reason=disabled_by_settings kind=${entry.alert.kind}")
            return
        }
        val currentStatus = status(context)
        if (!currentStatus.notificationsAllowed || currentStatus.channelBlocked) {
            DiagnosticLog.w("OH-Notifications", "SYSTEM_NOTIFICATION_BLOCKED symbol=${entry.alert.symbol} permissionAllowed=${currentStatus.notificationsAllowed} channelBlocked=${currentStatus.channelBlocked}")
            return
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: run {
            DiagnosticLog.e("OH-Notifications", "SYSTEM_NOTIFICATION_FAILED symbol=${entry.alert.symbol} reason=launch_intent_missing")
            return
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val notificationId = entry.notificationKey.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(entry.alert.symbol)
            .setContentText(AlertCatalog.notificationText(entry.alert))
            .setStyle(NotificationCompat.BigTextStyle().bigText(AlertCatalog.notificationText(entry.alert)))
            .setWhen(entry.alert.timeMs)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
        DiagnosticLog.i("OH-Notifications", "SYSTEM_NOTIFICATION_POSTED symbol=${entry.alert.symbol} kind=${entry.alert.kind} notificationId=$notificationId")
    }

    private fun isKindEnabled(kind: AlertKind, settings: AppSettings): Boolean = when (kind) {
        AlertKind.QUEUE_BUY_DROP -> settings.notifyQueueBuyDrop
        AlertKind.QUEUE_SELL_DROP -> settings.notifyQueueSellDrop
        AlertKind.QUEUE_GONE -> settings.notifyQueueGone
        AlertKind.VOLUME_SPIKE -> settings.notifyVolumeSpike
    }
}
