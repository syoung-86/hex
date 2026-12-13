package anomaly.hex.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import anomaly.hex.android.ui.CommandScreen
import anomaly.hex.android.ui.HexTheme

/**
 * Launched by "Hex Ask" (the app drawer or Quick Tap). One utterance, sent to
 * the configured OpenCode address, and the answer shown. It is a separate
 * activity so the intent is explicit: dictation and local commands never reach
 * the network.
 */
class AskActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HexTheme {
                CommandScreen(onClose = { finish() }, askOpenCode = true)
            }
        }
    }
}
