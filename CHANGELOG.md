# Release Notes / バージョンアップ履歴 — Iron for Pebble

[🇺🇸 English](#english) | [🇯🇵 日本語](#japanese)

- **Google Play:** [Iron - Companion for Pebble](https://play.google.com/store/apps/details?id=hag1987haaa.pebble.iron)
- **Pebble Appstore:** [Iron Watchapp Changelog](https://apps.repebble.com/iron_6c34b655b63f4f8a918844a8/changelog)

### 💬 Feedback & Feature Requests / フィードバック・機能要望
- **GitHub Discussions:** [Join the community / 議論・進捗を見る](https://github.com/hag1987haaa/Iron-for-Android/discussions)
- **Anonymous Feedback Form (No account required / アカウント不要・匿名OK):** [Send feedback / フォームから送る](https://docs.google.com/forms/d/e/1FAIpQLScM3uZS1s8kiSlBMc_2fNOgHErHoGFCMxR77tCQ0-ZFDrBSoA/viewform) *(automatically posted to GitHub Discussions / GitHub Discussions に自動投稿されます)*

---

<a id="english"></a>
## 🇺🇸 English Release Notes

### 2026-12-31 — ⌚ Watch v1.12.0
- **Ski & Snowboard Cockpit Slots (requires Android v3.0.0+):** Added 3 new vector cockpit icons and slots for Downhill Skiing & Snowboarding — Descent (vertical), Runs, and Max Speed (slots 14–16) — while keeping full backwards compatibility with older companion versions. *(Thanks @letigre2389!)*

### 2026-12-31 — 🤖 Android v3.0.0
- **Intervals.icu Integration (BYOK):** Added optional, off-by-default direct sync using your personal API key (stored encrypted in Android Keystore, never backed up, no developer backend). Supports automatic FIT upload after workouts with offline retry, plus one-tap title/notes updates from the workout detail screen.
- **Downhill Skiing & Snowboarding Mode:** Tracks vertical descent, run count, top speed, lift detection, optional OpenStreetMap piste & difficulty lookup, and manual run editing. Existing Skiing is now XC Skiing. *(Thanks @letigre2389!)*
- **Dark & AMOLED Black Themes:** Choose System, Light, Dark, or true-black AMOLED theme in Phone Settings with a clean single-row selector. *(Thanks @letigre2389!)*
- **Per-Activity Cockpit Layouts:** Customize the 2×2 Pebble Watch cockpit layout individually per workout type, or fall back to the shared layout. *(Thanks @letigre2389!)*
- **Cycling Enhancements:** Connect separate BLE speed and cadence sensors simultaneously, view a new grade (%) chart, and see activity-appropriate detail charts. *(Thanks @letigre2389!)*
- **FIT File Import & Heart Rate Only Mode:** Import `.fit` workout files from bike computers or external devices and automatically merge overlapping Pebble Heart Rate Only recordings. *(Thanks @letigre2389!)*
- **History, Notifications & UI Polish:**
  - Option to start the History calendar week on Sunday or Monday, toggleable directly inside History calendars or Phone Settings. *(Thanks @letigre2389!)*
  - Map split markers now follow km / mile unit settings. *(Thanks @letigre2389!)*
  - Consolidated workout completion notifications now wait for Health Connect, Auto Export, and Intervals.icu sync, and display the workout type in the title (e.g., `Running Completed`).
  - External notes (Intervals.icu & Health Connect) now include weather and ski/snowboard summary alongside your notes.
  - Added overlay permission status & quick-open guidance under Voice Assistant long-press settings, plus an `ALLOW OVERLAY` Watch banner if missing.
  - Reorganized Phone Settings Data section, added confirmation dialogs before Backup / Restore / FIT Import, fixed duplicate padding in the Settings tab, and localized remaining Japanese UI text. *(Thanks @letigre2389!)*

### 2026-12-25 — 🤖 Android v2.11.1
- **FIT Export Officially Supported:** FIT export has graduated from Beta with improved compatibility across third-party fitness platforms and analysis tools. Removed the `(Beta)` label and unified FIT, TCX, and GPX share and auto-export labels.
- **Improved Workout Timer Accuracy:** Switched active workout duration tracking to wall-clock time to prevent gradual timer drift on long workouts and keep Iron's duration and average pace aligned with exported FIT, TCX, and GPX files.

### 2026-12-23 — ⌚ Watch v1.11.0
- **Reliable Course List Persistence (Up to 20 Courses):** Split saved GPX course data across two persistent storage keys (`PK_COURSES_DATA` / `PK_COURSES_DATA_2`, 10 courses per key) to stay safely within Pebble's 256-byte per-key limit and preserve all courses across app restarts.

### 2026-12-23 — 🤖 Android v2.11.0
- **Voice Memo Confirmation Notification (`Iron Note`):** Posts a concise Android notification (`Iron Note`) containing the transcribed voice memo text on a dedicated notification channel so you can immediately verify dictation results on your Pebble or phone. Includes an ON/OFF toggle under Voice Memo settings (also saved in backups).
- **Cleaner Tracking Screen Indicators:** Hid the step badge on non-step workouts (e.g., cycling, strength training) and the GPS badge on indoor workouts, and removed duplicate metric numbers on the main tracking screen (keeping numeric badges in full-screen map mode).
- **Standards-Compliant FIT / TCX / GPX Exports:**
  - **FIT:** Derived running/walking cadence from step counts when no BLE cadence sensor is attached, encoded per-foot cadence + `fractional_cadence` per the Garmin FIT spec, emitted timer stop/start events across manual and auto-pause segments, and added `avg_speed` to lap/session summaries.
  - **TCX:** Aligned running/walking cadence with Garmin ActivityExtension v2 (`<ns3:RunCadence>` per-foot with pause-aware windowing) and used `sensorSpeed` fallback for `MaximumSpeed`.
  - **GPX:** Properly XML-escaped special characters in workout names.

### 2026-12-22 — ⌚ Watch v1.10.0
- **Customizable 4-Slot Cockpit Display (requires Android v2.10.0+):** Replaced the fixed 4 items on Pause, Result, and Detail screens with 4 customizable slots supporting 14 vector icons (Distance, Steps, Current/Avg/Max HR, Clock, Calories, Elevation Gain, Current Altitude, Avg Pace, Avg Speed, Avg Power, Avg Cadence, and None/Hidden). Slot configuration is persisted on the watch while keeping full backwards compatibility with older companion versions.
- **Safe Offline `--` Fallback:** During Bluetooth disconnects while tracking or paused, phone-dependent metrics cleanly switch to `--` instead of showing stale values, while local clock, HR (on HR-equipped models), and offline workout steps remain active.
- **Overflow & Multi-Platform Layout Polish:** Added 3-stage automatic font shrinking and balanced column spacing (especially on 144px models and Chalk) to prevent clipping on 5+ digit values.

### 2026-12-22 — 🤖 Android v2.10.0
- **Interactive Pebble Watch Cockpit Settings (for Watch v1.10.0+):** Added a visual Pebble Watch preview under `Watch Settings → Common → Cockpit 4-Slot Display` where you can tap any of the 4 middle slots directly to pick from 14 summary metrics (shared across all workouts).
- **Release Notes & Feedback Link:** Added an external browser link to Release Notes & Feedback (GitHub Discussions + anonymous feedback form) at the bottom of Phone Settings.
- **Instant Backup Restore UI Refresh:** Restoring a backup now refreshes all Settings screens immediately without restarting the app, and includes the 4-slot cockpit configuration in backups.

### 2026-12-13 — ⌚ Watch v1.9.0
- **Pebble Voice Memos:** Long-press and speak into your Pebble's built-in mic to dictate notes during/after workouts; pinned on the map (tap to open in Maps/OSM).
- **Arc-Dial Activity Picker:** Redesigned the watch activity picker UI into an arc dial (except Aplite).
- **10-min Auto-Exit:** Automatically exits on idle/result screens after 10 minutes of inactivity.
- **Fixes:** Fixed 5-digit display overflow (10k+ steps) & wide text fit, fixed Health Connect route loss on duplicate GPS timestamps (Thanks `@tuxfoo`!), preserved watch activity/course edits during phone sleep, and polished map/notifications.

### 2026-12-12 — 🤖 Android v2.9.0
- Added Pebble dictation voice memo mode (including post-workout `RESULT` state) with configurable time/elapsed stamps and DB/Health Connect sync.
- Plotted voice memo speech-bubble pins on workout maps with "Open in Maps" callout and OpenStreetMap web fallback.
- Offset DetailScreen map bounding box upward to clear the bottom overlay card and simplified the workout-saved notification (with distance & voice note count).
- Fixed Health Connect route loss when GPS timestamps repeat (Thanks `@tuxfoo`!) and included the full BSD 3-Clause license text for SQLCipher.

### 2026-12-10 — 🤖 Android v2.8.1
- Aligned recorded route coordinates with the distance anchor for improved accuracy.
- Added a legacy route distance repair tool in History/Detail with preview and Health Connect re-sync prompt.

### 2026-12-09 — ⌚ Watch v1.8.0
- Added Auto-Pause / Auto-Resume alerts and manual-pause movement reminder support (requires Android v2.8.0+).
- Improved paused-state marquee (`AUTO PAUSED` / `MANUAL PAUSE`) to hide immediately after scrolling completes.
- Sharpened ActionBar icons, bolded lower graph axis units and Y-axis values, and refined round-screen layouts (Chalk / Gabbro).
- Fixed state transition edge cases and refactored UI layers to reduce RAM usage.

### 2026-12-08 — 🤖 Android v2.8.0
- Added Auto-Pause, manual-pause movement reminders, streaming backup, and graph/map fixes.
- Added an option to swap next/previous music swipe directions.
- Synced Android activity type changes to Pebble immediately and aligned the WorkoutSettingsTab dropdown with the current/last workout.

### 2026-12-07 — ⌚ Watch v1.7.1
- Adjusted retry timing so the companion app wakes up more reliably even from phone sleep.

### 2026-12-07 — 🤖 Android v2.7.1
- Fixed Current Speed (ID 8) to compute from an active BLE CSC speed sensor or a 10-second GPS distance window instead of overall average.
- Added **Average Speed (Overall)** (`AVG SPD`, ID 25) to watch formatting and workout data settings.
- Improved BLE sensor discovery (disabled hardware batching, added `neverForLocation`, seeded connected/bonded devices, client-side show-all filtering).

### 2026-12-06 — ⌚ Watch v1.7.0
- Reported watch battery level to the companion app for pre-workout low battery warnings (Thanks `@tuxfoo`!).
- Added standalone offline workout recording (start/pause/resume/finish) and mid-workout phone reconnect attach.
- Persisted HR sampling interval for offline use, refined the hazard stripe indicator, improved phone wakeup priority/retry timing, and fixed result screen reset.

### 2026-12-05 — 🤖 Android v2.7.0
- Added standalone offline workout saving, mid-workout Bluetooth reconnect attach (auto-starting GPS), and completion notifications.
- Added pre-workout low watch battery warnings (Thanks `@tuxfoo`!) and integrated wind direction into weather display.
- Added Bluetooth 5.0 extended advertising support, optional "show all BLE devices" toggle, auto-cleanup for incompatible GATT devices, monochrome runner notification icon, and Pebble warm-up on app updates.

### 2026-11-30 — ⌚ Watch v1.6.0
- Added offline HR & step buffering on Pebble Time 2, Round 2, and Pebble 2 Duo (up to 60 min at 1s resolution with adaptive downsampling) when Bluetooth disconnects during a workout.
- Added offline warning stripe, buffer status view, and automatic session recovery if the watchapp is closed while offline.

### 2026-11-29 — 🤖 Android v2.6.0
- Added offline telemetry batch backfill, GPS-less HR point handling, and automatic merging of saved offline workouts.
- Excluded pause gaps from splits, added per-category unit customization, and hardened workout start reset.

### 2026-11-26 — ⌚ Watch v1.5.0
- Updated internal structure across all Pebble models to support adding more workout types.
- Displayed the currently selected workout type directly on the pre-workout screen without opening settings.
- Improved text display, marquee smoothness for long workout names/notifications, and Round screen layouts.

### 2026-11-25 — 🤖 Android v2.5.0
- Added 11 new workout types (including Climbing/Bouldering and indoor activities); indoor workouts skip GPS tracking, record time-series metrics, hide empty maps, and skip GPX export.
- Added **FIT (Beta)** manual/auto export, auto-fetched weather & workout notes on DetailScreen, and unified History + Settings backup/restore.
- Added Workout settings tab (custom activity order/visibility & instant Pebble sync) and migrated Watch settings to per-activity profiles.
- Merged community improvements: improved calorie estimation formula (`@tuxfoo`) and `LocationManager` fallback when Play Services is unavailable (`@tuxfoo`).

### 2026-11-21 — ⌚ Watch v1.4.7
- Fixed 1h+ elapsed time clipping on Pebble Time, PTS, Pebble 2, and Classic.
- Added dynamic workout activity types sync support from the companion app.

### 2026-11-15 — 🤖 Android v2.3.5
- Optimized splits display and map markers for long-distance workouts.
- Excluded pause duration from splits, displayed paused time on DetailScreen, switched splits to a modal bottom sheet, and preserved the History tab on back navigation.

### 2026-11-07 — 🤖 Android v2.3.4
- Improved hands-free voice assistant multi-invocation stability by monitoring `AudioManager.mode`, settling audio focus, and cleanly finishing `AssistantTrampolineActivity` after each session.

### 2026-11-06 — ⌚ Watch v1.4.6
- **Real-time Mic Waveform Visualizer:** Displays an animated audio waveform at the bottom of the screen via Pebble Local Microphone Capture API while the voice assistant is listening.
- **Map Stability ("Snowstorm" Fix):** Enforced strict 2-byte RLE alignment, packet synchronization, and expanded the map buffer to 16KB on large-screen models (Pebble Time 2 / Round 2).

### 2026-11-05 — 🤖 Android v2.3.3
- Implemented Android 16+ **App Functions** (`startWorkout`, `pauseWorkout`, `resumeWorkout`, `stopWorkout`, `getWorkoutStats`) and lock-screen assistant trampoline.
- Added 4-byte resolution headers, row-boundary RLE encoding, and smart road simplification fallback to prevent map snowstorm glitches on Pebble.
- Persisted `pebblePlatform` in preferences and improved watch model identification.

### 2026-10-28 — 🤖 Android v2.3.2
- Enhanced voice assistant integration, added auto-detection for BLE sensor types, and relocated the HR priority toggle.

### 2026-10-27 — 🤖 Android v2.3.1
- Fixed workout startup crash on Android < 16 and hardened voice assistant and watch command handling.

### 2026-10-25 — 🤖 Android v2.3.0
- Added **BLE Cadence (CSC)** and **Power Meter** support with advanced cycling metrics.
- Added per-workout mid/lower data settings with drag-and-drop reordering and watch sync.
- Fixed navigation back stack popping, confirmation duplicate navigation, TCX schema sequence, and responsive landscape map height.

### 2026-10-23 — 🤖 Android v2.2.5
- Added App Actions, voice shortcuts, privacy map toggle, splits table, and detail map pin toggle switch.

### 2026-10-19 — ⌚ Watch v1.4.5
- Fixed missing ActionBar icons on Pebble Classic and Pebble Steel (Aplite) by reducing RAM usage.
- Optimized memory footprint across all platforms and extended heart rate alert display duration from 3.5s to 5.0s.

### 2026-10-17 — ⌚ Watch v1.4.4
- Added `"DISCARD DATA?"` confirmation prompt on the Save/Discard screen to prevent accidental data loss.
- Fixed 1h+ elapsed time (`H:mm:ss`) formatting when paused or viewing result/map screens, eliminated marquee memory leaks, and deferred flash writes to app exit.

### 2026-10-16 — 🤖 Android v2.2.4
- Sanitized workout and GPS timestamps and hardened Health Connect synchronization.

### 2026-10-13 — ⌚ Watch v1.4.3
- Added distinctive rhythmic vibration patterns for HR zone alerts (march rhythm for Too High, upbeat rhythm for Too Low) and vibration playback lock.
- Implemented full-chunk map validation to prevent transfer noise/flickering and added stability/null-safety guards.

### 2026-10-12 — 🤖 Android v2.2.3
- Added HR zone repeat notifications and enhanced map chunk transfer reliability.

### 2026-10-08 — ⌚ Watch v1.4.2
- Added **Heart Rate Zone Alerts** with vibrations and on-screen toasts (`HR IN ZONE`, `HR TOO HIGH!`, `HR TOO LOW!`).
- Slimmed down timer and graph rendering memory/CPU usage; excluded the map screen on Pebble Classic / Steel (Aplite) to prevent out-of-memory crashes.

### 2026-10-07 — 🤖 Android v2.2.2
- Added Heart Rate Zone alert settings and optimized graph data buffers per Pebble platform.

### 2026-10-05 — ⌚ Watch v1.4.1
- Optimized display layouts for Pebble Time Round, enlarged message font, added HR zone vibration/visual alerts, and improved 1h+ elapsed time layout.

### 2026-10-02 — 🤖 Android v2.2.1
- Improved HR source arbitration and labels, fixed map zoom retention, and refined map management UI.

### 2026-09-25 — ⌚ Watch v1.4.0
- Added live **map snapshot display** during workouts and **GPX Course Picker (`COURSES`)** with watch-to-phone sync.
- Improved button responsiveness with an outbox retry queue, removed legacy swipe handlers, and optimized memory across all platforms.

### 2026-09-24 — 🤖 Android v2.2.0
- Added offline map tile disk caching, GPX course prefetching, simplified high-contrast road/water map rendering, map color customization, and per-workout zoom.
- Consolidated map attribution into `LicenseScreen`, fixed `ForegroundServiceDidNotStartInTimeException`, auto-stopped `TrackingService` on `IDLE`, and allowed restart from `RESULT`.

### 2026-09-19 — ⌚ Watch v1.3.4
- Optimized touch & swipe gestures to transmit motion directly to Android, added startup auto-sync, and refined the internal protocol.

### 2026-09-14 — 🤖 Android v2.1.3
- Overhauled Pebble map rendering (high-contrast tiles, auto-close timeout, heading-up mode, GPX overlay) and added multi-GPX course management (up to 20 courses).
- Merged community GPS/elevation improvements: GPS quality filtering, speed-accuracy stationary filtering, accuracy-aware route smoothing, and improved elevation gain accuracy (Thanks `@rbell13`!).

### 2026-09-10 — ⌚ Watch v1.3.3
- Fully migrated watch-to-phone communication to the pure `AppEventID` protocol, improved button routing, and strengthened screen-state sync and memory management.

### 2026-09-09 — 🤖 Android v2.1.2
- Added granular Health Connect permission handling (selective writes) with in-app error feedback.
- Split TCX (`<Track>`) and GPX (`<trkseg>`) tracks on pause/resume for accurate moving time on Strava/Garmin, and prevented resume warp distance.
- Elevated foreground service before GPS acquisition on Android 14+ and routed watch UP/DOWN buttons to map zoom while viewing the map.

### 2026-09-01 — 🤖 Android v2.1.1
- Fixed Health Connect auto-sync on Android 14+ with optional route export and auto-recovery on app resume.
- Unlocked numerical metrics in the watch lower display section alongside graphs.
- Added real-time directional arrow, Zoom 16 detail, and RLE compression for Pebble map tiles.

### 2026-08-30 — ⌚ Watch v1.3.1
- Enlarged font size for the selected workout type in Activity Picker and performed internal optimizations.

### 2026-08-27 — ⌚ Watch v1.3.0
- Added hierarchical `BACK` button navigation, fixed missing distance auto-lap and time interval vibration alerts, and optimized watch-phone communication.

### 2026-08-27 — 🤖 Android v2.1.0
- Resolved `StackOverflowError` in the permission flow, added Pebble model detection & simulator highlighting, and restored the 5-minute GPS auto-release timeout.

### 2026-08-25 — ⌚ Watch v1.2.0
- Refactored internal architecture into modular components, improved memory efficiency & UI responsiveness, and enhanced stability across all Pebble models.

### 2026-08-24 — 🤖 Android v2.0.9
- Stability and bug fixes.

### 2026-08-24 — 🤖 Android v2.0.8
- Fixed chart average value discrepancy.

### 2026-08-21 — 🤖 Android v2.0.7
- Fixed distance/time workout notification threshold recalculation, smoothed map bearing arrow, added intent copy-to-clipboard UI, and added hidden Pebble resolution simulator.

### 2026-08-18 — 🤖 Android v2.0.6
- Purged stale requests on state changes to fix watch flickering, shortened button debounce (1000ms → 200ms) with WakeLock, added speed-based dynamic METs calories, added filtered elevation gain, fixed graph header corruption, and added `health` foreground service type for Android 14+.

### 2026-08-08 — 🤖 Android v2.0.5
- Switched to coordinate-based distance calculation, optimized GPX/TCX exports for Strava/Garmin compatibility, added windowed pace metrics (30s, 1m, 2m, 5m, 10m), and refined full-bleed detail map layout.

### 2026-08-07 — 🤖 Android v2.0.4
- Refined UI state persistence, navigation flow, and synchronized auto-lap units.

### 2026-08-05 — 🤖 Android v2.0.3
- Improved BLE heart rate reset logic, fixed display item misalignment on resume, upgraded to AGP 9.2.0, and targeted Android 16 (SDK 36).

### 2026-07-31 — 🤖 Android v2.0.2
- Improved BLE connection stability with dynamic session re-creation and cleaner disconnect handling.

### 2026-07-27 — 🤖 Android v2.0.1
- Re-enabled BLE HR service filtering (`0x180D`), added background auto-reconnection, and added a BLE master toggle in Settings.

### 2026-07-26 — 🤖 Android v2.0.0 ("Iron 2.0")
- Major Release: Added **BLE Heart Rate Sensor** support (Polar, Garmin, etc.), redesigned 3-tab Settings UI (Phone, Watch, Sensors), smart state resume, calendar views, grid-lined charts, and Android 16 modernization.

### 2026-07-21 — 🤖 Android v1.1.6
- Added Monthly and Weekly calendar views to History, multi-functional filters (activity chips, date range, min/max metrics), and variable-window cadence calculation.

### 2026-07-11 — 🤖 Android v1.1.5
- Finalized DB-backed Auto Export, added Elevation Gained sync for Health Connect, filtered calorie spikes, added collapsible Settings sections, and adopted the MIT License.

### 2026-07-03 — ⌚ Watch v1.1.0
- Added Auto Export support, Smart HR Sampling (1s tracking to 10s battery-saving Burst Mode), and Cadence / Elevation Gain / Clock display metrics.

### 2026-07-02 — 🤖 Android v1.1.4
- Implemented **Auto Export** (TCX/GPX with SAF folder selection), front-loaded 10s **Burst HR Sampling**, dual-stage HR filtering (median + moving average), and 1-min / 5-min HR interval options.

### 2026-06-23 — ⌚ Watch v1.0.0
- Initial public release of **Iron for Pebble** on the Pebble Appstore.

### 2026-06-13 — 🤖 Android v1.1.3
- Implemented delta-based step counting (safe across midnight resets), forced full sync on watch app reopen, and 1-decimal distance formatting for values ≥ 100.

### 2026-06-09 — 🤖 Android v1.1.2
- Completed EN/JA localization for dialogs, units, and charts; fixed dynamic km/mi labels and removed `>` overflow from pace strings.

### 2026-06-06 — 🤖 Android v1.1.1
- Implemented **Thin Client** architecture (Android-generated labels), 12 customizable mid-data items, Metric/Imperial toggle with auto weight conversion, and refined long-press timings.

### 2026-06-04 — 🤖 Android v1.1.0
- Added **Voice Assistant** trigger via Pebble long-press, auto-lap watch notifications, customizable graphs, and expandable settings sections.

### 2026-06-02 — 🤖 Android v1.0.8
- Added full-screen maps (North-Up / Heading-Up), directional location arrow, detail playback seekbar, and **TCX export** (with HR, calories, and cadence).

### 2026-05-31 — 🤖 Android v1.0.6
- Improved Music Control reliability and added GPS Battery Saver mode.

### 2026-05-31 — 🤖 Android v1.0.5
- Improved foreground service reliability for continuous background tracking.

### 2026-05-30 — 🤖 Android v1.0.4
- Initial public release on Google Play: Pebble-controlled GPS workout tracking, Health Connect write-only sync, GPX export, touch controls, and localization.

---

<a id="japanese"></a>
## 🇯🇵 日本語 バージョンアップ履歴

### 2026-12-31 — ⌚ Watch v1.12.0
- **スキー／スノーボード用コックピットスロットを追加（Android v3.0.0+ 対応）：** ダウンヒルスキー・スノーボード向けに、滑走標高差・滑走本数・最高速度の3スロット（ID 14〜16）と専用アイコンを追加しました。旧バージョンのコンパニオンアプリとの後方互換性も維持しています。*(Thanks @letigre2389!)*

### 2026-12-31 — 🤖 Android v3.0.0
- **Intervals.icu 連携（BYOK）：** 個人の API キーで直接アップロードできるオプション機能を追加しました（初期値 OFF・Android Keystore で暗号化保存・バックアップ除外・開発者サーバー不使用）。ワークアウト完了後の自動アップロード（圏外復帰時の自動再送対応）と、詳細画面からのワンボタン更新に対応しています。
- **ダウンヒルスキー＆スノーボード対応：** リフト乗車を除外した滑走標高差・滑走本数・最高速度の自動集計、OpenStreetMap からのゲレンデ名／難易度取得、滑走区間の手動編集に対応しました（従来のスキーはクロスカントリースキーへ変更）。*(Thanks @letigre2389!)*
- **ダーク ＆ AMOLED ブラックテーマ：** システム・ライト・ダーク・AMOLED（完全黒）の4テーマをスマホ設定から切り替えられるようになりました。*(Thanks @letigre2389!)*
- **種目別コックピットレイアウト：** Watch の 2×2 コックピット表示をワークアウト種別ごとに個別設定できるようになりました。*(Thanks @letigre2389!)*
- **サイクリング機能強化：** 別体の BLE スピードセンサーとケイデンスセンサーの同時接続、勾配（%）チャート、種目に合わせた詳細チャート表示に対応しました。*(Thanks @letigre2389!)*
- **FIT ファイル読み込み ＆「心拍のみ」モード：** サイクルコンピューター等の `.fit` ファイルを読み込み、時間帯が重なる Pebble の「心拍のみ」記録を自動で合体できるようになりました。*(Thanks @letigre2389!)*
- **履歴・通知・UI の改善：**
  - 履歴カレンダーの「月曜始まり／日曜始まり」切り替えを追加（履歴画面・スマホ設定の両方から切り替え可能）。*(Thanks @letigre2389!)*
  - 地図上のスプリットマーカーを km / マイル設定に連動させました。*(Thanks @letigre2389!)*
  - ワークアウト完了通知が Health Connect・自動エクスポート・Intervals.icu 連携の完了を待ってから1通で届くようになり、タイトルに種目名（例：「ランニングを完了しました」）を表示するようにしました。
  - Intervals.icu / Health Connect のメモ欄に、天気・メモ・スキー滑走サマリーを自動整形して出力するようにしました。
  - ボイスアシスタント長押し設定の直下に「他のアプリの上に重ねて表示」権限のステータスと設定導線を追加し、未許可時は Watch に `ALLOW OVERLAY` バナーを表示するようにしました。
  - スマホ設定のデータ関連項目の整理、バックアップ／復元／FIT読み込み前の確認ダイアログ追加、設定タブの上下余白の修正、英語環境で残っていた日本語表記の翻訳を行いました。*(Thanks @letigre2389!)*

### 2026-12-25 — 🤖 Android v2.11.1
- **FIT エクスポートの正式対応：** FIT 形式のエクスポートをベータ版から正式版へ昇格し、外部のフィットネスサービスや分析ツールとの互換性を改善しました。あわせて `(Beta)` 表記を外し、FIT・TCX・GPX の共有および自動出力ラベルを統一しました。
- **ワークアウト時間の計測精度改善：** 長時間計測時のタイマーのわずかな遅れを解消し、アプリ上の時間・平均ペースと FIT・TCX・GPX エクスポートファイルが一致するようにしました。

### 2026-12-23 — ⌚ Watch v1.11.0
- **コース一覧の保存安定化（最大20件対応）：** GPX コース一覧の永続データを Pebble の1キーあたり 256 バイト上限に収まるよう2キー分割（10件ずつ）へ変更し、アプリ再起動後も全コースの登録・ON/OFF 状態が確実に保持されるようにしました。

### 2026-12-23 — 🤖 Android v2.11.0
- **音声メモの保存確認通知（`Iron Note`）：** 音声メモ保存時に、専用通知チャンネルで認識テキストを簡潔な通知（タイトル `Iron Note`）として表示する機能を追加しました。Pebble の通知転送で走りながら認識結果を確認でき、音声メモ設定から ON/OFF 切替（バックアップ対応）も可能です。
- **トラッキング画面の左インジケーター整理：** サイクリングや筋トレなどの非歩数系ワークアウトでは歩数バッジを、インドア種別では GPS バッジを非表示にし、通常画面での数値重複を整理しました（全画面マップ時は従来どおり数値を表示します）。
- **FIT / TCX / GPX エクスポートの規格準拠アップデート：**
  - **FIT：** ラン／ウォーク系で BLE センサーがない場合も歩数からケイデンスを算出し、Garmin FIT 規格（片足＋`fractional_cadence`）で出力。手動・オートポーズ区間の `timer stop/start` イベントおよび `avg_speed` も追加しました。
  - **TCX：** ラン／ウォーク系のケイデンスを公式 `<ns3:RunCadence>`（片足・ポーズ境界考慮）へ修正し、`MaximumSpeed` もセンサー速度に対応しました。
  - **GPX：** ワークアウト名に含まれる特殊文字（`&` など）を XML エスケープするよう修正しました。

### 2026-12-22 — ⌚ Watch v1.10.0
- **コックピット4項目表示のカスタマイズに対応（Android v2.10.0+ 連携）：** 一時停止中・終了画面・計測中 DETAIL で中段に表示される4項目を、全14種のベクターアイコン（距離・歩数・現在/平均/最大心拍・時刻・消費カロリー・獲得標高・現在標高・平均ペース・平均速度・平均パワー・平均ケイデンス・非表示）から自由に切り替え可能になりました。構成はウォッチ本体に永続化され、旧バージョンのコンパニオンアプリとも後方互換を維持します。
- **Bluetooth 切断時の安全な `--` 表示：** 計測中・一時停止中に Bluetooth が切断された際、スマホ依存の項目は古い値を残さず `--` 表示へ切り替えます（時刻・心拍※搭載機種・オフライン歩数はローカル表示を継続）。
- **大桁数・全機種レイアウト最適化：** 5桁以上の数値でも表示が溢れない3段階フォント自動縮小と、144px 機種・Chalk 等の左右余白バランスを調整しました。

### 2026-12-22 — 🤖 Android v2.10.0
- **Pebble コックピット4項目カスタマイズ UI（Watch v1.10.0+ 連携）：** `ウォッチ設定 → 共通設定 → コックピット4項目表示` に Pebble Watch のビジュアルプレビューを追加。中段の4枠を直接タップして14種類のサマリー項目から自由に設定できます（全種目共通）。
- **バージョンアップ履歴・フィードバック導線の追加：** スマホ設定タブの下部に、標準ブラウザで開く「バージョンアップ履歴・フィードバック」（GitHub Discussions ＆ 匿名フォーム）へのリンクを追加しました。
- **バックアップ復元時の即時UI反映：** バックアップをインポートした直後に、アプリを再起動することなく設定画面へ即座に反映されるよう改善しました（コックピット4項目設定もバックアップ対象に追加）。

### 2026-12-13 — ⌚ Watch v1.9.0
- **Pebble 音声メモ：** ボタン長押し後、Pebble 内蔵マイクに向かって話しかけるとワークアウト中・終了後にメモを記録。詳細マップにピン表示され、タップで地図アプリ（または OpenStreetMap）を開けます。
- **アークダイヤル型アクティビティ選択：** ウォッチの種別選択 UI を円弧ダイヤルに刷新（Aplite 除く）。
- **10分間無操作で自動終了：** 待機・リザルト画面で10分間操作がないと自動終了し省電力化。
- **改善・修正：** 1万歩超え等の5桁表示崩れ修正、Health Connect 同期時の GPS 時刻重複によるルート欠落修正（Thanks `@tuxfoo`!）、スマホのスリープ中に行ったウォッチ側編集の保持、マップ・通知の調整。

### 2026-12-12 — 🤖 Android v2.9.0
- Pebble 音声メモモード（終了後 `RESULT` 状態含む）に対応し、時刻／経過時間スタンプ設定および DB・Health Connect 同期を追加。
- 詳細マップに音声メモの吹き出しピンをプロットし、地図アプリ起動＆OpenStreetMap フォールバックに対応。
- 詳細マップの表示範囲オフセット調整、保存完了通知の簡素化（距離・メモ件数表示）、Health Connect の GPS 時刻重複ルート欠落修正（Thanks `@tuxfoo`!）、SQLCipher の BSD 3-Clause ライセンス全文収録を実施。

### 2026-12-10 — 🤖 Android v2.8.1
- 記録ルート座標と距離計算の基準点を一致させ精度を改善。
- 過去ワークアウトの距離ズレをプレビュー付きで修復・Health Connect 再同期できる機能を追加。

### 2026-12-09 — ⌚ Watch v1.8.0
- オートポーズ／オートリジューム通知および手動ポーズ中の移動リマインド通知に対応（Android v2.8.0 以降が必要）。
- ポーズ中のマーキー表示（`AUTO PAUSED` / `MANUAL PAUSE`）が流れ終わった直後に自動で消えるよう改善。
- アクションバーアイコンの鮮明化、下段グラフの単位ラベル・縦軸数値の太字化、丸型画面（Chalk / Gabbro）のレイアウト改善、状態遷移不具合の修正、UI リファクタリングによる RAM 削減を実施。

### 2026-12-08 — 🤖 Android v2.8.0
- オートポーズ、手動ポーズ中の移動リマインド、ストリーミングバックアップ、グラフ／マップ修正を追加。
- 音楽操作スワイプの次曲／前曲入れ替えオプションを追加。
- Android 側でのワークアウト種別変更を Pebble へ即時同期し、ワークアウト設定タブのドロップダウンを同期。

### 2026-12-07 — ⌚ Watch v1.7.1
- スマホアプリがスリープ中でもより起きやすいように、リトライ間隔を調整。

### 2026-12-07 — 🤖 Android v2.7.1
- 現在速度（ID 8）を全体平均ではなく BLE 速度センサーまたは直近10秒 GPS 距離ウィンドウから算出するよう修正。
- **全体平均速度（AVG SPD / ID 25）** をウォッチ表示および設定項目に追加。
- BLE センサーのスキャン検出性を改善（ハードウェアバッチ無効化、`neverForLocation` 追加、接続済み／ペアリング済みデバイス補完など）。

### 2026-12-06 — ⌚ Watch v1.7.0
- ワークアウト前のバッテリー低下警告に向けてウォッチ残量をスマホへ通知（Thanks `@tuxfoo`!）。
- オフラインでの単独ワークアウト記録（開始・一時停止・再開・終了）と途中再接続に対応。
- オフライン用 HR 取得間隔の保存、ハザードバー表示、スマホ起床優先度・リトライ間隔、結果画面のリセット挙動を改善。

### 2026-12-05 — 🤖 Android v2.7.0
- オフライン単独ワークアウトの自動保存、途中 Bluetooth 再接続時の GPS 自動開始合流、完了通知を追加。
- ウォッチバッテリー低下の事前警告（Thanks `@tuxfoo`!）および天候表示への風向統合を追加。
- Bluetooth 5.0 拡張アドバタイズ対応、全 BLE デバイス表示切替、非対応 GATT デバイスの自動解除、モノクロランナー通知アイコン、アプリ更新直後の Pebble 連携ウォームアップを追加。

### 2026-11-30 — ⌚ Watch v1.6.0
- **オフラインバッファリング**に対応（Pebble Time 2 / Round 2 / Pebble 2 Duo）。計測中に Bluetooth が切断されても心拍数・歩数を最大60分間本体に保存し、再接続時に自動同期。
- 切断中の警告ストライプ・バッファ状況表示、およびアプリ終了後の計測状態・経過時間・歩数の自動復帰に対応。

### 2026-11-29 — 🤖 Android v2.6.0
- オフライン計測データのバッチバックフィル、GPS なし心拍ポイント処理、保存済みオフラインワークアウトの自動マージに対応。
- スプリットから一時停止ギャップを除外し、カテゴリ別の単位カスタマイズおよびワークアウト開始時リセットの堅牢化を実施。

### 2026-11-26 — ⌚ Watch v1.5.0
- 今後のワークアウト種別追加に向けて全機種対応の内部構造を刷新。
- 選択中のワークアウト種別を設定画面を開かずに待機画面で確認可能に。
- 長い種別名・通知テキストの表示、マーキー動作、Round 画面のレイアウトを改善。

### 2026-11-25 — 🤖 Android v2.5.0
- クライミング／ボルダリングや室内種目を含む11種別のワークアウトを追加。インドア種目では GPS を省略し、時系列データ記録・マップ非表示・GPX 出力スキップに対応。
- **FIT（ベータ）**の手動／自動エクスポート、詳細画面での天候自動取得＆メモ、履歴＋設定の統合バックアップ／復元を追加。
- ワークアウト設定タブ（表示順・有効化・即時同期）を新設し、ウォッチ設定を種別プロファイル UI へ移行。
- コミュニティ貢献を統合：カロリー計算式の改善、Play Services 非搭載環境向け `LocationManager` フォールバック（Thanks `@tuxfoo`!）。

### 2026-11-21 — ⌚ Watch v1.4.7
- Pebble Time / PTS / Pebble 2 / Classic で1時間超の経過時間が途切れる表示不具合を修正。
- スマホアプリからのワークアウト種目動的同期に対応。

### 2026-11-15 — 🤖 Android v2.3.5
- 長距離ワークアウト向けのスプリット表示とマップマーカーを最適化。
- スプリットから一時停止時間を除外し、詳細画面に一時停止時間を表示。スプリットをモーダルボトムシート化し、戻る操作時の履歴タブ保持を修正。

### 2026-11-07 — 🤖 Android v2.3.4
- `AudioManager.mode` 監視やオーディオフォーカス制御により、ハンズフリー音声アシスタントの連続呼び出し安定性を大幅に向上。

### 2026-11-06 — ⌚ Watch v1.4.6
- **マイク波形ビジュアライザー：** 音声アシスタント起動中に Pebble 内蔵マイクと連動し、画面下部へリアルタイム音声波形アニメーションを表示。
- **マップ砂嵐の根絶：** 偶数境界 RLE アライメントとパケット同期を徹底し、大画面モデル（Pebble Time 2 / Round 2）のマップバッファを 16KB へ倍増。

### 2026-11-05 — 🤖 Android v2.3.3
- Android 16+ **App Functions**（開始・一時停止・再開・停止・ステータス取得）およびロック画面越しの音声アシスタント起動を実装。
- 4バイト解像度ヘッダー・行境界 RLE・市街地での道路簡略化フォールバックを導入し、Pebble マップの砂嵐を防止。

### 2026-10-28 — 🤖 Android v2.3.2
- 音声アシスタント連携の強化、BLE センサー種別の自動判別、心拍優先トグルの配置見直しを実施。

### 2026-10-27 — 🤖 Android v2.3.1
- Android 16 未満でのワークアウト起動クラッシュを修正し、音声アシスタント／ウォッチコマンド処理を堅牢化。

### 2026-10-25 — 🤖 Android v2.3.0
- **BLE ケイデンス（CSC）**および**パワーメーター**に対応し、サイクリング向け指標を追加。
- ワークアウト種別ごとの中段・下段データ設定（ドラッグ＆ドロップ並び替え＋同期）を追加。
- ナビゲーションバックスタック不具合、TCX スキーマ順序、横画面での詳細マップ高さを修正。

### 2026-10-23 — 🤖 Android v2.2.5
- App Actions、音声ショートカット、プライバシーマップ切替、スプリット表、詳細マップのピン表示切替を追加。

### 2026-10-19 — ⌚ Watch v1.4.5
- Pebble Classic / Steel（Aplite）でアクションバーアイコンが表示されない不具合を RAM 最適化により修正。
- 全プラットフォームのメモリ使用量を削減し、心拍アラートの表示時間を3.5秒から5.0秒へ延長。

### 2026-10-17 — ⌚ Watch v1.4.4
- 誤操作によるデータ消失を防ぐ「破棄確認画面（`DISCARD DATA?`）」を追加。
- 一時停止・終了・リザルト・マップ画面での1時間超経過時間（`H:mm:ss`）表示を維持し、マーキーのメモリリーク解消とフラッシュ書き込み最適化を実施。

### 2026-10-16 — 🤖 Android v2.2.4
- ワークアウト／GPS タイムスタンプのサニタイズと Health Connect 同期の堅牢化を実施。

### 2026-10-13 — ⌚ Watch v1.4.3
- 心拍アラート専用リズムバイブレーション（上限超過＝マーチ風、下限未満＝アップテンポ）とバイブ演奏ロックを追加。
- マップ全チャンク検証による転送ノイズ・チラつき防止と安定性向上を実施。

### 2026-10-12 — 🤖 Android v2.2.3
- 心拍ゾーンのリピート通知およびマップチャンク転送の信頼性向上を追加。

### 2026-10-08 — ⌚ Watch v1.4.2
- **心拍数ゾーンアラート**（`HR IN ZONE` / `HR TOO HIGH!` / `HR TOO LOW!`）を実装。
- UI・グラフ描画を徹底的にスリム化し、メモリ制約の厳しい初代モデル（Aplite）では安定動作のためマップ機能を除外。

### 2026-10-07 — 🤖 Android v2.2.2
- 心拍ゾーンアラート設定を追加し、機種別にグラフデータバッファを最適化。

### 2026-10-05 — ⌚ Watch v1.4.1
- Pebble Time Round（丸型画面）への表示最適化、メッセージ文字拡大、心拍ゾーン通知、1時間超の経過時間レイアウト調整を実施。

### 2026-10-02 — 🤖 Android v2.2.1
- 心拍ソース優先判定・ラベル表示の改善、マップズーム保持の修正、マップ管理 UI のブラッシュアップを実施。

### 2026-09-25 — ⌚ Watch v1.4.0
- ワークアウト中の**周辺地図スナップショット表示**および時計から切り替えられる **GPX コース選択画面（`COURSES`）** を新設。
- 送信リトライキューによるボタン応答性向上、旧式スワイプ処理削除、全機種向けメモリ最適化を実施。

### 2026-09-24 — 🤖 Android v2.2.0
- オフライン地図タイルキャッシュ、GPX コースプリフェッチ、高コントラスト道路／水域描画、地図カラー設定、種目別ズームを追加。
- 地図クレジットを `LicenseScreen` へ統合し、`ForegroundServiceDidNotStartInTimeException` 修正、`IDLE` 時のサービス自動停止、`RESULT` からの再開始に対応。

### 2026-09-19 — ⌚ Watch v1.3.4
- スワイプ操作の Android ダイレクト連携、起動時自動状態同期、内部通信プロトコル最適化を実施。

### 2026-09-14 — 🤖 Android v2.1.3
- Pebble マップを刷新（高コントラストタイル、自動クローズ、進行方向固定、GPX オーバーレイ）し、最大20件のマルチ GPX コース管理に対応。
- コミュニティ貢献を統合：GPS 品質フィルタ、速度精度による静止判定、精度考慮ルート平滑化、獲得標高の精度向上（Thanks `@rbell13`!）。

### 2026-09-10 — ⌚ Watch v1.3.3
- 通信プロトコルを `AppEventID` 方式へ完全一本化し、ボタン処理と画面状態の双方向同期・メモリ管理を強化。

### 2026-09-09 — 🤖 Android v2.1.2
- Health Connect の項目別権限に応じた選択的書き込みとエラー通知に対応。
- TCX（`<Track>`）／GPX（`<trkseg>`）の一時停止セグメント分割（Strava/Garmin での移動時間精度向上）と再開時ワープ距離防止を実装。
- Android 14+ での GPS 取得前フォアグラウンド昇格、マップ表示中の UP/DOWN ズーム操作に対応。

### 2026-09-01 — 🤖 Android v2.1.1
- Android 14+ での Health Connect 自動同期修正（ルート権限任意化・復帰時自動リカバリ）。
- ウォッチ下段表示にグラフだけでなく数値指標も配置可能に。
- ウォッチ地図の進行方向矢印・Zoom 16 表示・RLE 圧縮を追加。

### 2026-08-30 — ⌚ Watch v1.3.1
- ワークアウト種別選択画面の選択中フォントを拡大し、内部処理を最適化。

### 2026-08-27 — ⌚ Watch v1.3.0
- 戻るボタンの階層ナビゲーション対応、距離オートラップ／時間インターバル振動未到達の修正、通信イベント送信を最適化。

### 2026-08-27 — 🤖 Android v2.1.0
- 権限フローの `StackOverflowError` を解消し、Pebble モデル判定・シミュレーター強調表示・5分間 GPS 自動解放タイムアウトを復元。

### 2026-08-25 — ⌚ Watch v1.2.0
- 将来の拡張に向けた内部アーキテクチャのモジュール刷新、メモリ効率・UI レスポンス改善、全機種での安定性向上を実施。

### 2026-08-24 — 🤖 Android v2.0.9
- 不具合修正と安定性向上。

### 2026-08-24 — 🤖 Android v2.0.8
- グラフ平均値のズレを修正。

### 2026-08-21 — 🤖 Android v2.0.7
- 距離／時間通知の閾値再計算修正、地図矢印の平滑化、外部連携インテントのコピー UI、隠し Pebble 解像度シミュレーターを追加。

### 2026-08-18 — 🤖 Android v2.0.6
- 状態遷移時の古い要求パージによるチラつき解消、ボタン応答高速化（1000ms→200ms）＆WakeLock、速度ベース動的 METs カロリー計算、獲得標高フィルタリング、グラフヘッダー破損修正、Android 14+ `health` FGS 対応を実施。

### 2026-08-08 — 🤖 Android v2.0.5
- 座標ベースの正確な距離計算へ移行、Strava/Garmin 互換性向上、ウィンドウ別ペース（30秒〜10分）追加、詳細画面のフルブリードマップ改善を実施。

### 2026-08-07 — 🤖 Android v2.0.4
- UI 状態の永続化、画面遷移の改善、オートラップ単位の同期を実施。

### 2026-08-05 — 🤖 Android v2.0.3
- BLE 心拍リセット改善、再開時の表示ズレ修正、AGP 9.2.0 更新、Android 16（SDK 36）ターゲット対応を実施。

### 2026-07-31 — 🤖 Android v2.0.2
- 動的セッション再生成と切断処理の最適化により、BLE 接続の安定性を向上。

### 2026-07-27 — 🤖 Android v2.0.1
- BLE 心拍サービスフィルタ（`0x180D`）再有効化、バックグラウンド自動再接続、設定画面の BLE マスタートグルを追加。

### 2026-07-26 — 🤖 Android v2.0.0（"Iron 2.0"）
- メジャーアップデート：**BLE 心拍センサー**対応（Polar, Garmin 等）、3タブ設定画面（Phone / Watch / Sensors）への全面刷新、スマート状態復帰、カレンダー表示、グリッド付きチャート、Android 16 対応を実施。

### 2026-07-21 — 🤖 Android v1.1.6
- 履歴画面に月間／週間カレンダー表示、多機能フィルター（種別チップ・期間・最小／最大値）、種別ごとの可変ウィンドウケイデンス計算を追加。

### 2026-07-11 — 🤖 Android v1.1.5
- DB ベースの自動エクスポート完成、Health Connect への獲得標高同期、カロリースパイク除去、折りたたみ式設定セクション、MIT ライセンス採用を実施。

### 2026-07-03 — ⌚ Watch v1.1.0
- 自動エクスポート対応、スマート心拍計測（1秒高速〜省電力10秒バースト計測）、ケイデンス・獲得標高・時計表示を追加。

### 2026-07-02 — 🤖 Android v1.1.4
- TCX/GPX の**自動エクスポート**（SAF フォルダ選択）、10秒**バースト心拍計測**、2段階心拍フィルタ（中央値＋移動平均）、1分／5分計測間隔オプションを実装。

### 2026-06-23 — ⌚ Watch v1.0.0
- Pebble Appstore にて **Iron for Pebble** 初回正式公開。

### 2026-06-13 — 🤖 Android v1.1.3
- 差分ベース歩数カウント（日付跨ぎ対応）、ウォッチ再起動時の強制フル同期、100以上の距離表記を小数1桁へ調整。

### 2026-06-09 — 🤖 Android v1.1.2
- ダイアログ・単位・チャートの日英ローカライズを完了し、km/mi 動的単位ラベル修正およびペース表示の `>` 溢れを解消。

### 2026-06-06 — 🤖 Android v1.1.1
- **Thin Client** 設計へ移行（Android 側でラベル生成）、12種の中段カスタム項目、メートル／ヤード・ポンド法切替（体重自動換算）、長押し時間の調整を実装。

### 2026-06-04 — 🤖 Android v1.1.0
- Pebble 長押しでの**音声アシスタント起動**、オートラップ通知、グラフカスタマイズ、折りたたみ式設定画面を追加。

### 2026-06-02 — 🤖 Android v1.0.8
- 全画面マップ（ノースアップ／進行方向固定）、進行方向矢印、履歴シークバー再生、**TCX エクスポート**（心拍・カロリー・ケイデンス付き）を追加。

### 2026-05-31 — 🤖 Android v1.0.6
- 音楽操作の信頼性向上と GPS 省電力モードを追加。

### 2026-05-31 — 🤖 Android v1.0.5
- バックグラウンド計測向けのフォアグラウンドサービス安定性を向上。

### 2026-05-30 — 🤖 Android v1.0.4
- Google Play 初回公開版：Pebble からの GPS ワークアウト計測制御、Health Connect 書き込み同期、GPX エクスポート、タッチ操作、ローカライズを実装。
