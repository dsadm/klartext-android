package de.dsadm.klartext.ime

import android.text.InputType

/** Decides from an editor's `inputType` whether Klartext may dictate into it. */
object FieldPolicy {
    private val textPasswordVariations = setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
    )

    /** Password fields are never dictated, whatever their class. */
    fun allowsDictation(inputType: Int): Boolean {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val isPassword = when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> variation in textPasswordVariations
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
        return !isPassword
    }

    /** Chats, notes and mails; search, address and form fields are single-line. */
    fun isMultiLine(inputType: Int): Boolean =
        inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
}
