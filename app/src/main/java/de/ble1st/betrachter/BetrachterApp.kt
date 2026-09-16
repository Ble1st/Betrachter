package de.ble1st.betrachter

import android.app.Application
import de.ble1st.betrachter.data.RecentFilesStore

class BetrachterApp : Application() {
    val recentFilesStore by lazy { RecentFilesStore(this) }
}
