package hag1987haaa.pebble.iron.assistant

import hag1987haaa.pebble.iron.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.assistant.AssistantSpeechFormatter
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.tracker.RunState
import hag1987haaa.pebble.iron.service.TrackingService

object AssistantActionHandler {
    private const val TAG = "AssistantActionHandler"

    /**
     * Google アシスタント / Gemini / Deep Link からの Intent を処理する
     * @return 処理対象の Intent だった場合は true
     */
    fun handleIntent(context: Context, intent: Intent?): Boolean {
        if (intent == null) return false

        val data: Uri? = intent.data
        val actionExtra = intent.getStringExtra("assistant_action")
        val isIronScheme = data?.scheme == "iron" && data.host == "assistant"
        val isAssistantIntent = actionExtra != null || isIronScheme

        if (!isAssistantIntent) {
            return false
        }

        Log.d(TAG, "Handling Assistant Intent: uri=$data, actionExtra=$actionExtra")

        // 安全装置（プライバシー保護）：設定が OFF の場合は操作・データ提供を行わない
        if (!AppFunctionManager.isAssistantAllowed()) {
            Log.w(TAG, "Voice Assistant Integration is DISABLED in settings. Ignoring request.")
            Toast.makeText(
                context,
                context.getString(R.string.assistant_disabled_toast),
                Toast.LENGTH_LONG
            ).show()
            return true
        }

        // 1. アクション（START, PAUSE, RESUME, STOP, QUERY）の判定
        val targetAction = when {
            actionExtra != null -> actionExtra.uppercase()
            data != null -> {
                when (data.path?.removePrefix("/")) {
                    "start" -> "START"
                    "pause" -> "PAUSE"
                    "resume" -> "RESUME"
                    "stop" -> "STOP"
                    "query", "observe" -> "QUERY"
                    else -> null
                }
            }
            else -> null
        } ?: return false

        // 2. メトリクス照会（QUERY）の場合
        if (targetAction == "QUERY") {
            val metric = intent.getStringExtra("metric") ?: data?.getQueryParameter("metric")
            val stats = RunState.currentStats.value
            val response = AssistantSpeechFormatter.formatResponse(metric, stats, KmpDependencies.appSettings)
            Toast.makeText(context, "${response.title}: ${response.text}", Toast.LENGTH_LONG).show()
            return true
        }

        // 3. 運動種別（exercise_name）の抽出と設定（新規開始時のみ反映）
        val exerciseRaw = intent.getStringExtra("exercise_name")
            ?: data?.getQueryParameter("exercise_name")

        if (targetAction == "START" && !exerciseRaw.isNullOrBlank()) {
            val resolvedType = parseActivityType(exerciseRaw)
            Log.d(TAG, "Resolved exercise '$exerciseRaw' -> $resolvedType")
            KmpDependencies.trackerEngine.setActivityType(resolvedType)
        }

        // 4. TrackingService へコマンド送信
        dispatchCommand(context, targetAction)

        // 5. ユーザーへのフィードバック
        val message = when (targetAction) {
            "START" -> context.getString(R.string.assistant_workout_starting)
            "PAUSE" -> context.getString(R.string.assistant_workout_paused)
            "RESUME" -> context.getString(R.string.assistant_workout_resuming)
            "STOP" -> context.getString(R.string.assistant_workout_stopped)
            else -> null
        }
        if (message != null) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }

        return true
    }

    internal fun parseActivityType(rawName: String): ActivityType {
        return WorkoutTypeRegistry.findByAssistantKeyword(rawName)?.baseActivityType ?: ActivityType.RUNNING
    }

    internal fun dispatchCommand(context: Context, action: String) {
        val serviceAction = when (action) {
            "START" -> "START"
            "PAUSE" -> "PAUSE"
            "RESUME" -> "RESUME"
            "STOP" -> "SAVE_TO_RESULT"
            else -> action
        }

        Log.d(TAG, "Dispatching command to TrackingService: $serviceAction")
        try {
            val serviceIntent = Intent(context, TrackingService::class.java).apply {
                this.action = serviceAction
            }
            if (serviceAction == "START") {
                context.startForegroundService(serviceIntent)
            } else {
                // PAUSE, RESUME, STOP, SAVE_TO_RESULT 等は既存サービスへの指示のため通常の startService で安全に送信
                context.startService(serviceIntent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send command to TrackingService", e)
        }
    }
}
