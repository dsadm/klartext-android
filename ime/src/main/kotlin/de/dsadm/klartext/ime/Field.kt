package de.dsadm.klartext.ime

/** The text field the keyboard is open in. A new object for every field, a restart included. */
interface Field {
    /** The app the field belongs to, for its Modus. */
    val app: String?

    /** The editor's `inputType`, for [FieldPolicy]. */
    val inputType: Int

    /** The text before the cursor or selection; null when the app does not let us read it. */
    fun textBefore(max: Int): String?

    /** The text after the cursor or selection; null when the app does not let us read it. */
    fun textAfter(max: Int): String?

    /** Text is selected, which the dictation replaces. */
    val hasSelection: Boolean

    fun insert(text: String)
}
