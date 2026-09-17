package de.ble1st.betrachter

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.ble1st.betrachter.ui.nav.AppNavHost
import de.ble1st.betrachter.ui.theme.BetrachterTheme

class MainActivity : ComponentActivity() {
    private var requestedUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedUri = uriFromIntent(intent)
        setContent {
            BetrachterTheme {
                AppNavHost(
                    requestedUri = requestedUri,
                    onRequestedUriConsumed = { requestedUri = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedUri = uriFromIntent(intent)
    }

    private fun uriFromIntent(intent: Intent?): Uri? {
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            else -> null
        } ?: return null

        // Laut Manifest ist nur content:// vorgesehen (Dokumenten-Picker/Teilen aus anderen Apps).
        // Andere Schemata (z. B. file://) explizit ablehnen, statt sie ungeprüft weiterzureichen.
        if (uri.scheme != "content") {
            Toast.makeText(this, getString(R.string.viewer_unsupported_scheme), Toast.LENGTH_LONG).show()
            return null
        }
        return uri
    }
}
