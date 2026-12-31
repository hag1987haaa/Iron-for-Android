package hag1987haaa.pebble.iron

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import hag1987haaa.pebble.iron.importer.FitImportManager
import androidx.core.content.IntentCompat
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import hag1987haaa.pebble.iron.domain.settings.ThemeMode
import hag1987haaa.pebble.iron.theme.IronTheme
import hag1987haaa.pebble.iron.theme.isDark
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import hag1987haaa.pebble.iron.assistant.AssistantActionHandler
import hag1987haaa.pebble.iron.domain.backup.IronBackupCodec
import hag1987haaa.pebble.iron.domain.backup.applySettingsBackup
import hag1987haaa.pebble.iron.health.HealthSyncResult
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.tracker.RunState
import hag1987haaa.pebble.iron.presentation.AndroidPebblePermissionDialogProvider
import hag1987haaa.pebble.iron.presentation.AppActions
import hag1987haaa.pebble.iron.presentation.LocalPebblePermissionDialog
import hag1987haaa.pebble.iron.presentation.PebblePermissionDialogProvider
import hag1987haaa.pebble.iron.service.TrackingService
import hag1987haaa.pebble.iron.util.AutoExporter
import hag1987haaa.pebble.iron.util.GpxExporter
import hag1987haaa.pebble.iron.util.HealthUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import org.jetbrains.compose.resources.stringResource
import java.io.BufferedInputStream
import java.io.File
import java.io.PushbackInputStream
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController

class MainActivity : ComponentActivity() {

    private data class TransferProgressState(
        val title: String,
        val message: String,
        val current: Int = 0,
        val total: Int = 0,
    )

    private var transferProgress by mutableStateOf<TransferProgressState?>(null)
    private var showLocationDisclosure by mutableStateOf(false)
    private val _isOverlayPermissionGranted = kotlinx.coroutines.flow.MutableStateFlow(true)
    private var showSensorDisclosure by mutableStateOf(false)
    private var showBackgroundLocationRationale by mutableStateOf(false)
    private var showBatteryOptimizationDialog by mutableStateOf(false)
    private var sensorPermissionCallback: ((Boolean) -> Unit)? = null

    // 権限リクエストの無限ループを防止するためのフラグ
    private var isRequestingPermissions = false
    private var lastRequestedPermissions: Set<String> = emptySet()

