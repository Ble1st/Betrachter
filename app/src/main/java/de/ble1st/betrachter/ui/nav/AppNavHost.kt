package de.ble1st.betrachter.ui.nav

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.ble1st.betrachter.ui.recent.RecentFilesScreen
import de.ble1st.betrachter.ui.viewer.PdfViewerScreen

private object Routes {
    const val RECENT = "recent"
    const val VIEWER = "viewer"
}

/**
 * Die zu öffnende Uri wird bewusst NICHT als String-Routenargument durch Navigation-Compose
 * geschickt: Navigation dekodiert Pfadsegmente automatisch, und eine content://-Uri aus dem
 * Dokumenten-Picker kann selbst prozentkodierte Zeichen enthalten (z. B. ein Doppelpunkt in der
 * Dokument-ID als "%3A"). Ein zweiter, eigener Dekodierschritt darauf entkodiert diese doppelt und
 * verändert die Uri minimal – die Leseberechtigung des Systems ist aber an die exakte Uri-Zeichen-
 * kette gebunden, wodurch eine so „reparierte" Uri plötzlich als nicht autorisiert gilt. Deshalb
 * bleibt die Uri als Compose-State im Speicher und wandert nicht durch die Routenzeichenkette.
 */
@Composable
fun AppNavHost(requestedUri: Uri?, onRequestedUriConsumed: () -> Unit) {
    val navController = rememberNavController()
    var activeUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(requestedUri) {
        if (requestedUri != null) {
            activeUri = requestedUri
            navController.navigate(Routes.VIEWER) {
                launchSingleTop = true
            }
            onRequestedUriConsumed()
        }
    }

    NavHost(navController = navController, startDestination = Routes.RECENT) {
        composable(Routes.RECENT) {
            RecentFilesScreen(
                onOpen = { uri ->
                    activeUri = uri
                    navController.navigate(Routes.VIEWER)
                },
            )
        }
        composable(Routes.VIEWER) {
            val uri = activeUri
            if (uri != null) {
                PdfViewerScreen(uri = uri, onBack = { navController.popBackStack() })
            }
        }
    }
}
