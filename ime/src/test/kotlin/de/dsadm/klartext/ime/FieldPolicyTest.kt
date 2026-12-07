package de.dsadm.klartext.ime

import android.text.InputType.TYPE_CLASS_NUMBER
import android.text.InputType.TYPE_CLASS_TEXT
import android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
import android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
import android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
import android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class FieldPolicyTest {
    @ParameterizedTest
    @ValueSource(
        ints = [
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_WEB_PASSWORD,
            TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,
        ],
    )
    fun `password fields are never dictated`(inputType: Int) {
        assertFalse(FieldPolicy.allowsDictation(inputType))
    }

    @ParameterizedTest
    @ValueSource(
        ints = [
            TYPE_CLASS_TEXT,
            TYPE_CLASS_TEXT or TYPE_TEXT_FLAG_MULTI_LINE,
            TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            TYPE_CLASS_NUMBER,
        ],
    )
    fun `ordinary fields can be dictated`(inputType: Int) {
        assertTrue(FieldPolicy.allowsDictation(inputType))
    }
}