    private val requestPermissionLauncher = registerForActivityResult<Array<String>, Map<String, Boolean>>(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // スタックオーバーフローを物理的に回避するため、すべての後続処理をメインループの次に回す。
        // これにより、OSから同期的にコールバックが返された場合でも、呼び出しスタックが積み重ならない。
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            isRequestingPermissions = false
            Log.d("MainActivity", "Permission results (async): $results")
            
            // センサー権限リクエストの結果を判定
            val sensorPermissions = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) sensorPermissions.add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) sensorPermissions.add(Manifest.permission.BODY_SENSORS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) sensorPermissions.add(Manifest.permission.BODY_SENSORS_BACKGROUND)
            
            val anySensorRequested = sensorPermissions.any { results.containsKey(it) }
            if (anySensorRequested) {
                val bodySensorsGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS) == PackageManager.PERMISSION_GRANTED || (results[Manifest.permission.BODY_SENSORS] == true)
                val activityGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED || (results[Manifest.permission.ACTIVITY_RECOGNITION] == true)
                } else true
                
                val isSuccess = bodySensorsGranted || activityGranted
                sensorPermissionCallback?.invoke(isSuccess)
                sensorPermissionCallback = null
            }

            // 成功した場合のみ自動で次へ進む。
            // 拒否された場合はループを止める（ユーザーの操作を待つ）。
            if (results.isNotEmpty() && results.values.all { it }) {
                startPermissionChain()
            } else {
                Log.w("MainActivity", "Permissions denied or empty results. Chain stopped.")
                // ただし位置情報が許可されているならバックグラウンドのステップへは進めて良い
                val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true || 
                                     ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (locationGranted) {
                    checkBackgroundLocationStep()
                }
            }
        }
    }

    private val healthPermissionLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        Log.d("MainActivity", "Health Connect granted: $granted")
    }

    private var onGpxFileLoadedCallback: ((String) -> Unit)? = null

    private val gpxFileLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            lifecycleScope.launch {
                try {
                    val content = contentResolver.openInputStream(it)?.bufferedReader()?.use { br -> br.readText() }
                    if (content != null) {
                        onGpxFileLoadedCallback?.invoke(content)
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Failed to read GPX file: ${e.message}")
                    Toast.makeText(this@MainActivity, "Failed to load GPX", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val fitImportLauncher = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            lifecycleScope.launch { FitImportManager.importUris(this@MainActivity, uris) }
        }
    }

    /** FIT files shared to Iron ("Share" / "Open with") from another app, e.g. Bryton Active. */
    private fun handleFitImportIntent(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            )
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(
                intent, Intent.EXTRA_STREAM, Uri::class.java
            ).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" })
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        // Consume the intent so a configuration change does not import the file again.
        intent.action = null
        lifecycleScope.launch { FitImportManager.importUris(this@MainActivity, uris) }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private val importLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            lifecycleScope.launch {
                val title = getString(R.string.progress_import_backup_title)
                transferProgress = TransferProgressState(
                    title = title,
                    message = getString(R.string.progress_import_reading_message),
                )
                try {
                    val outcome = withContext(Dispatchers.IO) {
                        val bundle = contentResolver.openInputStream(it)?.use { rawIn ->
                            val pushback = PushbackInputStream(BufferedInputStream(rawIn), 8)
                            // UTF-8 BOM (EF BB BF) をスキップ
                            val bom = ByteArray(3)
                            val readBom = pushback.read(bom)
                            if (readBom == 3 &&
                                (bom[0].toInt() and 0xFF) == 0xEF &&
                                (bom[1].toInt() and 0xFF) == 0xBB &&
                                (bom[2].toInt() and 0xFF) == 0xBF
                            ) {
                                // BOM consumed
                            } else if (readBom > 0) {
                                pushback.unread(bom, 0, readBom)
                            }
                            var firstByte: Int
                            do {
                                firstByte = pushback.read()
                            } while (firstByte != -1 && firstByte.toChar().isWhitespace())
                            if (firstByte == -1) {
                                throw IllegalArgumentException("Empty backup file")
                            }
                            pushback.unread(firstByte)
                            when (firstByte.toChar()) {
                                '[' -> {
                                    val legacyRuns = IronBackupCodec.json.decodeFromStream<List<RunActivity>>(pushback)
                                    hag1987haaa.pebble.iron.domain.backup.IronBackupBundle(
                                        backupVersion = 1,
                                        runs = legacyRuns,
                                        settings = null,
                                    )
                                }
                                '{' -> {
                                    IronBackupCodec.json.decodeFromStream<hag1987haaa.pebble.iron.domain.backup.IronBackupBundle>(pushback)
                                }
                                else -> throw IllegalArgumentException("Unsupported backup JSON format")
                            }
                        } ?: return@withContext null

                        val savingMsg = getString(R.string.progress_import_saving_message)
                        val result = KmpDependencies.runRepository.importRuns(bundle.runs) { processed, total ->
                            runOnUiThread {
                                transferProgress = TransferProgressState(
                                    title = title,
                                    message = savingMsg,
                                    current = processed,
                                    total = total,
                                )
                            }
                        }
                        val backupSettings = bundle.settings
                        val restoredSettings = backupSettings != null
                        if (backupSettings != null) {
                            KmpDependencies.appSettings.applySettingsBackup(backupSettings)
                            try {
                                KmpDependencies.trackerEngine.syncActivitiesToWatch()
                                KmpDependencies.trackerEngine.triggerStatisticsUpdate()
                            } catch (_: Exception) {}
                        }
                        Triple(restoredSettings, result.importedCount, result.skippedCount)
                    }
                    if (outcome != null) {
                        val (restoredSettings, importedCount, skippedCount) = outcome
                        val message = when {
                            restoredSettings && skippedCount > 0 ->
                                getString(R.string.imported_success_with_settings_skipped, importedCount, skippedCount)
                            restoredSettings ->
                                getString(R.string.imported_success_with_settings, importedCount)
                            skippedCount > 0 ->
                                getString(R.string.imported_success_skipped, importedCount, skippedCount)
                            else ->
                                getString(R.string.imported_success, importedCount)
                        }
                        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Import failed", e)
                    Toast.makeText(this@MainActivity, getString(R.string.import_failed), Toast.LENGTH_SHORT).show()
                } finally {
                    transferProgress = null
                }
            }
        }
    }

    private val tcxFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            KmpDependencies.appSettings.autoExportTcxUri = it.toString()
            KmpDependencies.appSettings.save()
        }
    }

    private val gpxFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            KmpDependencies.appSettings.autoExportGpxUri = it.toString()
            KmpDependencies.appSettings.save()
        }
    }

    private val fitFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            contentResolver.takePersistableUriPermission(
                it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            KmpDependencies.appSettings.autoExportFitUri = it.toString()
            KmpDependencies.appSettings.save()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        AndroidDependencies.initialize(this)

        val actions = object : AppActions {
            override fun setActivityType(type: ActivityType) {
                KmpDependencies.trackerEngine.setActivityType(type)
            }

            private fun sendCommand(action: String) {
                Log.d("MainActivity", "Sending command: $action")
                try {
                    val intent = Intent(this@MainActivity, TrackingService::class.java).apply { 
                        this.action = action 
                    }
                    if (action == "STOP" || action == "RESET" || action == "SAVE" || action == "SAVE_TO_RESULT") {
                        startService(intent)
                    } else {
                        startForegroundService(intent)
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Failed to send command: ${e.message}")
                }
            }

            override fun prepareTracking() = sendCommand("PREPARE")
            override fun startTracking() = sendCommand("START")
            override fun pauseTracking() = sendCommand("PAUSE")
            override fun resumeTracking() = sendCommand("RESUME")
            override fun finishTracking() = sendCommand("FINISH")
            
            override fun saveTracking() {
                sendCommand("SAVE_TO_RESULT")
                // TrackingService 側での DB 保存＆HC 同期完了（ステータスが RESULT または IDLE に遷移）を待ってから、
                // 万が一バックグラウンド制限等で HC 未同期だった場合のみ UI 層からフォールバック同期を実行する（二重書き込み競合の防止）
                lifecycleScope.launch {
                    try {
                        var waitedMs = 0L
                        while (RunState.status.value != hag1987haaa.pebble.iron.domain.tracker.RunStatus.RESULT &&
                            RunState.status.value != hag1987haaa.pebble.iron.domain.tracker.RunStatus.IDLE &&
                            waitedMs < 5000L
                        ) {
                            kotlinx.coroutines.delay(150)
                            waitedMs += 150
                        }
                        val latestRuns = KmpDependencies.runRepository.getAllRunsWithDetails()
                        val lastRun = latestRuns.firstOrNull()
                        if (lastRun != null && lastRun.healthConnectId == null) {
                            Log.i("MainActivity", "Fallback auto-syncing workout ${lastRun.id} to Health Connect from UI layer...")
                            syncWithHealthConnect(lastRun) { success, _ ->
                                Log.i("MainActivity", "Fallback auto-sync result for run ${lastRun.id}: $success")
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("MainActivity", "Auto-sync on saveTracking failed", e)
                    }
                }
            }

            override fun discardTracking() = sendCommand("STOP")
            override fun resetTracking() = sendCommand("RESET")

            override fun hasIntervalsIcuApiKey(): Boolean =
                AndroidDependencies.intervalsIcuSyncManager.hasApiKey()

            override fun saveIntervalsIcuApiKey(apiKey: String) {
                AndroidDependencies.intervalsIcuSyncManager.saveApiKey(apiKey)
            }

            override fun clearIntervalsIcuApiKey() {
                AndroidDependencies.intervalsIcuSyncManager.clearApiKey()
            }

            override fun testIntervalsIcuConnection(
                overrideApiKey: String?,
                onComplete: (Boolean, String) -> Unit,
            ) {
                lifecycleScope.launch {
                    when (val res = AndroidDependencies.intervalsIcuSyncManager.testConnection(overrideApiKey)) {
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Success -> {
                            val info = res.data
                            val label = listOfNotNull(info.name?.takeIf { it.isNotBlank() }, "ID: ${info.id}").joinToString(" · ")
                            onComplete(true, "Connected ($label)")
                        }
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Failure -> {
                            onComplete(false, res.message)
                        }
                    }
                }
            }

            override fun syncWithIntervalsIcu(runId: Long, onComplete: (Boolean, String?) -> Unit) {
                lifecycleScope.launch {
                    when (val res = AndroidDependencies.intervalsIcuSyncManager.syncOrUpdateRunNow(runId)) {
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Success -> {
                            onComplete(true, res.data)
                        }
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Failure -> {
                            onComplete(false, res.message)
                        }
                    }
                }
            }

            override fun updateIntervalsIcuMetadata(runId: Long, onComplete: (Boolean, String?) -> Unit) {
                lifecycleScope.launch {
                    when (val res = AndroidDependencies.intervalsIcuSyncManager.updateRunMetadataNow(runId)) {
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Success -> {
                            onComplete(true, "Updated title & notes on Intervals.icu")
                        }
                        is hag1987haaa.pebble.iron.data.remote.IntervalsResult.Failure -> {
                            onComplete(false, res.message)
                        }
                    }
                }
            }

            override fun flushIntervalsIcuPending(onComplete: (Int, Int) -> Unit) {
                lifecycleScope.launch {
                    val outcome = AndroidDependencies.intervalsIcuSyncManager.flushPendingUploads()
                    onComplete(outcome.syncedCount, outcome.failedCount)
                }
            }

            override fun syncWithHealthConnect(run: RunActivity, onComplete: (Boolean, String?) -> Unit) {
                lifecycleScope.launch {
                    try {
                        val manager = AndroidDependencies.healthConnectManager
                        val sdkStatus = HealthConnectClient.getSdkStatus(this@MainActivity)
                        if (sdkStatus != HealthConnectClient.SDK_AVAILABLE) {
                            val msg = "Health Connect is not available on this device ($sdkStatus)"
                            Log.w("MainActivity", msg)
                            onComplete(false, msg)
                            return@launch
                        }

                        run.healthConnectId?.let {
                            try {
                                manager.deleteRunActivity(run)
                                Log.d("MainActivity", "Old HC record deleted for run: ${run.id}")
                            } catch (_: Exception) {}
                        }

                        when (val result = manager.writeRunActivityResult(run)) {
                            is HealthSyncResult.Success -> {
                                val runId = run.id
                                if (runId != 0L) {
                                    KmpDependencies.runRepository.updateHealthConnectId(runId, result.recordId)
                                }
                                onComplete(true, null)
                            }
                            is HealthSyncResult.PermissionDenied -> {
                                val msg = "Permission not granted: Exercise Session required"
                                Log.w("MainActivity", msg)
                                onComplete(false, msg)
                            }
                            is HealthSyncResult.Error -> {
                                Log.e("MainActivity", "HC write failed: ${result.message}", result.throwable)
                                onComplete(false, result.message)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("MainActivity", "Manual HC sync failed", e)
                        onComplete(false, e.localizedMessage ?: "Unknown error")
                    }
                }
            }

            override fun deleteRunRecord(id: Long) {
                lifecycleScope.launch {
                    val run = KmpDependencies.runRepository.getRunDetails(id)
                    if (run != null) {
                        try {
                            AndroidDependencies.healthConnectManager.deleteRunActivity(run)
                        } catch (_: Exception) {}
                    }
                    KmpDependencies.runRepository.deleteRun(id)
                }
            }

            override fun requestHealthPermissions() {
                val manager = AndroidDependencies.healthConnectManager
                val sdkStatus = HealthConnectClient.getSdkStatus(this@MainActivity)
                
                when (sdkStatus) {
                    HealthConnectClient.SDK_AVAILABLE -> {
                        lifecycleScope.launch {
                            // セッション権限が付与済みであれば、すでに連携済みと判断してOSのHealth Connect設定画面へ遷移
                            // （歩数などを意図的にオフにしているユーザーに対しても毎回再リクエストダイアログが出るのを防ぐ）
                            if (manager.hasSessionPermission()) {
                                openHealthConnectSettings()
                            } else {
                                try {
                                    healthPermissionLauncher.launch(manager.permissions)
                                } catch (_: Exception) {
                                    openHealthConnectSettings()
                                }
                            }
                        }
                    }
                    HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                        val providerPackageName = "com.google.android.apps.healthdata"
                        val uriString = "market://details?id=$providerPackageName&url=healthconnect%3A%2F%2Fonboarding"
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW).apply {
                                setPackage("com.android.vending")
                                data = uriString.toUri()
                                putExtra("overlay", true)
                                putExtra("callerId", packageName)
                            })
                        } catch (_: Exception) {
                            startActivity(Intent(Intent.ACTION_VIEW, uriString.toUri()))
                        }
                    }
                    else -> {
                        Log.w("MainActivity", "Health Connect SDK not available")
                    }
                }
            }

            private fun openHealthConnectSettings() {
                try {
                    val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
                    startActivity(intent)
                } catch (e: Exception) {
                    Log.e("MainActivity", "Failed to open Health Connect settings: ${e.message}")
                }
            }

            override fun shareRunData(run: RunActivity, format: String) {
                lifecycleScope.launch {
                    val extension = when (format) {
                        "tcx" -> "tcx"
                        "fit" -> "fit"
                        else -> "gpx"
                    }
                    transferProgress = TransferProgressState(
                        title = getString(R.string.progress_export_file_title),
                        message = getString(R.string.progress_export_file_message, extension.uppercase()),
                    )
                    try {
                        val cacheFile = withContext(Dispatchers.IO) {
                            val localTime = run.startTime.toLocalDateTime(TimeZone.currentSystemDefault())
                            val dateStr = "${localTime.year}${localTime.monthNumber.toString().padStart(2, '0')}${localTime.dayOfMonth.toString().padStart(2, '0')}"
                            val timeStr = "${localTime.hour.toString().padStart(2, '0')}${localTime.minute.toString().padStart(2, '0')}${localTime.second.toString().padStart(2, '0')}"
                            val rawName = run.name ?: run.type.name
                            val fileName = "${rawName.replace(" ", "_")}_${dateStr}_${timeStr}.$extension"

                            val file = File(cacheDir, fileName)
                            when (format) {
                                "fit" -> file.writeBytes(hag1987haaa.pebble.iron.util.FitExporter.export(run))
                                "tcx" -> file.writeText(hag1987haaa.pebble.iron.util.TcxExporter.export(run))
                                else -> file.writeText(hag1987haaa.pebble.iron.util.GpxExporter.export(run))
                            }
                            file
                        }

                        val uri = FileProvider.getUriForFile(
                            this@MainActivity,
                            "${applicationContext.packageName}.fileprovider",
                            cacheFile
                        )
                        
                        val mimeType = when (format) {
                            "tcx" -> "application/vnd.garmin.tcx+xml"
                            "fit" -> "application/octet-stream"
                            else -> "application/gpx+xml"
                        }
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = mimeType
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(intent, getString(R.string.share_gpx_chooser_title)))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, getString(R.string.file_export_failed), Toast.LENGTH_SHORT).show()
                    } finally {
                        transferProgress = null
                    }
                }
            }

            override fun exportData() {
                lifecycleScope.launch {
                    val title = getString(R.string.progress_export_backup_title)
                    val msg = getString(R.string.progress_export_backup_message)
                    transferProgress = TransferProgressState(title = title, message = msg)
                    try {
                        val cacheFile = withContext(Dispatchers.IO) {
                            val fileName = "iron_backup_${System.currentTimeMillis()}.json"
                            val file = File(cacheDir, fileName)
                            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                                IronBackupCodec.encodeStreaming(
                                    settings = KmpDependencies.appSettings,
                                    forEachRun = { emit ->
                                        KmpDependencies.runRepository.forEachRunWithDetails(
                                            onProgress = { processed, total ->
                                                runOnUiThread {
                                                    transferProgress = TransferProgressState(
                                                        title = title,
                                                        message = msg,
                                                        current = processed,
                                                        total = total,
                                                    )
                                                }
                                            },
                                            action = { run -> emit(run) },
                                        )
                                    },
                                    appendChunk = { chunk ->
                                        writer.write(chunk)
                                    },
                                )
                            }
                            file
                        }

                        val uri = FileProvider.getUriForFile(
                            this@MainActivity,
                            "${applicationContext.packageName}.fileprovider",
                            cacheFile
                        )
                        
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(intent, getString(R.string.history_export_chooser_title)))
                    } catch (e: Exception) {
                        Log.e("MainActivity", "Export failed", e)
                        Toast.makeText(this@MainActivity, getString(R.string.file_export_failed), Toast.LENGTH_SHORT).show()
                    } finally {
                        transferProgress = null
                    }
                }
            }

            override fun importData() {
                importLauncher.launch("*/*")
            }

            override val isOverlayPermissionGranted: kotlinx.coroutines.flow.StateFlow<Boolean> = _isOverlayPermissionGranted

            override fun importFitFiles() {
                fitImportLauncher.launch("*/*")
            }

            override fun requestOverlayPermission() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }

            override fun selectAutoExportFolder(format: String) {
                when (format) {
                    "tcx" -> tcxFolderLauncher.launch(null)
                    "gpx" -> gpxFolderLauncher.launch(null)
                    "fit" -> fitFolderLauncher.launch(null)
                }
            }

            override fun openAutoExportFolder(format: String) {
                val uriString = when (format) {
                    "tcx" -> KmpDependencies.appSettings.autoExportTcxUri
                    "fit" -> KmpDependencies.appSettings.autoExportFitUri
                    else -> KmpDependencies.appSettings.autoExportGpxUri
                }
                uriString?.let {
                    try {
                        val uri = Uri.parse(it)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            // SAFの標準的なディレクトリ表示用MIMEタイプを使用
                            setDataAndType(uri, "vnd.android.document/directory")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        
                        // ユーザーにアプリを選択させるダイアログを表示
                        val chooser = Intent.createChooser(intent, "Open Folder")
                        startActivity(chooser)
                    } catch (e: Exception) {
                        Log.e("MainActivity", "Failed to open folder", e)
                        // 万が一失敗した場合のフォールバック
                        try {
                            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                                data = Uri.parse(it)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(fallbackIntent, "Open Folder"))
                        } catch (e2: Exception) {
                            Toast.makeText(this@MainActivity, "Could not open folder", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            override fun triggerAutoExport(run: RunActivity) {
                lifecycleScope.launch {
                    AutoExporter.execute(applicationContext, run)
                }
            }

            override fun requestSensorPermissions(onResult: (Boolean) -> Unit) {
                val sensorPermissions = mutableListOf<String>()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) sensorPermissions.add(Manifest.permission.ACTIVITY_RECOGNITION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) sensorPermissions.add(Manifest.permission.BODY_SENSORS)

                val missing = sensorPermissions.filter {
                    ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                }

                if (missing.isEmpty()) {
                    onResult(true)
                } else {
                    sensorPermissionCallback = onResult
                    showSensorDisclosure = true
                }
            }

            override fun copyToClipboard(text: String, label: String) {
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                val clip = android.content.ClipData.newPlainText(label, text)
                clipboard?.setPrimaryClip(clip)
                Toast.makeText(this@MainActivity, "Copied: $text", Toast.LENGTH_SHORT).show()
            }

            override fun pickGpxFile(onGpxLoaded: (content: String) -> Unit) {
                onGpxFileLoadedCallback = onGpxLoaded
                gpxFileLauncher.launch("*/*")
            }

            override fun openLocationInMaps(latitude: Double, longitude: Double, label: String) {
                try {
                    val encodedLabel = android.net.Uri.encode(label.ifBlank { "Note" })
                    val geoUri = android.net.Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude($encodedLabel)")
                    val mapIntent = Intent(Intent.ACTION_VIEW, geoUri)
                    try {
                        startActivity(mapIntent)
                    } catch (_: android.content.ActivityNotFoundException) {
                        val webUri = android.net.Uri.parse("https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=17/$latitude/$longitude")
                        startActivity(Intent(Intent.ACTION_VIEW, webUri))
                    }
                } catch (e: Exception) {
                    Log.e("MainActivity", "Failed to open location in maps", e)
                }
            }
        }

        setContent {
            val themeMode by KmpDependencies.appSettings.themeModeFlow.collectAsState()
            val isDark = themeMode.isDark(isSystemInDarkTheme())
            val view = LocalView.current
            SideEffect {
                // Edge-to-edge (targetSdk 36): keep status / navigation bar icons readable and stop a
                // white window flashing behind dark screens.
                val insets = WindowCompat.getInsetsController(window, view)
                insets.isAppearanceLightStatusBars = !isDark
                insets.isAppearanceLightNavigationBars = !isDark
                val windowBg = when {
                    themeMode == ThemeMode.AMOLED -> android.graphics.Color.BLACK
                    isDark -> 0xFF141218.toInt()
                    else -> android.graphics.Color.WHITE
                }
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(windowBg))
            }
            IronTheme(themeMode) {
                CompositionLocalProvider(
                    LocalPebblePermissionDialog provides (AndroidPebblePermissionDialogProvider() as PebblePermissionDialogProvider)
                ) {
                    App(actions)

                    if (showLocationDisclosure) {
                        AlertDialog(
                            onDismissRequest = { },
                            title = { Text(stringResource(Res.string.location_disclosure_title)) },
                            text = { Text(stringResource(Res.string.location_disclosure_text)) },
                            confirmButton = {
                                Button(onClick = {
                                    showLocationDisclosure = false
                                    val missing = getRequiredPermissions().filter {
                                        ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                                    }
                                    if (missing.isNotEmpty()) {
                                        isRequestingPermissions = true
                                        lastRequestedPermissions = missing.toSet()
                                        requestPermissionLauncher.launch(missing.toTypedArray())
                                    } else {
                                        startPermissionChain()
                                    }
                                }) {
                                    Text(stringResource(Res.string.ok_button))
                                }
                            }
                        )
                    }

                    if (showBackgroundLocationRationale) {
                        AlertDialog(
                            onDismissRequest = { 
                                showBackgroundLocationRationale = false
                                checkBatteryOptimizationStep()
                            },
                            title = { Text(stringResource(Res.string.location_background_rationale_title)) },
                            text = { Text(stringResource(Res.string.location_background_rationale_text)) },
                            confirmButton = {
                                Button(onClick = {
                                    showBackgroundLocationRationale = false
                                    openAppDetailSettings()
                                    // 設定画面から戻った時にチェックされるようにする（onResume等でのチェックは別途検討）
                                }) {
                                    Text(stringResource(Res.string.location_background_button))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { 
                                    showBackgroundLocationRationale = false
                                    checkBatteryOptimizationStep() 
                                }) {
                                    Text(stringResource(Res.string.history_delete_cancel))
                                }
                            }
                        )
                    }

                    if (showSensorDisclosure) {
                        AlertDialog(
                            onDismissRequest = { 
                                showSensorDisclosure = false
                                sensorPermissionCallback?.invoke(false)
                                sensorPermissionCallback = null
                            },
                            title = { Text(stringResource(Res.string.sensor_disclosure_title)) },
                            text = { Text(stringResource(Res.string.sensor_disclosure_text)) },
                            confirmButton = {
                                Button(onClick = {
                                    showSensorDisclosure = false
                                    val sensorPermissions = mutableListOf<String>()
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) sensorPermissions.add(Manifest.permission.ACTIVITY_RECOGNITION)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) sensorPermissions.add(Manifest.permission.BODY_SENSORS)
                                
                                    val missing = sensorPermissions.filter {
                                        ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                                    }
                                
                                    if (missing.isNotEmpty()) {
                                        isRequestingPermissions = true
                                        lastRequestedPermissions = missing.toSet()
                                        requestPermissionLauncher.launch(missing.toTypedArray())
                                    } else {
                                        sensorPermissionCallback?.invoke(true)
                                        sensorPermissionCallback = null
                                    }
                                }) {
                                    Text(stringResource(Res.string.ok_button))
                                }
                            }
                        )
                    }

                    if (showBatteryOptimizationDialog) {
                        AlertDialog(
                            onDismissRequest = { 
                                showBatteryOptimizationDialog = false
                            },
                            title = { Text(stringResource(Res.string.battery_optimization_title)) },
                            text = { Text(stringResource(Res.string.battery_optimization_text)) },
                            confirmButton = {
                                Button(onClick = {
                                    showBatteryOptimizationDialog = false
                                    openBatteryOptimizationSettings()
                                }) {
                                    Text(stringResource(Res.string.battery_optimization_button))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { 
                                    showBatteryOptimizationDialog = false
                                }) {
                                    Text(stringResource(Res.string.history_delete_cancel))
                                }
                            }
                        )
                    }

                    transferProgress?.let { progress ->
                        AlertDialog(
                            onDismissRequest = {},
                            title = { Text(progress.title) },
                            text = {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = progress.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    if (progress.total > 0) {
                                        LinearProgressIndicator(
                                            progress = { (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "${progress.current} / ${progress.total}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            },
                            confirmButton = {},
                        )
                    }
                }
            }
        }
        
        // アプリ起動時の初期権限チェック（シーケンス開始）
        startPermissionChain()

        // アシスタント / App Actions からの起動 Intent の処理
        AssistantActionHandler.handleIntent(this, intent)
        if (savedInstanceState == null) handleFitImportIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 既存インスタンス再利用時のアシスタント Intent 処理
        AssistantActionHandler.handleIntent(this, intent)
        handleFitImportIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        _isOverlayPermissionGranted.value =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        // 設定画面から戻ってきた時などに、権限チェックを再開する
        // ただし、既にダイアログが表示されている場合は二重に実行しない
        if (!showLocationDisclosure && !showBackgroundLocationRationale && !showBatteryOptimizationDialog) {
            startPermissionChain()
        }
    }

    private fun getRequiredPermissions(): List<String> {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissions.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        // 身体センサーもワークアウト開始時の安定性のために初期権限に含める（これはランタイム権限）
        permissions.add(Manifest.permission.BODY_SENSORS)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        
        // 注: FOREGROUND_SERVICE_HEALTH 等はマニフェスト宣言のみでOK（ランタイム権限ではない）なため、
        // ここでのリスト追加からは除外します
        
        return permissions
    }

    private fun startPermissionChain() {
        if (isRequestingPermissions) {
            Log.d("MainActivity", "Permission request already in progress, skipping startPermissionChain")
            return
        }

        val allRequired = getRequiredPermissions()
        val missingPermissions = allRequired.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toSet()

        if (missingPermissions.isNotEmpty()) {
            // 同じ権限セットを連続して要求しようとしている場合は、無限ループ防止のため停止
            if (missingPermissions == lastRequestedPermissions) {
                Log.w("MainActivity", "Detected repeated request for the same permissions: $missingPermissions. Breaking loop.")
                return
            }

            // 位置情報が未許可の場合（最優先）
            if (missingPermissions.contains(Manifest.permission.ACCESS_FINE_LOCATION)) {
                if (!showLocationDisclosure) {
                    showLocationDisclosure = true
                }
                return
            }
            
            // その他の必須権限（BT, 通知等）
            Log.d("MainActivity", "Launching permission request for: $missingPermissions")
            isRequestingPermissions = true
            lastRequestedPermissions = missingPermissions
            requestPermissionLauncher.launch(missingPermissions.toTypedArray())
        } else {
            // 前景権限が全て揃ったら次へ
            lastRequestedPermissions = emptySet()
            checkBackgroundLocationStep()
        }
    }

    private fun checkBackgroundLocationStep() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                showBackgroundLocationRationale = true
            } else {
                showBackgroundLocationRationale = false
                checkBatteryOptimizationStep()
            }
        } else {
            checkBatteryOptimizationStep()
        }
    }

    private fun openAppDetailSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        startActivity(intent)
    }

    private fun checkBatteryOptimizationStep() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager != null && !powerManager.isIgnoringBatteryOptimizations(packageName)) {
            showBatteryOptimizationDialog = true
        } else {
            showBatteryOptimizationDialog = false
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings() {
        // 1. まずは自アプリを直接指定して除外を求めるダイアログを試みる
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        
        try {
            Log.d("MainActivity", "Attempting to open direct battery optimization request")
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("MainActivity", "Direct battery settings failed: ${e.message}")
            // 2. 失敗した場合は、ユーザーに手動でアプリを探してもらう設定一覧画面を開く
            try {
                val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                startActivity(fallbackIntent)
            } catch (e2: Exception) {
                Log.e("MainActivity", "Total failure to open battery settings: ${e2.message}")
            }
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    val actions = object : AppActions {
        override fun setActivityType(type: ActivityType) {}
        override fun prepareTracking() {}
        override fun startTracking() {}
        override fun pauseTracking() {}
        override fun resumeTracking() {}
        override fun finishTracking() {}
        override fun saveTracking() {}
        override fun discardTracking() {}
        override fun resetTracking() {}
        override fun syncWithHealthConnect(run: RunActivity, onComplete: (Boolean, String?) -> Unit) {}
        override fun deleteRunRecord(id: Long) {}
        override fun requestHealthPermissions() {}
        override fun shareRunData(run: RunActivity, format: String) {}
        override fun exportData() {}
        override fun importData() {}
        override fun requestOverlayPermission() {}
        override fun selectAutoExportFolder(format: String) {}
        override fun openAutoExportFolder(format: String) {}
        override fun triggerAutoExport(run: RunActivity) {}
        override fun requestSensorPermissions(onResult: (Boolean) -> Unit) {}
        override fun copyToClipboard(text: String, label: String) {}
        override fun pickGpxFile(onGpxLoaded: (content: String) -> Unit) {}
    }
    App(actions)
}
