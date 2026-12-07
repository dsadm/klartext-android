package de.dsadm.klartext.ime

import android.inputmethodservice.InputMethodService
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.graphics.toArgb
import de.dsadm.klartext.designsystem.KlartextColors

/** Diktier-Tastatur. Die eigentliche Oberfläche folgt in Ticket 2. */
class KlartextImeService : InputMethodService() {
    override fun onCreateInputView(): View = FrameLayout(this).apply {
        setBackgroundColor(KlartextColors.Tinte.toArgb())
        minimumHeight = resources.getDimensionPixelSize(R.dimen.keyboard_min_height)
    }
}
