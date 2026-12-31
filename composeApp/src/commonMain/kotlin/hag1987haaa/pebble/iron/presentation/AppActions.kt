package hag1987haaa.pebble.iron.presentation

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity

interface AppActions {
    fun setActivityType(type: ActivityType)
    fun prepareTracking()  // GPS探し開始
    fun startTracking()    // ワークアウト計測開始
    fun pauseTracking()    // 一時停止
    fun resumeTracking()   // 再開
    fun finishTracking()   // 終了（確認画面へ）
    fun saveTracking()     // 保存
    fun discardTracking()  // 破棄
    fun resetTracking()    // アプリ状態をリセット
    fun syncWithHealthConnect(run: RunActivity, onComplete: (success: Boolean, errorMessage: String?) -> Unit) // 手動で Health Connect へ同期
    fun deleteRunRecord(id: Long) // 履歴から削除 (Health Connect連動)
    fun requestHealthPermissions() // Health Connect 権限リクエスト
    fun shareRunData(run: RunActivity, format: String) // ファイルを共有 (format: "gpx" or "tcx")
    fun exportData() // 全データをエクスポート
    fun importData() // バックアップからインポート
    val isOverlayPermissionGranted: kotlinx.coroutines.flow.StateFlow<Boolean>
        get() = kotlinx.coroutines.flow.MutableStateFlow(true)
    fun importFitFiles() {} // FIT ワークアウトファイルの読み込み（Bryton などのサイクルコンピューター）
    fun requestOverlayPermission() // 「他のアプリの上に重ねて表示」権限
    fun selectAutoExportFolder(format: String) // 自動エクスポート先フォルダ選択 (format: "gpx" or "tcx")
    fun openAutoExportFolder(format: String) // 自動エクスポート先フォルダを開く
    fun triggerAutoExport(run: RunActivity) // 自動エクスポートを実行
    fun requestSensorPermissions(onResult: (Boolean) -> Unit) // 身体センサー・活動権限のリクエスト
    fun copyToClipboard(text: String, label: String = "Intent Action") // クリップボードへのコピー
    fun pickGpxFile(onGpxLoaded: (content: String) -> Unit) // GPXファイルの選択・読み込み
    fun openLocationInMaps(latitude: Double, longitude: Double, label: String = "") {} // 外部マップアプリで指定地点を開く

    // Intervals.icu BYOK integration (Experimental / Hidden, default OFF)
    fun hasIntervalsIcuApiKey(): Boolean = false
    fun saveIntervalsIcuApiKey(apiKey: String) {}
    fun clearIntervalsIcuApiKey() {}
    fun testIntervalsIcuConnection(overrideApiKey: String? = null, onComplete: (success: Boolean, message: String) -> Unit) {}
    fun syncWithIntervalsIcu(runId: Long, onComplete: (success: Boolean, message: String?) -> Unit) {}
    fun updateIntervalsIcuMetadata(runId: Long, onComplete: (success: Boolean, message: String?) -> Unit) {}
    fun flushIntervalsIcuPending(onComplete: (syncedCount: Int, failedCount: Int) -> Unit) {}
}
