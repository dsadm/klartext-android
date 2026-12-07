package de.dsadm.klartext.core

/** Die vier Diktier-Modi. Nur [WOERTLICH] läuft ohne Anbieter. */
enum class Mode(val needsProvider: Boolean) {
    WOERTLICH(needsProvider = false),
    SAUBER(needsProvider = true),
    GELASSEN(needsProvider = true),
    LOCKER(needsProvider = true),
}
