package hag1987haaa.pebble.iron.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class WeatherCondition {
    SUNNY,
    CLOUDY,
    RAINY,
    SNOWY;

    companion object {
        fun fromNameOrNull(value: String?): WeatherCondition? =
            value?.let { v -> entries.find { it.name.equals(v, ignoreCase = true) } }
    }
}

@Serializable
enum class WindDirection(val degrees: Int) {
    N(0),
    NE(45),
    E(90),
    SE(135),
    S(180),
    SW(225),
    W(270),
    NW(315);

    companion object {
        fun normalizeDegrees(deg: Int): Int = ((deg % 360) + 360) % 360

        fun fromDegrees(deg: Int?): WindDirection? {
            if (deg == null) return null
            val norm = normalizeDegrees(deg)
            val sector = ((norm + 22) / 45) % 8
            return entries[sector]
        }
    }
}
