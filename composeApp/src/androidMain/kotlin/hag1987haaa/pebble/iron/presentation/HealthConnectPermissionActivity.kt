package hag1987haaa.pebble.iron.presentation

import hag1987haaa.pebble.iron.R
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Health Connect の権限説明を表示するActivity。
 * Android 14+ ではこのインテントフィルタを持つActivityの定義が必須です。
 */
class HealthConnectPermissionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val isPrivacyPolicy = intent.action == Intent.ACTION_VIEW
        
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            getString(if (isPrivacyPolicy) R.string.hc_privacy_policy_title else R.string.hc_rationale_title),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        if (isPrivacyPolicy) {
                            Text(getString(R.string.hc_privacy_policy_body))
                        } else {
                            Text(getString(R.string.hc_rationale_body))
                        }
                        
                        Spacer(modifier = Modifier.height(24.dp))
                        Button(onClick = { finish() }) {
                            Text(getString(R.string.hc_close))
                        }
                    }
                }
            }
        }
    }
}
