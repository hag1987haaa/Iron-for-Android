package hag1987haaa.pebble.iron.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import hag1987haaa.pebble.iron.MainActivity
import hag1987haaa.pebble.iron.R
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry

/**
 * Posts a single consolidated completion notification (separate from the ongoing tracking channel)
 * so Android forwards a clean summary to Pebble when workouts are saved and/or exported.
 */
object WorkoutNotificationHelper {
    private const val TAG = "WorkoutNotification"
    private const val SUMMARY_CHANNEL_ID = "workout_summary_channel"
    private const val SUMMARY_NOTIFICATION_BASE_ID = 2000

    enum class SaveMode {
        NORMAL,
        OFFLINE_NEW,
        OFFLINE_MERGED,
    }

    fun notifyWorkoutSaved(
        context: Context,
        run: RunActivity,
        mode: SaveMode,
        healthConnectSynced: Boolean,
        exportedFormats: List<String>,
    ) {
        try {
            val appContext = context.applicationContext
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return

            val channel = NotificationChannel(
                SUMMARY_CHANNEL_ID,
                appContext.getString(R.string.notif_summary_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)

            val title = when (mode) {
                SaveMode.NORMAL -> appContext.getString(R.string.notif_workout_saved_title)
                SaveMode.OFFLINE_NEW -> appContext.getString(R.string.notif_offline_saved_title)
                SaveMode.OFFLINE_MERGED -> appContext.getString(R.string.notif_offline_merged_title)
            }

            val workoutLabel = run.name?.takeIf { it.isNotBlank() }
                ?: WorkoutTypeRegistry.getDefinition(run.type).displayName
            val durationStr = formatDuration(run.durationSeconds)

            val details = mutableListOf<String>()
            details.add("$workoutLabel ($durationStr)")
            if (healthConnectSynced) {
                details.add(appContext.getString(R.string.notif_summary_hc_synced))
            }
            if (exportedFormats.isNotEmpty()) {
                details.add(appContext.getString(R.string.notif_summary_exported, exportedFormats.joinToString("/")))
            }
            val contentText = details.joinToString(" · ")

            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                SUMMARY_NOTIFICATION_BASE_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(appContext, SUMMARY_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(title)
                .setContentText(contentText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .build()

            val notifId = SUMMARY_NOTIFICATION_BASE_ID + ((run.id.toInt() and 0x7FFF) % 500)
            manager.notify(notifId, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post workout summary notification", e)
        }
    }

    /**
     * Fallback notification when Android 14+ blocks background ForegroundService (location) start
     * during mid-workout Bluetooth reconnect. Pebble continues recording offline safely.
     */
    fun notifyTapToEnableGps(context: Context, activityType: hag1987haaa.pebble.iron.domain.model.ActivityType) {
        try {
            val appContext = context.applicationContext
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                SUMMARY_CHANNEL_ID,
                appContext.getString(R.string.notif_summary_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            )
            manager.createNotificationChannel(channel)

            val label = WorkoutTypeRegistry.getDefinition(activityType).displayName
            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                SUMMARY_NOTIFICATION_BASE_ID + 999,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(appContext, SUMMARY_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(appContext.getString(R.string.notif_tap_enable_gps_title))
                .setContentText(appContext.getString(R.string.notif_tap_enable_gps_body, label))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(SUMMARY_NOTIFICATION_BASE_ID + 999, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post tap-to-enable-GPS notification", e)
        }
    }

    private fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }
}
