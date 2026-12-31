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
    /** Cross-country skiing. Kept as SKIING so workouts saved before downhill existed keep loading. */
    SKIING("XC Skiing"),
    SNOWBOARDING("Snowboarding"),
    SUP("SUP"),
    INLINE_SKATING("Inline Skating"),
    TREADMILL("Treadmill"),
    INDOOR_CYCLING("Indoor Cycling"),
    STRENGTH_TRAINING("Strength Training"),
    CLIMBING("Climbing"),
    BOULDERING("Bouldering"),
    // Appended, not placed next to SKIING: a type's position must match its WorkoutTypeRegistry id.
    DOWNHILL_SKIING("Downhill Skiing"),
    // Records only the Pebble's heart rate (no GPS), to be merged into a ride imported from a
    // bike computer. Registry id 19.
    HR_ONLY("Heart Rate Only")
}
