package hag1987haaa.pebble.iron.pebble

import java.util.UUID

object PebbleProtocolKeys {
    val WATCHAPP_UUID: UUID = UUID.fromString("0ec71971-1191-4e05-87f5-27a3c749023c")

    const val KEY_CMD = 10000u
    const val KEY_TIME = 10001u
    const val KEY_DISTANCE = 10002u
    const val KEY_PACE = 10003u
    const val KEY_STATE = 10004u
    const val KEY_HR = 10007u
    const val KEY_MEDIA_CMD = 10008u
    const val KEY_GRAPH_DATA = 10009u
    const val KEY_STEPS = 10010u
    const val KEY_TOUCH_ENABLE = 10011u
    const val KEY_ACTIVITY_TYPE = 10012u
    const val KEY_MID_DATA = 10013u
    const val KEY_HR_INTERVAL = 10014u
    const val KEY_MID_ID = 10015u
    const val KEY_LOWER_ID = 10016u
    const val KEY_LOWER_DATA = 10017u
    const val KEY_EVENT = 10018u
    const val KEY_MAP_DATA = 10019u
    const val KEY_MAP_CHUNK_IDX = 10020u
    const val KEY_MAP_TOTAL_CHUNKS = 10021u
    const val KEY_MAP_STATE = 10022u
    const val KEY_PAN_DX = 10023u
    const val KEY_PAN_DY = 10024u
    const val KEY_COURSES_DATA = 10025u
    const val KEY_ALERT_MSG = 10026u
    const val KEY_COMPANION_TYPE = 10027u
    const val KEY_ACTIVITIES_DATA = 10028u
    const val KEY_TELEMETRY_BATCH = 10029u
    const val KEY_OFFLINE_SESSION = 10030u
    /** Watch battery: charge percent in the low byte, bit 8 = charging (sent by the watch app). */
    const val KEY_WATCH_BATTERY = 10031u
    /** Voice memo transcription text sent from Pebble DictationSession during a workout. */
    const val KEY_VOICE_NOTE = 10032u
    /** 2x2 Cockpit slots payload ("id,val|id,val|id,val|id,val") for PAUSED/RESULT/DETAIL screens. */
    const val KEY_COCKPIT_DATA = 10033u
}
