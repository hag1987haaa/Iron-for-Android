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
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.sync.IntervalsAutoSyncStatus

/**
 * Posts a single consolidated completion notification (separate from the ongoing tracking channel)
 * so Android forwards a clean summary to Pebble when workouts are saved and/or exported.
 */
object WorkoutNotificationHelper {
    private const val TAG = "WorkoutNotification"
    private const val SUMMARY_CHANNEL_ID = "workout_summary_channel"
    private const val SUMMARY_NOTIFICATION_BASE_ID = 2000
    private const val VOICE_NOTE_CHANNEL_ID = "voice_note_channel"
    private const val VOICE_NOTE_NOTIFICATION_BASE_ID = 3000
    private var voiceNoteNotifCounter = 0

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
        intervalsSyncStatus: IntervalsAutoSyncStatus = IntervalsAutoSyncStatus.SKIPPED,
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

            val activityLabel = localizedActivityName(appContext, run.type)
            val title = when (mode) {
                SaveMode.NORMAL -> appContext.getString(R.string.notif_workout_saved_title, activityLabel)
                SaveMode.OFFLINE_NEW -> appContext.getString(R.string.notif_offline_saved_title)
                SaveMode.OFFLINE_MERGED -> appContext.getString(R.string.notif_offline_merged_title)
            }

            val durationStr = formatDuration(run.durationSeconds)
            val isMetric = try {
                hag1987haaa.pebble.iron.KmpDependencies.appSettings.isMetric
            } catch (_: Exception) {
                true
            }

            val details = mutableListOf<String>()
            details.add(durationStr)
            if (run.distanceMeters > 0.0) {
                val distVal = if (isMetric) run.distanceMeters / 1000.0 else run.distanceMeters / 1609.344
                val unit = if (isMetric) "km" else "mi"
                details.add("%.2f%s".format(distVal, unit))
            }
            val noteCount = countNotes(run.notes)
            if (noteCount > 0) {
                details.add(appContext.getString(R.string.notif_summary_notes_count, noteCount))
            }
            if (healthConnectSynced) {
                details.add(appContext.getString(R.string.notif_summary_hc_synced))
            }
            when (intervalsSyncStatus) {
                IntervalsAutoSyncStatus.SYNCED -> details.add(appContext.getString(R.string.notif_summary_intervals_synced))
                IntervalsAutoSyncStatus.QUEUED -> details.add(appContext.getString(R.string.notif_summary_intervals_queued))
                IntervalsAutoSyncStatus.SKIPPED -> Unit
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
                .setSmallIcon(R.drawable.ic_stat_iron)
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
                .setSmallIcon(R.drawable.ic_stat_iron)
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

    /**
     * Posts a confirmation notification containing the saved voice memo transcription
     * on a dedicated channel so Pebble can mirror it to the watch without blocking dictation.
     */
    fun notifyVoiceNoteSaved(context: Context, savedEntry: String) {
        val text = savedEntry.trim()
        if (text.isEmpty()) return
        try {
            val appContext = context.applicationContext
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return

            val channel = NotificationChannel(
                VOICE_NOTE_CHANNEL_ID,
                appContext.getString(R.string.notif_voice_note_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)

            val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val notifId = VOICE_NOTE_NOTIFICATION_BASE_ID + (voiceNoteNotifCounter++ % 200)
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                notifId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val notification = NotificationCompat.Builder(appContext, VOICE_NOTE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_iron)
                .setContentTitle(appContext.getString(R.string.notif_voice_note_saved_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .build()

            manager.notify(notifId, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post voice note saved notification", e)
        }
    }

    private fun localizedActivityName(context: Context, type: ActivityType): String {
        val resId = when (type) {
            ActivityType.RUNNING -> R.string.notif_activity_running
            ActivityType.WALKING -> R.string.notif_activity_walking
            ActivityType.CYCLING -> R.string.notif_activity_cycling
            ActivityType.HIKING -> R.string.notif_activity_hiking
            ActivityType.KAYAKING -> R.string.notif_activity_kayaking
            ActivityType.ROWING -> R.string.notif_activity_rowing
            ActivityType.OTHER -> R.string.notif_activity_other
            ActivityType.TRAIL_RUNNING -> R.string.notif_activity_trail_running
            ActivityType.MTB -> R.string.notif_activity_mtb
            ActivityType.SKIING -> R.string.notif_activity_skiing
            ActivityType.DOWNHILL_SKIING -> R.string.notif_activity_downhill_skiing
            ActivityType.SNOWBOARDING -> R.string.notif_activity_snowboarding
            ActivityType.SUP -> R.string.notif_activity_sup
            ActivityType.INLINE_SKATING -> R.string.notif_activity_inline_skating
            ActivityType.TREADMILL -> R.string.notif_activity_treadmill
            ActivityType.INDOOR_CYCLING -> R.string.notif_activity_indoor_cycling
            ActivityType.STRENGTH_TRAINING -> R.string.notif_activity_strength_training
            ActivityType.CLIMBING -> R.string.notif_activity_climbing
            ActivityType.BOULDERING -> R.string.notif_activity_bouldering
            ActivityType.HR_ONLY -> R.string.notif_activity_hr_only
        }
        return context.getString(resId)
    }

    private fun countNotes(notes: String?): Int {
        if (notes.isNullOrBlank()) return 0
        return notes.lineSequence()
            .map { it.trim() }
            .count { it.isNotEmpty() && it != "--- Post ---" }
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
