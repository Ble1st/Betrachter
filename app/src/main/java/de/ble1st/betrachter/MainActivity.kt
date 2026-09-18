package de.ble1st.betrachter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.betrachter.ui.recent.RecentFilesScreen
import de.ble1st.betrachter.ui.theme.BetrachterTheme

import android.view.WindowManager

/** Startbildschirm mit dem Verlauf. Dokumente öffnen sich immer in einer eigenen [ViewerActivity]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent {
            BetrachterTheme {
                RecentFilesScreen(onOpen = { uri -> startActivity(ViewerActivity.intentFor(this, uri)) })
            }
        }
    }
}
