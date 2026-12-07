package de.dsadm.klartext.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Rund und verspielt: Karten 28 dp, Chips 20 dp, Tasten 14 dp, Pillen voll rund. */
object KlartextShapes {
    val Karte = RoundedCornerShape(28.dp)
    val Chip = RoundedCornerShape(20.dp)
    val Taste = RoundedCornerShape(14.dp)
    val Pille = RoundedCornerShape(percent = 50)
    val TastaturOben = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

internal val KlartextMaterialShapes = Shapes(
    extraSmall = KlartextShapes.Taste,
    small = KlartextShapes.Taste,
    medium = KlartextShapes.Chip,
    large = KlartextShapes.Karte,
    extraLarge = KlartextShapes.Karte,
)
