package de.dsadm.klartext.core

/** Picks the mode a text field opens in. */
object ModeSelection {
    /** The app's assigned mode, otherwise [default]. */
    fun forApp(packageName: String?, appModes: Map<String, Mode>, default: Mode): Mode =
        packageName?.let(appModes::get) ?: default
}
