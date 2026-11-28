package hag1987haaa.pebble.iron.domain.settings

import kotlinx.serialization.Serializable

@Serializable
enum class BodyUnit {
    METRIC,   // kg, cm
    IMPERIAL; // lb, in

    companion object {
        fun fromNameOrNull(value: String?): BodyUnit? =
            value?.let { v -> entries.find { it.name.equals(v, ignoreCase = true) } }
    }
}

@Serializable
enum class TemperatureUnit {
    CELSIUS,    // °C
    FAHRENHEIT; // °F

    companion object {
        fun fromNameOrNull(value: String?): TemperatureUnit? =
            value?.let { v -> entries.find { it.name.equals(v, ignoreCase = true) } }
    }
}

@Serializable
enum class WindSpeedUnit {
    MS,  // m/s
    KMH, // km/h
    MPH; // mph

    companion object {
        fun fromNameOrNull(value: String?): WindSpeedUnit? =
            value?.let { v -> entries.find { it.name.equals(v, ignoreCase = true) } }
    }
}
