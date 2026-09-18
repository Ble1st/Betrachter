package de.ble1st.betrachter

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.betrachter.ui.theme.BetrachterTheme
import de.ble1st.betrachter.ui.viewer.PdfViewerScreen

import android.view.WindowManager

/**
 * Zeigt genau ein Dokument. Per `documentLaunchMode="always"` (wie der GrapheneOS-PdfViewer)
 * bekommt jedes geöffnete Dokument eine eigene Activity-Instanz in einer eigenen Aufgabe. Damit
 * gibt es kein onNewIntent mehr, in dem ein zweites Dokument den Zustand des ersten übernehmen
 * müsste – genau dort lag vorher der Fehler „neues Dokument wird ignoriert".
 */
class ViewerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val uri = uriFromIntent(intent)
        if (uri == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            BetrachterTheme {
                PdfViewerScreen(uri = uri, onBack = { finish() })
            }
        }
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

        // Nur content:// (Dokumenten-Picker/Teilen aus anderen Apps). Andere Schemata (z. B.
        // file://) explizit ablehnen, statt sie ungeprüft weiterzureichen.
        if (uri.scheme != "content") {
            Toast.makeText(this, getString(R.string.viewer_unsupported_scheme), Toast.LENGTH_LONG).show()
            return null
        }
        return uri
    }

    companion object {
        /** Die Lese-Freigabe wird mitgegeben, damit auch nur für diese Sitzung freigegebene Dateien
         * (ohne dauerhafte Berechtigung) in der neuen Aufgabe lesbar bleiben. */
        fun intentFor(context: Context, uri: Uri): Intent =
            Intent(context, ViewerActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
