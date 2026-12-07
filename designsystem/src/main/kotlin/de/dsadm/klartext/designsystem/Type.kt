package de.dsadm.klartext.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Fredoka: Titel, Logo, Status. */
val Fredoka = FontFamily(
    Font(R.font.fredoka_semibold, FontWeight.SemiBold),
    Font(R.font.fredoka_bold, FontWeight.Bold),
)

/** Nunito: Fließtext und Bedienelemente. */
val Nunito = FontFamily(
    Font(R.font.nunito_regular, FontWeight.Normal),
    Font(R.font.nunito_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_bold, FontWeight.Bold),
)

private val base = Typography()

private fun TextStyle.fredoka(weight: FontWeight = FontWeight.SemiBold) = copy(fontFamily = Fredoka, fontWeight = weight)
private fun TextStyle.nunito(weight: FontWeight = FontWeight.Normal) = copy(fontFamily = Nunito, fontWeight = weight)

val KlartextTypography = Typography(
    displayLarge = base.displayLarge.fredoka(FontWeight.Bold),
    displayMedium = base.displayMedium.fredoka(FontWeight.Bold),
    displaySmall = base.displaySmall.fredoka(FontWeight.Bold),
    headlineLarge = base.headlineLarge.fredoka(),
    headlineMedium = base.headlineMedium.fredoka(),
    headlineSmall = base.headlineSmall.fredoka(),
    titleLarge = base.titleLarge.fredoka(),
    titleMedium = base.titleMedium.fredoka(),
    titleSmall = base.titleSmall.fredoka(),
    bodyLarge = base.bodyLarge.nunito(),
    bodyMedium = base.bodyMedium.nunito(),
    bodySmall = base.bodySmall.nunito(),
    labelLarge = base.labelLarge.nunito(FontWeight.Bold),
    labelMedium = base.labelMedium.nunito(FontWeight.SemiBold),
    labelSmall = base.labelSmall.nunito(FontWeight.SemiBold).copy(fontSize = 12.sp),
)
