package de.ble1st.betrachter.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Amber80 = Color(0xFFF0D9A8)
private val Amber40 = Color(0xFF5C4300)
private val Ink90 = Color(0xFFF6F1E7)
private val Ink10 = Color(0xFF1C1710)

private val LightColors = lightColorScheme(
    primary = Color(0xFF8A5F00),
    onPrimary = Color.White,
    primaryContainer = Amber80,
    onPrimaryContainer = Color(0xFF291A00),
    secondary = Color(0xFF5D5240),
    background = Ink90,
    surface = Ink90,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE0BB6E),
    onPrimary = Amber40,
    primaryContainer = Color(0xFF7A5900),
    onPrimaryContainer = Amber80,
    secondary = Color(0xFFCBBFA3),
    background = Ink10,
    surface = Ink10,
)

/** MaterialExpressiveTheme ist in material3 1.4.0 intern (gleiche Begründung wie in
 * Nachrichten/Galerie/Dateimanager), daher wird der Expressive-Look über großzügigere
 * Ecken-Radien auf Basis der öffentlichen MaterialTheme-Composable nachgebildet. */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun BetrachterTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        content = content,
    )
}
