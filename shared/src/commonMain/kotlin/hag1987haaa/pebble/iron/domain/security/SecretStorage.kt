package hag1987haaa.pebble.iron.domain.security

/**
 * Platform-backed secure key-value storage for user-supplied credentials (BYOK).
 * - Android: backed by AndroidKeyStore (AES/GCM/NoPadding).
 * - iOS (future): backed by Keychain Services.
 *
 * Values stored here are strictly device-local and must NEVER be included in backups or logs.
 */
interface SecretStorage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
    fun delete(key: String) {
        put(key, null)
    }
    fun hasKey(key: String): Boolean = !get(key).isNullOrBlank()
}

object SecretKeys {
    const val INTERVALS_ICU_API_KEY = "intervals_icu_api_key"
}
