package de.dsadm.klartext.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val LightColors = lightColorScheme(
    primary = KlartextColors.Markergelb,
    onPrimary = KlartextColors.Tinte,
    background = KlartextColors.Papier,
    onBackground = KlartextColors.Tinte,
    surface = KlartextColors.Papier,
    onSurface = KlartextColors.Tinte,
)

private val DarkColors = darkColorScheme(
    primary = KlartextColors.Markergelb,
    onPrimary = KlartextColors.Tinte,
    background = KlartextColors.Tinte,
    onBackground = KlartextColors.Papier,
    surface = KlartextColors.Tinte,
    onSurface = KlartextColors.Papier,
)

@Composable
fun KlartextTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
