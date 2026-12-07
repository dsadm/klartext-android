package de.dsadm.klartext.designsystem

import androidx.compose.ui.graphics.Color

/** Markenfarben von Klartext. Text auf [Markergelb] ist immer [Tinte]. */
object KlartextColors {
    val Tinte = Color(0xFF111114)
    val Papier = Color(0xFFF6F5F0)
    val Markergelb = Color(0xFFFFE14D)
    val Signalblau = Color(0xFF2348FF)
    val GrauText = Color(0xFF55555C)
    val GrauTextDunkel = Color(0xFF3A3A40)
    val Taste = Color(0xFF2A2A30)

    /**
     * Nebentext auf Tinte. [GrauText] erreicht auf Tinte nur ~2,6:1; dieser hellere Ton
     * erreicht ~8:1 und erfüllt damit die Mindestvorgabe von 4,5:1.
     */
    val GrauAufTinte = Color(0xFFA9A9B0)

    /** Signalblau ist auf Tinte zu dunkel (~2,4:1); für Links und Fokus im Dark Mode. */
    val SignalblauHell = Color(0xFF8FA2FF)
}
