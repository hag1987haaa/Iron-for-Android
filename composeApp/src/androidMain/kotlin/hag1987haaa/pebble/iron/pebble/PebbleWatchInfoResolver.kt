package hag1987haaa.pebble.iron.pebble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import io.rebble.pebblekit2.client.DefaultPebbleInfoRetriever
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull

internal class PebbleWatchInfoResolver(
    private val context: Context,
    private val settings: AppSettings
) {
    suspend fun resolveAndSaveWatchInfo() {
        Log.d("PebbleWatchInfo", "Requesting watch info...")

        // 1. PebbleInfoRetriever (PebbleKit 2)
        try {
            val infoRetriever = DefaultPebbleInfoRetriever(context)
            val watchesList = infoRetriever.getConnectedWatches().firstOrNull()

            if (!watchesList.isNullOrEmpty()) {
                val watch = watchesList.first()
                Log.d("PebbleWatchInfo", "Found connected watch: $watch")

                val platformStr = try {
                    val field = watch.javaClass.getDeclaredField("platform")
                    field.isAccessible = true
                    field.get(watch)?.toString()
                } catch (_: Exception) { null }

                val watchName = try {
                    val field = watch.javaClass.getDeclaredField("name")
                    field.isAccessible = true
                    field.get(watch)?.toString()
                } catch (_: Exception) { "" }

                if (PebbleCommandService.lastConnectedWatch == null) {
                    try {
                        val idField = watch.javaClass.getDeclaredField("id")
                        idField.isAccessible = true
                        (idField.get(watch) as? WatchIdentifier)?.let {
                            PebbleCommandService.lastConnectedWatch = it
                            Log.i("PebbleWatchInfo", "Recovered lastConnectedWatch from retriever: $it")
                        }
                    } catch (_: Exception) {
                        try {
                            val idMethod = watch.javaClass.getMethod("getId")
                            (idMethod.invoke(watch) as? WatchIdentifier)?.let {
                                PebbleCommandService.lastConnectedWatch = it
                                Log.i("PebbleWatchInfo", "Recovered lastConnectedWatch via method: $it")
                            }
                        } catch (_: Exception) {}
                    }
                }

                if (platformStr != null || !watchName.isNullOrEmpty()) {
                    val identifiedModel = when {
                        platformStr?.contains("gabbro", ignoreCase = true) == true -> "Pebble Round 2"
                        platformStr?.contains("emery", ignoreCase = true) == true -> "Pebble Time 2"
                        platformStr?.contains("chalk", ignoreCase = true) == true -> "Pebble Time Round"
                        platformStr?.contains("diorite", ignoreCase = true) == true || platformStr?.contains("flint", ignoreCase = true) == true -> "Pebble 2"
                        platformStr?.contains("basalt", ignoreCase = true) == true -> "Pebble Time / Time Steel"
                        platformStr?.contains("aplite", ignoreCase = true) == true -> "Pebble Classic / Steel"
                        watchName?.contains("Round 2", ignoreCase = true) == true -> "Pebble Round 2"
                        else -> when {
                            watchName?.contains("Time 2", ignoreCase = true) == true -> "Pebble Time 2"
                            watchName?.contains("Round", ignoreCase = true) == true -> "Pebble Time Round"
                            watchName?.contains("Time", ignoreCase = true) == true -> "Pebble Time"
                            watchName?.contains("Pebble 2", ignoreCase = true) == true || watchName?.contains("Core 2", ignoreCase = true) == true -> "Pebble 2"
                            else -> "Pebble Watch (${platformStr ?: watchName})"
                        }
                    }

                    Log.i("PebbleWatchInfo", "Identified Model: $identifiedModel")
                    settings.pebblePlatform = identifiedModel
                    settings.save()
                    return
                }
            }
        } catch (e: Exception) {
            Log.w("PebbleWatchInfo", "InfoRetriever extraction failed: ${e.message}")
        }

        // 2. Content Provider fallback
        val pebblePackages = listOf("io.rebble.cobble", "com.getpebble.android", "coredevices.coreapp")
        for (pkg in pebblePackages) {
            val uris = listOf(
                Uri.parse("content://$pkg/connected_watch"),
                Uri.parse("content://$pkg.provider/connected_watch"),
                Uri.parse("content://$pkg.pebble/connected_watch")
            )

            for (uri in uris) {
                try {
                    val cursor = context.contentResolver.query(uri, null, null, null, null)
                    cursor?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIdx = c.getColumnIndex("name")
                            val modelIdx = c.getColumnIndex("model")
                            val platformIdx = c.getColumnIndex("platform")
                            val hwIdx = c.getColumnIndex("hardware")

                            val watchName = if (nameIdx != -1) c.getString(nameIdx) else ""
                            val modelId = when {
                                modelIdx != -1 -> c.getInt(modelIdx)
                                platformIdx != -1 -> c.getInt(platformIdx)
                                hwIdx != -1 -> c.getInt(hwIdx)
                                else -> -1
                            }

                            if (modelId != -1 || watchName.isNotEmpty()) {
                                val platformName = when (modelId) {
                                    1 -> "Pebble Classic / Steel"
                                    2 -> "Pebble Time / Time Steel"
                                    3 -> "Pebble Time Round"
                                    4 -> "Pebble 2"
                                    5 -> "Pebble Time 2"
                                    6 -> "Pebble Round 2"
                                    else -> when {
                                        watchName.contains("Round 2", ignoreCase = true) -> "Pebble Round 2"
                                        watchName.contains("Time Round", ignoreCase = true) || watchName.contains("Chalk", ignoreCase = true) -> "Pebble Time Round"
                                        watchName.contains("Time 2", ignoreCase = true) || watchName.contains("Emery", ignoreCase = true) -> "Pebble Time 2"
                                        watchName.contains("Time", ignoreCase = true) || watchName.contains("Basalt", ignoreCase = true) -> "Pebble Time / Time Steel"
                                        watchName.contains("Pebble 2", ignoreCase = true) || watchName.contains("Diorite", ignoreCase = true) -> "Pebble 2"
                                        watchName.contains("Classic", ignoreCase = true) || watchName.contains("Aplite", ignoreCase = true) -> "Pebble Classic / Steel"
                                        else -> if (watchName.isNotEmpty()) "Pebble Watch ($watchName)" else "Unknown Pebble"
                                    }
                                }

                                Log.i("PebbleWatchInfo", "Identified Platform via Provider: $platformName")
                                settings.pebblePlatform = platformName
                                settings.save()
                                return
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        // 3. Legacy Broadcast fallback
        try {
            val intent = Intent("com.getpebble.action.app.SEND_FW_VERSION")
            for (p in pebblePackages) {
                intent.setPackage(p)
                context.sendBroadcast(intent)
            }

            val filter = IntentFilter("com.getpebble.action.app.RECEIVE_FW_VERSION")
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent == null) return
                    val platform = intent.getIntExtra("platform", -1)
                    if (platform != -1) {
                        val platformName = when (platform) {
                            1 -> "Pebble Classic / Steel"
                            2 -> "Pebble Time / Time Steel"
                            3 -> "Pebble Time Round"
                            4 -> "Pebble 2"
                            5 -> "Pebble Time 2"
                            6 -> "Pebble Round 2"
                            else -> "Pebble Watch (ID: $platform)"
                        }
                        Log.i("PebbleWatchInfo", "Broadcast info received: $platformName")
                        settings.pebblePlatform = platformName
                        settings.save()
                        try { context.unregisterReceiver(this) } catch (_: Exception) {}
                    }
                }
            }

            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            delay(8000)
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        } catch (e: Exception) {
            Log.e("PebbleWatchInfo", "Broadcast request failed", e)
        }
    }
}
