package hag1987haaa.pebble.iron.pebble

import android.util.Log
import android.content.Intent
import android.app.ActivityOptions
import android.app.PendingIntent
import android.os.Build
import android.media.AudioManager
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.WatchIdentifier
import io.rebble.pebblekit2.common.model.ReceiveResult
import hag1987haaa.pebble.iron.AndroidDependencies
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.model.AppEventID
import hag1987haaa.pebble.iron.domain.settings.LongPressMode
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import hag1987haaa.pebble.iron.util.toActivePlannedPoints
import java.util.UUID
import kotlinx.coroutines.*

class PebbleCommandService : BasePebbleListenerService() {

    companion object {
        var lastConnectedWatch: WatchIdentifier? = null
        private var lastCommandTime = 0L
        private var lastCommandVal = -1
        private const val DEBOUNCE_MS = 200L

        private const val KEY_CMD = PebbleProtocolKeys.KEY_CMD
        private const val KEY_HR = PebbleProtocolKeys.KEY_HR
        private const val KEY_MEDIA_CMD = PebbleProtocolKeys.KEY_MEDIA_CMD
        private const val KEY_STEPS = PebbleProtocolKeys.KEY_STEPS
        private const val KEY_ACTIVITY_TYPE = PebbleProtocolKeys.KEY_ACTIVITY_TYPE
        private const val KEY_MID_ID = PebbleProtocolKeys.KEY_MID_ID
        private const val KEY_LOWER_ID = PebbleProtocolKeys.KEY_LOWER_ID
        private const val KEY_EVENT = PebbleProtocolKeys.KEY_EVENT
        private const val KEY_MAP_STATE = PebbleProtocolKeys.KEY_MAP_STATE
        private const val KEY_PAN_DX = PebbleProtocolKeys.KEY_PAN_DX
        private const val KEY_PAN_DY = PebbleProtocolKeys.KEY_PAN_DY
        private const val KEY_COURSES_DATA = PebbleProtocolKeys.KEY_COURSES_DATA
        private const val KEY_TELEMETRY_BATCH = PebbleProtocolKeys.KEY_TELEMETRY_BATCH
        private const val KEY_OFFLINE_SESSION = PebbleProtocolKeys.KEY_OFFLINE_SESSION
        private const val KEY_WATCH_BATTERY = PebbleProtocolKeys.KEY_WATCH_BATTERY
        private const val KEY_VOICE_NOTE = PebbleProtocolKeys.KEY_VOICE_NOTE
    }

    override fun onCreate() {
        super.onCreate()
        try {
            AndroidDependencies.initialize(applicationContext)
        } catch (e: Exception) {
            Log.e("PebbleCommand", "Init failed", e)
        }
    }

