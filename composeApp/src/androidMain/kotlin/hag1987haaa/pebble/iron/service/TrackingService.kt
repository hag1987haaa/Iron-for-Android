package hag1987haaa.pebble.iron.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import hag1987haaa.pebble.iron.AndroidDependencies
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.MainActivity
import hag1987haaa.pebble.iron.R
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.tracker.RunState
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import hag1987haaa.pebble.iron.util.AutoExporter
import hag1987haaa.pebble.iron.util.HealthUtils
import hag1987haaa.pebble.iron.util.WorkoutNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

class TrackingService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifContent: String? = null
    private var isForegroundActive = false

    override fun onCreate() {
        super.onCreate()
        AndroidDependencies.initialize(this)

        // 長時間・画面オフ時でも計測を維持するため WakeLock を取得
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Iron:TrackingWakeLock")
        wakeLock?.acquire()
        Log.d("TrackingService", "WakeLock acquired")

        // ステータスと統計の変化を監視して通知を自動更新
        serviceScope.launch {
            // 状態の変化を監視
            launch {
                RunState.status.collect { status ->
                    updateNotificationByCurrentState()
                    
                    // 自動化アプリ向けインテントの送出
                    if (KmpDependencies.appSettings.isAutomationEnabled) {
                        val intent = Intent("hag1987haaa.pebble.iron.ACTION_STATE_CHANGED").apply {
                            putExtra("state_name", status.name)
                            putExtra("state_code", status.ordinal)
                            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        }
                        sendBroadcast(intent)
                    }
                }
            }

            // 統計データ（時間など）の変化を監視して、通知の内容を更新
            launch {
                RunState.currentStats.collect { stats ->
                    // ACTIVE中、またはPAUSED中なら、経過時間を含めて通知を更新
                    val status = RunState.status.value
                    if (status == RunStatus.ACTIVE || status == RunStatus.PAUSED) {
                        updateNotificationByCurrentState(stats.formattedTime)
                    }
                }
            }
        }
    }

    private fun updateNotificationByCurrentState(timeStr: String? = null) {
        val status = RunState.status.value
        if (status == RunStatus.IDLE || status == RunStatus.RESULT) return

        val statusName = when (status) {
            RunStatus.PREPARING -> getString(R.string.status_preparing)
            RunStatus.READY -> getString(R.string.status_ready)
            RunStatus.ACTIVE -> getString(R.string.status_active)
            RunStatus.PAUSED -> getString(R.string.status_paused)
            else -> getString(R.string.app_name)
        }

        val contentText = if (timeStr != null) {
            getString(R.string.notif_content_current_state, statusName) + " [$timeStr]"
        } else {
            getString(R.string.notif_content_current_state, statusName)
        }

        // 表示内容が変わっていない場合は更新をスキップ（秒間数回の冗長な更新を防ぐ）
        if (contentText == lastNotifContent) return
        lastNotifContent = contentText
        
        updateNotification(contentText, forceOngoing = (timeStr == null))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        Log.d("TrackingService", "onStartCommand: action=$action, flags=$flags")

        // OSによるメモリ不足からの再起動 (intent == null) 時の対策
        if (action == null) {
            val status = RunState.status.value
            if (status != RunStatus.IDLE && status != RunStatus.FINISHED && status != RunStatus.RESULT) {
                // 計測中なら通知を再構築してフォアグラウンドを維持
                val statusName = when (status) {
                    RunStatus.PREPARING -> getString(R.string.status_preparing)
                    RunStatus.READY -> getString(R.string.status_ready)
                    RunStatus.ACTIVE -> getString(R.string.status_active)
                    RunStatus.PAUSED -> getString(R.string.status_paused)
                    else -> getString(R.string.app_name)
                }
                updateNotification(getString(R.string.notif_content_current_state, statusName), forceOngoing = true)
            } else {
                // アイドル状態ならサービスを終了
                stopSelf()
            }
            return START_STICKY
        }

        // 終了・保存系以外のコマンドでは、GPS開始前に確実に即座にフォアグラウンド昇格 (startForeground) を完了させる
        // これにより、画面OFF時でも Android 14 の While-in-use 位置情報制限に引っかかることなく即座に GPS サーチが開始される
        var foregroundPromoted = isForegroundActive
        if (action != "SAVE" && action != "SAVE_TO_RESULT" && action != "STOP" && action != "RESET") {
            val initialStatusName = when (action) {
                "PREPARE" -> getString(R.string.status_preparing)
                "START" -> getString(R.string.status_active)
                "ATTACH_OFFLINE" -> {
                    val paused = intent.getBooleanExtra("is_paused", false)
                    if (paused) getString(R.string.status_paused) else getString(R.string.status_active)
                }
                "PAUSE" -> getString(R.string.status_paused)
                "RESUME" -> getString(R.string.status_active)
                else -> getString(R.string.app_name)
            }
            val attachTypeId = if (action == "ATTACH_OFFLINE") intent.getIntExtra("activity_type_id", -1) else -1
            val overrideUsesGps = if (attachTypeId >= 0) {
                hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.findById(attachTypeId)?.usesGps
            } else {
                null
            }
            foregroundPromoted = updateNotification(
                content = getString(R.string.notif_content_current_state, initialStatusName),
                forceOngoing = true,
                overrideUsesGps = overrideUsesGps,
            )
            if (action != "ATTACH_OFFLINE") {
                vibrateDevice()
            }
        }

        val engine = KmpDependencies.trackerEngine
        val currentStatus = RunState.status.value

        when (action) {
            "PREPARE" -> {
                if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT) engine.prepare()
            }
            "START" -> {
                if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT) {
                    engine.prepare()
                    engine.start()
                } else if (currentStatus == RunStatus.READY || currentStatus == RunStatus.PREPARING) {
                    engine.start()
                }
            }
            "ATTACH_OFFLINE" -> {
                val typeId = intent.getIntExtra("activity_type_id", 0)
                val activityType = hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.findById(typeId)?.baseActivityType
                    ?: hag1987haaa.pebble.iron.domain.model.ActivityType.entries.getOrNull(typeId)
                    ?: hag1987haaa.pebble.iron.domain.model.ActivityType.RUNNING
                if (!foregroundPromoted) {
                    // Android 14+ blocked background FGS promotion: notify user to tap & enable GPS;
                    // do NOT attach engine so Pebble continues recording offline safely.
                    Log.w("TrackingService", "ATTACH_OFFLINE: foreground promotion blocked by OS; posting fallback notification")
                    WorkoutNotificationHelper.notifyTapToEnableGps(applicationContext, activityType)
                    stopSelf()
                } else if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT) {
                    val startEpoch = intent.getLongExtra("start_epoch_sec", 0L)
                    val activeDuration = intent.getLongExtra("active_duration_sec", 0L)
                    val isPaused = intent.getBooleanExtra("is_paused", false)
                    val totalSteps = intent.getIntExtra("total_steps", 0)
                    Log.i("TrackingService", "ATTACH_OFFLINE: attaching mid-workout type=$activityType start=$startEpoch dur=${activeDuration}s paused=$isPaused steps=$totalSteps")
                    engine.attachFromOfflineWatch(
                        activityType = activityType,
                        startEpochSeconds = startEpoch,
                        activeDurationSeconds = activeDuration,
                        isPaused = isPaused,
                        initialSteps = totalSteps,
                    )
                }
            }
            "PAUSE" -> {
                if (currentStatus == RunStatus.ACTIVE) engine.pause()
            }
            "RESUME" -> {
                if (currentStatus == RunStatus.PAUSED) engine.resume()
            }
            "FINISH" -> {
                if (currentStatus == RunStatus.ACTIVE || currentStatus == RunStatus.PAUSED) engine.finish()
            }
            "SAVE_TO_RESULT" -> {
                saveWorkoutToResult()
            }
            "SAVE" -> {
                saveWorkoutAndStop()
            }
            "STOP" -> {
                engine.discard()
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForegroundActive = false
                stopSelf()
            }
            "RESET" -> {
                Log.i("TrackingService", "Action RESET: Resetting engine and stopping service")
                engine.resetToIdle()
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForegroundActive = false
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun vibrateDevice() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager
                vibratorManager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }

            vibrator?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    it.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    it.vibrate(100)
                }
            }
        } catch (e: Exception) {
            Log.e("TrackingService", "Vibration failed", e)
        }
    }

    private fun saveWorkoutToResult() {
        // 重複保存の防止
        if (RunState.status.value == RunStatus.RESULT) {
            Log.w("TrackingService", "saveWorkoutToResult: Already in RESULT state, skipping.")
            return
        }

        serviceScope.launch {
            try {
                val stats = RunState.currentStats.value
                val settings = KmpDependencies.appSettings
                
                // 保存直前に最新の設定（体重・アクティビティ種別）でカロリーを再計算
                val calories = HealthUtils.calculateCalories(
                    type = stats.activityType,
                    profile = settings.calorieProfile(),
                    durationSeconds = stats.totalSeconds,
                    distanceMeters = stats.totalDistanceMeters,
                    elevationGainMeters = stats.totalElevationGain,
                    avgHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null
                )

                val run = RunActivity(
                    startTime = stats.startTime ?: Clock.System.now(),
                    name = stats.name,
                    type = stats.activityType,
                    endTime = Clock.System.now(),
                    distanceMeters = stats.totalDistanceMeters,
                    durationSeconds = stats.totalSeconds,
                    calories = calories,
                    steps = stats.steps,
                    avgHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null,
                    maxHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.maxOrNull()?.toDouble() else null,
                    avgCadence = stats.avgCadence,
                    maxCadence = stats.maxCadence?.toDouble(),
                    avgPower = stats.avgPower,
                    maxPower = stats.maxPower?.toDouble(),
                    elevationGain = stats.totalElevationGain,
                    weatherCondition = stats.weatherCondition,
                    temperatureC = stats.temperatureC,
                    windSpeedMs = stats.windSpeedMs,
                    windDirectionDeg = stats.windDirectionDeg,
                    notes = stats.notes,
                    route = stats.route
                ).withSanitizedTimestamps()

                // 1. まずデータベースへ即座に保存（Health Connect の応答待ちで保存が遅れたり UI 側と競合するのを防止）
                val savedId = KmpDependencies.runRepository.saveRun(run)
                KmpDependencies.trackerEngine.lastSavedRunId = savedId.takeIf { it > 0L }

                // 2. Health Connect 同期を試行し、成功したら DB の healthConnectId を更新
                var hcId: String? = null
                try {
                    hcId = AndroidDependencies.healthConnectManager.writeRunActivity(run)
                    if (hcId != null && savedId != 0L) {
                        KmpDependencies.runRepository.updateHealthConnectId(savedId, hcId)
                    }
                } catch (e: Exception) {
                    Log.e("TrackingService", "Health Connect sync failed", e)
                }
                
                // 3. データベースから「保存完了した完全なデータ（route/ID含む）」を読み直して自動エクスポートを実行
                val savedRun = KmpDependencies.runRepository.getRunDetails(savedId)
                val exportedFormats = if (savedRun != null) {
                    AutoExporter.execute(applicationContext, savedRun)
                } else {
                    emptyList()
                }
                val intervalsSyncStatus = try {
                    AndroidDependencies.intervalsIcuSyncManager.syncNowOrEnqueueAutoSync(savedId)
                } catch (e: Exception) {
                    Log.e("TrackingService", "Intervals.icu auto-sync failed", e)
                    hag1987haaa.pebble.iron.sync.IntervalsAutoSyncStatus.SKIPPED
                }

                // 4. 保存・連携・エクスポート完了のサマリー通知を送出（Pebbleへも転送）
                WorkoutNotificationHelper.notifyWorkoutSaved(
                    context = applicationContext,
                    run = savedRun ?: run.copy(id = savedId),
                    mode = WorkoutNotificationHelper.SaveMode.NORMAL,
                    healthConnectSynced = hcId != null,
                    exportedFormats = exportedFormats,
                    intervalsSyncStatus = intervalsSyncStatus,
                )

                // エンジンをリザルト表示モードへ移行
                KmpDependencies.trackerEngine.saveToResult()
                
                Log.i("TrackingService", "Workout saved to RESULT state.")
                
                // ワークアウト終了に伴い、通知を消去してサービスを停止
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForegroundActive = false
                stopSelf()
            } catch (e: Exception) {
                Log.e("TrackingService", "Failed to save workout", e)
            }
        }
    }

    private fun saveWorkoutAndStop() {
        // 重複保存の防止
        if (RunState.status.value == RunStatus.IDLE) {
            Log.w("TrackingService", "saveWorkoutAndStop: Already in IDLE state, skipping.")
            return
        }

        serviceScope.launch {
            try {
                val stats = RunState.currentStats.value
                val settings = KmpDependencies.appSettings
                
                // 保存直前に最新の設定（体重・アクティビティ種別）でカロリーを再計算
                val calories = HealthUtils.calculateCalories(
                    type = stats.activityType,
                    profile = settings.calorieProfile(),
                    durationSeconds = stats.totalSeconds,
                    distanceMeters = stats.totalDistanceMeters,
                    elevationGainMeters = stats.totalElevationGain,
                    avgHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null
                )

                val run = RunActivity(
                    startTime = stats.startTime ?: Clock.System.now(),
                    name = stats.name,
                    type = stats.activityType,
                    endTime = Clock.System.now(),
                    distanceMeters = stats.totalDistanceMeters,
                    durationSeconds = stats.totalSeconds,
                    calories = calories,
                    steps = stats.steps,
                    avgHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null,
                    maxHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.maxOrNull()?.toDouble() else null,
                    avgCadence = stats.avgCadence,
                    maxCadence = stats.maxCadence?.toDouble(),
                    avgPower = stats.avgPower,
                    maxPower = stats.maxPower?.toDouble(),
                    elevationGain = stats.totalElevationGain,
                    weatherCondition = stats.weatherCondition,
                    temperatureC = stats.temperatureC,
                    windSpeedMs = stats.windSpeedMs,
                    windDirectionDeg = stats.windDirectionDeg,
                    notes = stats.notes,
                    route = stats.route
                ).withSanitizedTimestamps()
                
                // 1. まずデータベースへ即座に保存
                val savedId = KmpDependencies.runRepository.saveRun(run)
                KmpDependencies.trackerEngine.lastSavedRunId = savedId.takeIf { it > 0L }

                // 2. Health Connect 同期を試行し、成功したら DB の healthConnectId を更新
                var hcId: String? = null
                try {
                    hcId = AndroidDependencies.healthConnectManager.writeRunActivity(run)
                    if (hcId != null && savedId != 0L) {
                        KmpDependencies.runRepository.updateHealthConnectId(savedId, hcId)
                    }
                } catch (e: Exception) {
                    Log.e("TrackingService", "Health Connect sync failed", e)
                }

                // 3. 自動エクスポートを実行
                val savedRun = KmpDependencies.runRepository.getRunDetails(savedId)
                val exportedFormats = if (savedRun != null) {
                    AutoExporter.execute(applicationContext, savedRun)
                } else {
                    emptyList()
                }
                val intervalsSyncStatus = try {
                    AndroidDependencies.intervalsIcuSyncManager.syncNowOrEnqueueAutoSync(savedId)
                } catch (e: Exception) {
                    Log.e("TrackingService", "Intervals.icu auto-sync failed", e)
                    hag1987haaa.pebble.iron.sync.IntervalsAutoSyncStatus.SKIPPED
                }

                // 4. 保存・連携・エクスポート完了のサマリー通知を送出（Pebbleへも転送）
                WorkoutNotificationHelper.notifyWorkoutSaved(
                    context = applicationContext,
                    run = savedRun ?: run.copy(id = savedId),
                    mode = WorkoutNotificationHelper.SaveMode.NORMAL,
                    healthConnectSynced = hcId != null,
                    exportedFormats = exportedFormats,
                    intervalsSyncStatus = intervalsSyncStatus,
                )

                // トラッキングリセット
                KmpDependencies.trackerEngine.resetToIdle()
                
                Log.i("TrackingService", "Workout saved and service stopping.")
            } catch (e: Exception) {
                Log.e("TrackingService", "Failed to save workout", e)
            } finally {
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForegroundActive = false
                stopSelf()
            }
        }
    }

    private fun updateNotification(
        content: String,
        forceOngoing: Boolean = false,
        overrideUsesGps: Boolean? = null,
    ): Boolean {
        val channelId = "tracking_channel"
        val manager = getSystemService(NotificationManager::class.java)
        // 重要度を少し上げて、OSに無視されないようにする
        manager?.createNotificationChannel(NotificationChannel(channelId, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_DEFAULT))

        val status = RunState.status.value
        // アイドルや終了状態なら、通知を更新しようとせず、速やかにフォアグラウンドから抜ける準備をする
        // ただし forceOngoing (起動直後の即時フォアグラウンド昇格) の場合はガードをスキップして確実に startForeground を実行する
        if (!forceOngoing && (status == RunStatus.IDLE || status == RunStatus.RESULT)) {
            return isForegroundActive
        }

        val title = when(status) {
            RunStatus.ACTIVE -> getString(R.string.notif_status_active)
            RunStatus.PAUSED -> getString(R.string.notif_status_paused)
            RunStatus.PREPARING -> getString(R.string.notif_status_preparing)
            RunStatus.READY -> getString(R.string.notif_status_ready)
            else -> getString(R.string.app_name)
        }

        val isOngoing = forceOngoing || (status != RunStatus.IDLE && status != RunStatus.RESULT)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_stat_iron)
            .setOngoing(isOngoing)
            .setOnlyAlertOnce(true) // 重要：更新時に音やバイブを鳴らさない（Pebbleへの通知飛びを防ぐ）
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()

        if (!isForegroundActive) {
            val usesGps = overrideUsesGps ?: hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
                .getDefinition(RunState.currentStats.value.activityType).usesGps
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val fgsType = if (usesGps) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    }
                    startForeground(1, notification, fgsType)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                } else {
                    startForeground(1, notification)
                }
                isForegroundActive = true
                Log.d("TrackingService", "Service successfully promoted to foreground (usesGps=$usesGps)")
                return true
            } catch (e: Exception) {
                Log.e("TrackingService", "Failed to start foreground (usesGps=$usesGps)", e)
                return false
            }
        } else {
            try {
                manager?.notify(1, notification)
            } catch (e: Exception) {
                Log.e("TrackingService", "Failed to update notification via notify()", e)
            }
            return true
        }
    }

    override fun onDestroy() {
        isForegroundActive = false
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
                Log.d("TrackingService", "WakeLock released")
            }
        }
        serviceScope.coroutineContext.cancelChildren()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
