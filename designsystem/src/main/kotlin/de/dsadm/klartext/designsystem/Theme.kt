package de.dsadm.klartext.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import de.dsadm.klartext.designsystem.KlartextColors.GrauAufTinte
import de.dsadm.klartext.designsystem.KlartextColors.GrauText
import de.dsadm.klartext.designsystem.KlartextColors.Markergelb
import de.dsadm.klartext.designsystem.KlartextColors.Papier
import de.dsadm.klartext.designsystem.KlartextColors.Signalblau
import de.dsadm.klartext.designsystem.KlartextColors.SignalblauHell
import de.dsadm.klartext.designsystem.KlartextColors.Taste
import de.dsadm.klartext.designsystem.KlartextColors.Tinte
import androidx.compose.ui.graphics.Color

/*
 * Hell: Markergelb hat auf Papier nur ~1,3:1 Kontrast und taugt dort nicht als Rand oder
 * Symbol. Deshalb ist `primary` hell Tinte (z. B. Hauptknopf), und Gelb steckt als gefüllte
 * Fläche in `primaryContainer` – immer mit Tinte darauf (~15:1).
 * Dunkel: Gelb auf Tinte hat ~14:1 und ist direkt `primary`.
 * Signalblau nur für Links und Fokus (`tertiary`).
 */
private val LightColors = lightColorScheme(
    primary = Tinte,
    onPrimary = Papier,
    primaryContainer = Markergelb,
    onPrimaryContainer = Tinte,
    secondary = GrauText,
    onSecondary = Papier,
    secondaryContainer = Color(0xFFE9E7DF),
    onSecondaryContainer = Tinte,
    tertiary = Signalblau,
    onTertiary = Papier,
    background = Papier,
    onBackground = Tinte,
    surface = Papier,
    onSurface = Tinte,
    surfaceVariant = Color(0xFFECEAE2),
    onSurfaceVariant = KlartextColors.GrauTextDunkel,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFAF6),
    surfaceContainer = Color(0xFFF0EEE7),
    surfaceContainerHigh = Color(0xFFEAE8E0),
    surfaceContainerHighest = Color(0xFFE4E2DA),
    outline = GrauText,
    outlineVariant = Color(0xFFCFCDC5),
    error = Color(0xFFB3261E),
    onError = Papier,
)

private val DarkColors = darkColorScheme(
    primary = Markergelb,
    onPrimary = Tinte,
    primaryContainer = Markergelb,
    onPrimaryContainer = Tinte,
    secondary = GrauAufTinte,
    onSecondary = Tinte,
    secondaryContainer = Taste,
    onSecondaryContainer = Papier,
    tertiary = SignalblauHell,
    onTertiary = Tinte,
    background = Tinte,
    onBackground = Papier,
    surface = Tinte,
    onSurface = Papier,
    surfaceVariant = Taste,
    onSurfaceVariant = GrauAufTinte,
    surfaceContainerLowest = Color(0xFF0B0B0D),
    surfaceContainerLow = Color(0xFF18181C),
    surfaceContainer = Color(0xFF1E1E23),
    surfaceContainerHigh = Taste,
    surfaceContainerHighest = Color(0xFF34343B),
    outline = Color(0xFF7A7A82),
    outlineVariant = KlartextColors.GrauTextDunkel,
    error = Color(0xFFF2B8B5),
    onError = Tinte,
)

@Composable
fun KlartextTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = KlartextTypography,
        shapes = KlartextMaterialShapes,
        content = content,
    )
}
