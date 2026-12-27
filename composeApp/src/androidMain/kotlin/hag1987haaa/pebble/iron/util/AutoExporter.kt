package hag1987haaa.pebble.iron.util

import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.hasValidGpsRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

object AutoExporter {
    suspend fun execute(context: Context, run: RunActivity): List<String> = withContext(Dispatchers.IO) {
        val exportedFormats = mutableListOf<String>()
        // Heart-rate-only recordings wait to be merged into an imported ride; don't export them.
        if (run.type == hag1987haaa.pebble.iron.domain.model.ActivityType.HR_ONLY) return@withContext exportedFormats
        // もしDBから読み込んだデータでなければ（routeが空など）、DBから最新版を取得し直す
        val finalRun = if (run.route.isEmpty() && run.id != 0L) {
            KmpDependencies.runRepository.getRunDetails(run.id) ?: run
        } else {
            run
        }

        val settings = KmpDependencies.appSettings
        
        if (settings.isAutoExportFitEnabled) {
            settings.autoExportFitUri?.let { uriString ->
                if (exportFile(context, finalRun, "fit", uriString)) {
                    exportedFormats.add("FIT")
                }
            }
        }

        if (settings.isAutoExportTcxEnabled) {
            settings.autoExportTcxUri?.let { uriString ->
                if (exportFile(context, finalRun, "tcx", uriString)) {
                    exportedFormats.add("TCX")
                }
            }
        }
        
        if (settings.isAutoExportGpxEnabled) {
            if (finalRun.route.hasValidGpsRoute()) {
                settings.autoExportGpxUri?.let { uriString ->
                    if (exportFile(context, finalRun, "gpx", uriString)) {
                        exportedFormats.add("GPX")
                    }
                }
            } else {
                Log.i("AutoExporter", "Skipping GPX auto-export for run ${finalRun.id}: no valid GPS route")
            }
        }
        exportedFormats
    }

    private fun exportFile(context: Context, run: RunActivity, format: String, folderUriString: String): Boolean {
        try {
            val folderUri = Uri.parse(folderUriString)
            val rootFolder = DocumentFile.fromTreeUri(context, folderUri)
            if (rootFolder == null || !rootFolder.canWrite()) {
                Log.e("AutoExporter", "Cannot write to folder: $folderUriString")
                return false
            }

            // 1. 古いファイルの削除 (IDベース)
            // 既存のエクスポートロジックがIDを付与していない場合は0Lが来る可能性があるが、
            // TrackingService側でsaveRunの後に呼ぶようにする。
            val runId = if (run.id != 0L) run.id.toString() else "new"
            val prefix = "iron_${runId}_"
            val extension = ".$format"
            
            rootFolder.listFiles().forEach { file ->
                if (file.name?.startsWith(prefix) == true && file.name?.endsWith(extension) == true) {
                    file.delete()
                }
            }

            // 2. 新しいファイル名の生成
            val localTime = run.startTime.toLocalDateTime(TimeZone.currentSystemDefault())
            val dateStr = "${localTime.year.toString().takeLast(2)}${localTime.monthNumber.toString().padStart(2, '0')}${localTime.dayOfMonth.toString().padStart(2, '0')}"
            val timeStr = "${localTime.hour.toString().padStart(2, '0')}${localTime.minute.toString().padStart(2, '0')}"
            val typeStr = run.type.name.take(3)
            val fileName = "${prefix}${dateStr}_${timeStr}_$typeStr$extension"

            // 3. ファイルの作成と書き込み
            val mimeType = when (format) {
                "tcx" -> "application/vnd.garmin.tcx+xml"
                "fit" -> "application/octet-stream"
                else -> "application/gpx+xml"
            }
            val newFile = rootFolder.createFile(mimeType, fileName)
            if (newFile != null) {
                val bytes = when (format) {
                    "fit" -> FitExporter.export(run)
                    "tcx" -> TcxExporter.export(run).toByteArray()
                    else -> GpxExporter.export(run).toByteArray()
                }
                context.contentResolver.openOutputStream(newFile.uri)?.use { os ->
                    os.write(bytes)
                }
                Log.i("AutoExporter", "Auto export successful: $fileName")
                return true
            }
        } catch (e: Exception) {
            Log.e("AutoExporter", "Auto export failed ($format)", e)
        }
        return false
    }
}
