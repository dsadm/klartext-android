package de.dsadm.klartext.ime

/** The text field the keyboard is open in. A new object for every field, a restart included. */
interface Field {
    /** The app the field belongs to, for its Modus. */
    val app: String?

    /** The editor's `inputType`, for [FieldPolicy]. */
    val inputType: Int

    fun textBefore(max: Int): String
    fun textAfter(max: Int): String
    fun insert(text: String)
}