    override suspend fun onMessageReceived(
        watchappUUID: UUID,
        data: Map<UInt, PebbleDictionaryItem>,
        watch: WatchIdentifier
    ): ReceiveResult {
        // --- 画面オフ時のレスポンス改善対策 ---
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Iron:CommandWakeLock")
        wakeLock.acquire(3000) 
        
        Log.d("PebbleCommand", "--- MESSAGE RECEIVED --- From: $watch")
        lastConnectedWatch = watch

        val engine = KmpDependencies.trackerEngine

        // アイドル時にウォッチからメッセージ（起動・同期）を受信したらGPSを先行ウォームアップ
        if (engine.statistics.value.status == RunStatus.IDLE) {
            engine.warmupGps()
        }

        // 1. 同期項目の処理 (Activity Type, HR, Steps, Mid/Lower ID, Map State)
        
        // Activity Type (10012)
        data[KEY_ACTIVITY_TYPE]?.let { parsePebbleItemToInt(it) }?.let { typeIdx ->
            try {
                val workoutDef = WorkoutTypeRegistry.findById(typeIdx)
                if (workoutDef != null) {
                    Log.i("PebbleCommand", "Changing Activity Type to: ${workoutDef.name} (${workoutDef.baseActivityType})")
                    engine.setActivityType(workoutDef.baseActivityType)
                } else {
                    val types = ActivityType.entries
                    if (typeIdx in types.indices) {
                        val newType = types[typeIdx]
                        Log.i("PebbleCommand", "Changing Activity Type to fallback: $newType")
                        engine.setActivityType(newType)
                    }
                }
            } catch (e: Exception) {
                Log.e("PebbleCommand", "Failed to change Activity Type", e)
            }
        }

        // Offline Session Metadata (10030): optional envelope from newer watchapp for standalone offline workouts
        val offlineSessionMeta = (data[KEY_OFFLINE_SESSION] as? PebbleDictionaryItem.Bytes)?.let { item ->
            hag1987haaa.pebble.iron.domain.tracker.PebbleOfflineSessionDecoder.decode(item.value).also { decoded ->
                if (decoded != null) {
                    Log.i(
                        "PebbleCommand",
                        "Offline Session Meta: state=${decoded.sessionState}, type=${decoded.activityTypeId}, start=${decoded.startEpochSeconds}, end=${decoded.endEpochSeconds}, dur=${decoded.activeDurationSeconds}s, steps=${decoded.totalSteps}"
                    )
                } else {
                    Log.w("PebbleCommand", "Failed to decode Offline Session Meta (${item.value.size} bytes)")
                }
            }
        }

        // Telemetry Batch (10029): unified real-time + offline buffered HR & steps
        var handledTelemetryBatch = false
        (data[KEY_TELEMETRY_BATCH] as? PebbleDictionaryItem.Bytes)?.let { item ->
            val batch = hag1987haaa.pebble.iron.domain.tracker.PebbleTelemetryBatchDecoder.decode(item.value)
            if (batch != null) {
                handledTelemetryBatch = true
                Log.i(
                    "PebbleCommand",
                    "Telemetry Batch: count=${batch.samples.size}, interval=${batch.intervalSeconds}s, live=${batch.isLive}, hasMore=${batch.hasMore}, persist=${batch.isFromPersist}"
                )
                val status = engine.statistics.value.status
                if (status == RunStatus.IDLE || status == RunStatus.RESULT) {
                    PebbleSavedRunBackfillManager.enqueue(applicationContext, batch, offlineSessionMeta)
                } else {
                    engine.ingestPebbleTelemetryBatch(batch)
                }
            } else {
                Log.w("PebbleCommand", "Failed to decode Telemetry Batch (${item.value.size} bytes)")
            }
        }

        // Standalone finished offline session metadata (e.g. 0-sample short workout)
        if (!handledTelemetryBatch && offlineSessionMeta != null && offlineSessionMeta.isFinished) {
            val status = engine.statistics.value.status
            if (status == RunStatus.IDLE || status == RunStatus.RESULT) {
                PebbleSavedRunBackfillManager.enqueueOfflineSession(applicationContext, offlineSessionMeta)
            }
        }

        // Mid-workout offline attach probe (ACTIVE/PAUSED): wake TrackingService and attach mid-session
        if (offlineSessionMeta != null && !offlineSessionMeta.isFinished &&
            (offlineSessionMeta.sessionState == hag1987haaa.pebble.iron.domain.tracker.PebbleOfflineSessionMeta.STATE_ACTIVE ||
                offlineSessionMeta.sessionState == hag1987haaa.pebble.iron.domain.tracker.PebbleOfflineSessionMeta.STATE_PAUSED)
        ) {
            val status = engine.statistics.value.status
            if (status == RunStatus.IDLE || status == RunStatus.RESULT) {
                val attachIntent = Intent(this, hag1987haaa.pebble.iron.service.TrackingService::class.java).apply {
                    action = "ATTACH_OFFLINE"
                    putExtra("activity_type_id", offlineSessionMeta.activityTypeId)
                    putExtra("start_epoch_sec", offlineSessionMeta.startEpochSeconds)
                    putExtra("active_duration_sec", offlineSessionMeta.activeDurationSeconds)
                    putExtra(
                        "is_paused",
                        offlineSessionMeta.sessionState == hag1987haaa.pebble.iron.domain.tracker.PebbleOfflineSessionMeta.STATE_PAUSED
                    )
                    putExtra("total_steps", offlineSessionMeta.totalSteps)
                }
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(attachIntent)
                    } else {
                        startService(attachIntent)
                    }
                } catch (e: Exception) {
                    Log.w("PebbleCommand", "Failed to start TrackingService for ATTACH_OFFLINE; posting fallback notification", e)
                    val fallbackType = WorkoutTypeRegistry.findById(offlineSessionMeta.activityTypeId)?.baseActivityType
                        ?: ActivityType.entries.getOrNull(offlineSessionMeta.activityTypeId)
                        ?: ActivityType.RUNNING
                    hag1987haaa.pebble.iron.util.WorkoutNotificationHelper.notifyTapToEnableGps(applicationContext, fallbackType)
                }
            }
        }

        // Heart Rate (10007 or 100) - legacy compatibility
        (data[KEY_HR] ?: data[100u])?.let { parsePebbleItemToInt(it) }?.let { hr ->
            Log.i("PebbleCommand", "Data: Heart Rate ($hr)")
            engine.addHeartRate(hr, source = "PEBBLE")
        }

        // Steps (10010)
        data[KEY_STEPS]?.let { parsePebbleItemToInt(it) }?.let { steps ->
            Log.i("PebbleCommand", "Data: Steps ($steps)")
            engine.updateSteps(steps)
        }

        // Mid ID (10015)
        data[KEY_MID_ID]?.let { parsePebbleItemToInt(it) }?.let { midId ->
            Log.i("PebbleCommand", "Sync: Mid ID ($midId)")
            engine.setCurrentMidId(midId)
        }

        // Lower ID (10016)
        data[KEY_LOWER_ID]?.let { parsePebbleItemToInt(it) }?.let { lowerId ->
            Log.i("PebbleCommand", "Sync: Lower ID ($lowerId)")
            engine.setCurrentLowerId(lowerId)
        }

        // Map State (10022)
        data[KEY_MAP_STATE]?.let { parsePebbleItemToInt(it) }?.let { mapState ->
            val isActive = mapState == 1
            Log.i("PebbleCommand", "Sync: Map State ($isActive)")
            engine.setMapState(isActive)
        }

        // Watch battery (10031): warn before a workout if it's low
        data[KEY_WATCH_BATTERY]?.let { parsePebbleItemToInt(it) }?.let { value ->
            val battery = hag1987haaa.pebble.iron.domain.tracker.WatchBattery.decode(value, System.currentTimeMillis())
            Log.i("PebbleCommand", "Data: Watch battery ${battery.percent}%${if (battery.charging) " (charging)" else ""}")
            engine.updateWatchBattery(battery)
        }

        // Courses Data / Toggle (10025)
        data[KEY_COURSES_DATA]?.let { parsePebbleItemToString(it) }?.let { coursesDataStr ->
            Log.i("PebbleCommand", "Sync: Courses Data ($coursesDataStr)")
            handleCoursesDataFromPebble(coursesDataStr)
        }

        // Voice Memo Transcription (10032)
        data[KEY_VOICE_NOTE]?.let { parsePebbleItemToString(it) }?.let { voiceNote ->
            val saved = engine.appendVoiceNote(voiceNote)
            Log.i("PebbleCommand", "Voice Note received (saved=$saved): $voiceNote")
            if (saved && KmpDependencies.appSettings.isVoiceMemoNotificationEnabled) {
                hag1987haaa.pebble.iron.util.WorkoutNotificationHelper.notifyVoiceNoteSaved(this, voiceNote.trim())
            }
            if (saved && engine.statistics.value.status == RunStatus.RESULT) {
                val savedId = engine.lastSavedRunId
                val updatedNotes = engine.statistics.value.notes
                if (savedId != null && savedId > 0L) {
                    try {
                        val existing = KmpDependencies.runRepository.getRunDetails(savedId)
                        if (existing != null) {
                            KmpDependencies.runRepository.updateRunWeatherAndNotes(
                                runId = savedId,
                                weatherCondition = existing.weatherCondition,
                                temperatureC = existing.temperatureC,
                                windSpeedMs = existing.windSpeedMs,
                                windDirectionDeg = existing.windDirectionDeg,
                                notes = updatedNotes,
                            )
                            if (existing.healthConnectId != null) {
                                try {
                                    AndroidDependencies.healthConnectManager.writeRunActivity(
                                        existing.copy(notes = updatedNotes)
                                    )
                                } catch (hcErr: Exception) {
                                    Log.w("PebbleCommand", "Health Connect re-sync after RESULT voice note failed", hcErr)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("PebbleCommand", "Failed to persist RESULT voice note to DB", e)
                    }
                }
            }
        }

        // 2. イベント・コマンドの処理
        var handledByEvent = false
        
        // 新プロトコル: PAN_DX (10023) / PAN_DY (10024) によるスワイプ・パン移動
        val panDx = data[KEY_PAN_DX]?.let { parsePebbleItemToInt(it) }
        val panDy = data[KEY_PAN_DY]?.let { parsePebbleItemToInt(it) }
        if (panDx != null && panDy != null) {
            handleTouchPan(panDx, panDy)
        }

        // KEY_EVENT (10018) を最優先で評価
        val eventId = data[KEY_EVENT]?.let { parsePebbleItemToInt(it) }?.let { AppEventID.fromId(it) }
        if (eventId != null && eventId != AppEventID.EVENT_NONE) {
            Log.i("PebbleCommand", "Handling AppEvent: $eventId")
            handleAppEvent(eventId)
            handledByEvent = true
        }

        // KEY_EVENT が処理されなかった場合のみ、従来のキーを評価する (後方互換)
        if (!handledByEvent) {
            // メディアコマンド (10008)
            data[KEY_MEDIA_CMD]?.let { parsePebbleItemToInt(it) }?.let { mediaCmd ->
                val settings = KmpDependencies.appSettings
                if (settings.isMusicControlEnabled) {
                    val resolvedCmd = when {
                        settings.isMusicSwipeInverted && mediaCmd == 2 -> 3
                        settings.isMusicSwipeInverted && mediaCmd == 3 -> 2
                        else -> mediaCmd
                    }
                    Log.i("PebbleCommand", "Media Command Received: $mediaCmd (resolved=$resolvedCmd)")
                    sendMediaKey(resolvedCmd)
                }
            }

            // ボタンコマンド (10000 or 0)
            (data[KEY_CMD] ?: data[0u])?.let { parsePebbleItemToInt(it) }?.let { cmd ->
                val currentTime = System.currentTimeMillis()
                if (cmd == lastCommandVal && ((currentTime - lastCommandTime) < DEBOUNCE_MS)) {
                    Log.w("PebbleCommand", "Ignoring repeated command: $cmd (debounce)")
                } else {
                    lastCommandTime = currentTime
                    lastCommandVal = cmd
                    Log.i("PebbleCommand", "Execute Legacy Command: $cmd")
                    handleLegacyCommand(cmd)
                }
            }
        }

        return ReceiveResult.Ack
    }

    private fun handleTouchPan(dx: Int, dy: Int) {
        val engine = KmpDependencies.trackerEngine
        val isMap = engine.isMapActive
        val settings = KmpDependencies.appSettings

        Log.i("PebbleCommand", "handleTouchPan: dx=$dx, dy=$dy, isMap=$isMap, isMapSwipePanEnabled=${settings.isMapSwipePanEnabled}")

        if (isMap) {
            // マップ表示中は操作中とみなして自動終了タイマーを延長
            engine.resetMapAutoCloseTimer()
            if (settings.isMapSwipePanEnabled) {
                // パン有効 -> 地図スクロール
                engine.panMap(dx, dy)
                return
            }
        }

        // 音楽操作（通常時、またはマップ表示中でマップパンが無効な場合のフォールスルー）
        val absDx = Math.abs(dx)
        val absDy = Math.abs(dy)
        val SWIPE_THRESHOLD = 15

        if (absDx >= SWIPE_THRESHOLD || absDy >= SWIPE_THRESHOLD) {
            if (absDx > absDy) {
                val invert = settings.isMusicSwipeInverted
                val isNext = if (invert) dx > 0 else dx < 0
                if (isNext) {
                    Log.i("PebbleCommand", "Touch Swipe interpreted as NEXT (dx=$dx, inverted=$invert)")
                    sendMediaKey(2) // Next
                } else {
                    Log.i("PebbleCommand", "Touch Swipe interpreted as PREV (dx=$dx, inverted=$invert)")
                    sendMediaKey(3) // Prev
                }
            } else {
                if (dy > 0) {
                    Log.i("PebbleCommand", "Touch Swipe interpreted as VOL DOWN (dy=$dy)")
                    sendMediaKey(5) // Vol Down
                } else {
                    Log.i("PebbleCommand", "Touch Swipe interpreted as VOL UP (dy=$dy)")
                    sendMediaKey(4) // Vol Up
                }
            }
        }
    }

    private fun handleAppEvent(event: AppEventID) {
        val engine = KmpDependencies.trackerEngine
        val status = engine.statistics.value.status
        val isMap = engine.isMapActive

        Log.d("PebbleCommand", "handleAppEvent: $event (isMapActive=$isMap, status=$status)")

        if (isMap) {
            when (event) {
                AppEventID.EVENT_BUTTON_UP_CLICK -> {
                    Log.i("PebbleCommand", "Map Action: Zoom In requested via UP button")
                    engine.zoomInMap()
                }
                AppEventID.EVENT_BUTTON_DOWN_CLICK -> {
                    Log.i("PebbleCommand", "Map Action: Zoom Out requested via DOWN button")
                    engine.zoomOutMap()
                }
                AppEventID.EVENT_BUTTON_SELECT_CLICK -> {
                    Log.i("PebbleCommand", "Map Action: Re-center, Reset Zoom & Toggle Orientation requested via SELECT click")
                    engine.resetAndToggleMapOrientation()
                }
                AppEventID.EVENT_BUTTON_SELECT_LONG -> {
                    Log.d("PebbleCommand", "Map Action: SELECT long press is deprecated (ignored)")
                }
                else -> {
                    Log.d("PebbleCommand", "Map Action: Ignored event $event during map active")
                }
            }
            return
        }
        
        when (event) {
            AppEventID.EVENT_BUTTON_UP_CLICK -> {
                if (status == RunStatus.FINISHED) handleLegacyCommand(7) // SAVE
                else handleLegacyCommand(1) // START/PAUSE/RESUME
            }
            AppEventID.EVENT_BUTTON_SELECT_CLICK -> {
                if (status == RunStatus.RESULT) handleLegacyCommand(9) // RESET FROM RESULT
                else handleLegacyCommand(2) // ROTATE MID / FINISH
            }
            AppEventID.EVENT_BUTTON_DOWN_CLICK -> {
                if (status == RunStatus.FINISHED) handleLegacyCommand(8) // DISCARD
                else handleLegacyCommand(6) // ROTATE GRAPH
            }
            AppEventID.EVENT_BUTTON_UP_LONG -> handleLegacyCommand(50)
            AppEventID.EVENT_BUTTON_SELECT_LONG -> handleLegacyCommand(51)
            AppEventID.EVENT_BUTTON_DOWN_LONG -> handleLegacyCommand(52)
            
            AppEventID.EVENT_TOUCH_DOUBLE_TAP -> sendMediaKey(1) // Play/Pause
            AppEventID.EVENT_TOUCH_SWIPE_LEFT -> sendMediaKey(if (KmpDependencies.appSettings.isMusicSwipeInverted) 3 else 2)
            AppEventID.EVENT_TOUCH_SWIPE_RIGHT -> sendMediaKey(if (KmpDependencies.appSettings.isMusicSwipeInverted) 2 else 3)
            AppEventID.EVENT_TOUCH_SWIPE_UP -> sendMediaKey(4)    // Vol Up
            AppEventID.EVENT_TOUCH_SWIPE_DOWN -> sendMediaKey(5)  // Vol Down
            else -> {}
        }
    }

    private fun handleLegacyCommand(cmd: Int) {
        val engine = KmpDependencies.trackerEngine
        if (engine.isMapActive) {
            Log.w("PebbleCommand", "Ignoring legacy command $cmd during map active")
            return
        }
        val currentStatus = engine.statistics.value.status

        when (cmd) {
            1 -> { // UP ボタン
                // OSのバックグラウンドサービス起動遅延を完全に迂回するため、まずその場で即座にエンジンをキック！
                when (currentStatus) {
                    RunStatus.IDLE, RunStatus.RESULT -> {
                        engine.prepare()
                        sendCommandToService("PREPARE")
                    }
                    RunStatus.PREPARING, RunStatus.READY -> {
                        engine.start()
                        sendCommandToService("START")
                    }
                    RunStatus.ACTIVE -> {
                        engine.pause()
                        sendCommandToService("PAUSE")
                    }
                    RunStatus.PAUSED -> {
                        engine.resume()
                        sendCommandToService("RESUME")
                    }
                    else -> Log.w("PebbleCommand", "UP ignored in $currentStatus")
                }
            }
            2 -> { // SELECT ボタン
                if (currentStatus == RunStatus.PAUSED) {
                    Log.i("PebbleCommand", "FINISH command received via SELECT (Cmd 2)")
                    engine.finish()
                    sendCommandToService("FINISH")
                } else if (currentStatus == RunStatus.ACTIVE) {
                    Log.i("PebbleCommand", "Rotate Mid Data via SELECT (Cmd 2)")
                    engine.rotateMidData()
                }
            }
            0 -> { // SELECT ボタン (待機中): 設定モード
                Log.i("PebbleCommand", "Settings mode requested (Cmd 0)")
            }
            7 -> { // UP ボタン (状態5): ワークアウトの保存
                if (currentStatus == RunStatus.FINISHED) {
                    Log.i("PebbleCommand", "SAVE command received (Cmd 7)")
                    sendCommandToService("SAVE_TO_RESULT")
                }
            }
            8 -> { // DOWN ボタン (状態5): ワークアウトの破棄
                if (currentStatus == RunStatus.FINISHED) {
                    Log.i("PebbleCommand", "DISCARD command received (Cmd 8)")
                    sendCommandToService("RESET")
                }
            }
            9 -> { // SELECT ボタン (状態6): リザルト画面終了 -> IDLE
                if (currentStatus == RunStatus.RESULT) {
                    Log.i("PebbleCommand", "RESET FROM RESULT received (Cmd 9)")
                    sendCommandToService("RESET")
                }
            }
            6 -> { // DOWN ボタン: グラフ切り替え
                engine.rotateGraphType()
            }
            5 -> { // 同期リクエスト
                engine.triggerStatisticsUpdate()
            }
            50, 51, 52 -> {
                handleLongPress(cmd)
            }
        }
    }

    private fun handleLongPress(cmd: Int) {
        val settings = KmpDependencies.appSettings
        if (!settings.isLongPressEnabled) return

        val mode = when (cmd) {
            50 -> settings.upLongPressMode
            51 -> settings.selectLongPressMode
            52 -> settings.downLongPressMode
            else -> LongPressMode.MUSIC
        }

        when (mode) {
            LongPressMode.MUSIC -> {
                val (mediaCmd, label) = when (cmd) {
                    50 -> 3 to "PREV TRACK"  // Up Long -> Previous
                    51 -> 1 to "PLAY / PAUSE" // Select Long -> Play/Pause
                    52 -> 2 to "NEXT TRACK"  // Down Long -> Next
                    else -> -1 to ""
                }
                if (mediaCmd != -1) {
                    Log.i("PebbleCommand", "Long Press Media: $mediaCmd")
                    sendMediaKey(mediaCmd)
                    KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner(label)
                }
            }
            LongPressMode.ASSISTANT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                    Log.w("PebbleCommand", "Long Press Assistant blocked: overlay permission not granted")
                    KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner("ALLOW OVERLAY")
                    return
                }
                Log.i("PebbleCommand", "Long Press Assistant Triggered")
                KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner("ASSISTANT")
                try {
                    val pm = getSystemService(POWER_SERVICE) as PowerManager
                    @Suppress("DEPRECATION")
                    val wakeLock = pm.newWakeLock(
                        PowerManager.FULL_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                        "Iron:AssistantWakeup"
                    ).apply {
                        setReferenceCounted(false)
                    }
                    wakeLock.acquire(8000) // 8秒間画面点灯を維持（2回目以降のKeyguard遷移遅延にも対応）

                    val trampolineIntent = Intent(this, AssistantTrampolineActivity::class.java).apply {
                        putExtra(AssistantTrampolineActivity.EXTRA_TRIGGER_ASSIST, true)
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        )
                    }

                    val options = ActivityOptions.makeBasic()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        options.pendingIntentBackgroundActivityStartMode =
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }

                    try {
                        val pi = PendingIntent.getActivity(
                            this,
                            0,
                            trampolineIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        pi.send(this, 0, null, null, null, null, options.toBundle())
                        Log.i("PebbleCommand", "AssistantTrampolineActivity PendingIntent.send succeeded")
                    } catch (se: Exception) {
                        Log.w("PebbleCommand", "PendingIntent.send failed, fallback to direct startActivity", se)
                        startActivity(trampolineIntent, options.toBundle())
                    }
                } catch (e: Exception) {
                    Log.e("PebbleCommand", "Failed to launch assistant", e)
                }
            }
            LongPressMode.MAP -> {
                Log.i("PebbleCommand", "Long Press Map Triggered (cmd=$cmd)")
                KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner("OPEN MAP")
                KmpDependencies.trackerEngine.openMap()
            }
            LongPressMode.VOICE_MEMO -> {
                val status = KmpDependencies.trackerEngine.statistics.value.status
                val canRecordNote = status == RunStatus.ACTIVE ||
                    status == RunStatus.PAUSED ||
                    status == RunStatus.FINISHED ||
                    status == RunStatus.RESULT
                if (canRecordNote) {
                    Log.i("PebbleCommand", "Long Press Voice Memo Triggered (cmd=$cmd)")
                    KmpDependencies.trackerEngine.pebbleMessenger?.sendStartVoiceMemo()
                } else {
                    Log.i("PebbleCommand", "Long Press Voice Memo ignored (status=$status)")
                    KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner("START WORKOUT FIRST")
                }
            }
            LongPressMode.INTENT -> {
                if (settings.isAutomationEnabled) {
                    val isEnabled = when(cmd) {
                        50 -> settings.isCommand50Enabled
                        51 -> settings.isCommand51Enabled
                        52 -> settings.isCommand52Enabled
                        else -> false
                    }
                    
                    if (isEnabled) {
                        val action = when(cmd) {
                            50 -> "hag1987haaa.pebble.iron.ACTION_LONGPRESS_UP"
                            51 -> "hag1987haaa.pebble.iron.ACTION_LONGPRESS_SELECT"
                            52 -> "hag1987haaa.pebble.iron.ACTION_LONGPRESS_DOWN"
                            else -> ""
                        }
                        Log.i("PebbleCommand", "Automation: Broadcasting intent $action")
                        val intent = Intent(action).apply {
                            setPackage(null) 
                            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        }
                        sendBroadcast(intent)
                        KmpDependencies.trackerEngine.pebbleMessenger?.sendBanner("AUTOMATION")
                    }
                }
            }
            LongPressMode.NONE -> {
                Log.d("PebbleCommand", "Long Press ignored (Mode: NONE)")
            }
        }
    }

    private fun parsePebbleItemToString(item: PebbleDictionaryItem): String? {
        return when (item) {
            is PebbleDictionaryItem.Text -> item.value
            is PebbleDictionaryItem.Bytes -> try { String(item.value, Charsets.UTF_8) } catch (_: Exception) { null }
            else -> null
        }
    }

    private fun handleCoursesDataFromPebble(dataStr: String) {
        val settings = KmpDependencies.appSettings
        val currentCourses = settings.savedGpxCourses
        if (currentCourses.isEmpty()) return

        val updatedCourses = if (dataStr.contains("|")) {
            val items = dataStr.split("|").mapNotNull { entry ->
                val parts = entry.split(",")
                if (parts.size >= 2) {
                    val enabled = parts[0].trim() == "1"
                    val name = parts.subList(1, parts.size).joinToString(",").trim()
                    name to enabled
                } else null
            }.toMap()

            currentCourses.map { course ->
                items[course.name]?.let { course.copy(isEnabled = it) } ?: course
            }
        } else {
            val parts = dataStr.split(",")
            if (parts.size >= 2) {
                val enabled = parts[0].trim() == "1"
                val name = parts.subList(1, parts.size).joinToString(",").trim()
                currentCourses.map { course ->
                    if (course.name.equals(name, ignoreCase = true)) {
                        course.copy(isEnabled = enabled)
                    } else course
                }
            } else {
                currentCourses
            }
        }

        if (updatedCourses != currentCourses) {
            settings.savedGpxCourses = updatedCourses
            val activePlanned = updatedCourses.toActivePlannedPoints()
            val engine = KmpDependencies.trackerEngine
            engine.pebbleMessenger?.setPlannedCourse(activePlanned.ifEmpty { null })
            Log.i("PebbleCommand", "Updated courses from watch. Active planned points: ${activePlanned.size}")
        }
    }

    private fun parsePebbleItemToInt(item: PebbleDictionaryItem): Int? {
        return when (item) {
            is PebbleDictionaryItem.UInt32 -> item.value.toInt()
            is PebbleDictionaryItem.Int32 -> item.value
            is PebbleDictionaryItem.UInt16 -> item.value.toInt()
            is PebbleDictionaryItem.Int16 -> item.value.toInt()
            is PebbleDictionaryItem.UInt8 -> item.value.toInt()
            is PebbleDictionaryItem.Int8 -> item.value.toInt()
            is PebbleDictionaryItem.Text -> item.value.toIntOrNull()
            else -> null
        }
    }

    private fun sendCommandToService(action: String) {
        Log.i("PebbleCommand", "Sending action to service: $action")
        try {
            // スリープ中の端末復帰と TrackingService への確実なハンドオフを保証するため一時的に WakeLock を取得 (5秒)
            if (action == "PREPARE" || action == "START" || action == "RESUME") {
                val pm = getSystemService(POWER_SERVICE) as? PowerManager
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Iron:PebbleCommandWakeLock")?.acquire(5000L)
            }

            val intent = Intent(this, hag1987haaa.pebble.iron.service.TrackingService::class.java).apply {
                this.action = action
                // レスポンス改善：OS内のIntent配信優先度を「フォアグラウンド（最優先）」に設定
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            }
            // 終了・リセット・一時停止系のコマンドは、すでに動作中のサービスへの通知、あるいは終了のため、
            // フォアグラウンドサービス昇格ではなく startService で安全に送信する
            if (action == "STOP" || action == "RESET" || action == "SAVE" || action == "SAVE_TO_RESULT" || action == "PAUSE") {
                startService(intent)
            } else {
                startForegroundService(intent)
            }
        } catch (e: Exception) {
            Log.e("PebbleCommand", "Failed to start service for action $action", e)
        }
    }

    private fun sendMediaKey(cmd: Int) {
        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        
        // 音量操作 (コマンド 4, 5) の場合は adjustStreamVolume を使用
        if (cmd == 4) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            return
        } else if (cmd == 5) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            return
        }

        val keyCode = when (cmd) {
            1 -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            2 -> KeyEvent.KEYCODE_MEDIA_NEXT
            3 -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return
        }

        Log.d("PebbleCommand", "Dispatching Media Key: $keyCode")
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onAppOpened(watchappUUID: UUID, watch: WatchIdentifier) {
        Log.d("PebbleCommand", "App opened detected: $watch. Triggering forced full sync.")
        lastConnectedWatch = watch
        // ウォッチアプリが開かれたのを検知したら、強制的に現在の全ステータスを同期させる
        KmpDependencies.trackerEngine.triggerStatisticsUpdate()
    }

    override fun onAppClosed(watchappUUID: UUID, watch: WatchIdentifier) {
        Log.d("PebbleCommand", "App closed: $watch")
    }
}
