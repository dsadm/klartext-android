package de.dsadm.klartext.ime

import android.inputmethodservice.InputMethodService
import android.view.View
import android.widget.FrameLayout

/** Diktier-Tastatur. Die eigentliche Oberfläche folgt in Ticket 2. */
class KlartextImeService : InputMethodService() {
    override fun onCreateInputView(): View = FrameLayout(this).apply {
        setBackgroundColor(INK)
        minimumHeight = (240 * resources.displayMetrics.density).toInt()
    }

    private companion object {
        const val INK = 0xFF111114.toInt()
    }
}
