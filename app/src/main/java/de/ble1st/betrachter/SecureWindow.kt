package de.ble1st.betrachter

import android.app.Activity
import android.view.WindowManager

/**
 * Sperrt Screenshots, Bildschirmaufnahmen und die Vorschau in „Zuletzt verwendet" – geöffnete
 * Dokumente sollen dort nicht als Bild zurückbleiben. Nur im Release-Build: Debug-Builds bleiben
 * für UX-/UI-Screenshots aufnehmbar, ohne dass der Schutz vor einem Release von Hand wieder
 * einkommentiert werden muss (siehe SECURITY_NOTICE_FLAG_SECURE.txt im Suite-Ordner).
 */
fun Activity.applySecureWindow() {
    if (BuildConfig.DEBUG) return
    window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
}
