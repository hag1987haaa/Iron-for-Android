package hag1987haaa.pebble.iron.domain.settings

/** App colour theme. AMOLED is a dark theme on true black, which turns OLED pixels off. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED;

    companion object {
        fun fromNameOrNull(name: String?): ThemeMode? = entries.find { it.name == name }
    }
}
