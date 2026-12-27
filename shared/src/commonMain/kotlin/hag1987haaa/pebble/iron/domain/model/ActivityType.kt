package hag1987haaa.pebble.iron.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ActivityType(val displayName: String) {
    RUNNING("Running"),
    WALKING("Walking"),
    CYCLING("Cycling"),
    HIKING("Hiking"),
    KAYAKING("Kayaking"),
    ROWING("Rowing"),
    OTHER("Other"),
    TRAIL_RUNNING("Trail Run"),
    MTB("MTB"),
    SKIING("Skiing"),
    SNOWBOARDING("Snowboarding"),
    SUP("SUP"),
    INLINE_SKATING("Inline Skating"),
    TREADMILL("Treadmill"),
    INDOOR_CYCLING("Indoor Cycling"),
    STRENGTH_TRAINING("Strength Training"),
    CLIMBING("Climbing"),
    BOULDERING("Bouldering"),
    // Records only the Pebble's heart rate (no GPS), to be merged into a ride imported from a
    // bike computer. Registry id 19 (18 is reserved for Downhill Skiing).
    HR_ONLY("Heart Rate Only")
}
