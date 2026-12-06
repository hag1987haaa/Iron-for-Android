package hag1987haaa.pebble.iron.pebble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import hag1987haaa.pebble.iron.AndroidDependencies

/**
 * Warms up AndroidDependencies / KmpDependencies immediately after an app update
 * (Google Play or adb install -r) so PebbleKit 2 commands from the watch wake
 * the companion cleanly without requiring a manual app launch first.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try {
            AndroidDependencies.initialize(context.applicationContext)
            Log.i("PackageReplacedReceiver", "Initialized dependencies after package update")
        } catch (e: Exception) {
            Log.e("PackageReplacedReceiver", "Failed to initialize after package update", e)
        }
    }
}
