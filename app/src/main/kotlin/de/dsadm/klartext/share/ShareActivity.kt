package de.dsadm.klartext.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import dagger.hilt.android.AndroidEntryPoint
import de.dsadm.klartext.MainActivity
import de.dsadm.klartext.designsystem.KlartextTheme
import de.dsadm.klartext.ime.ui.AppTarget

/**
 * Share target for voice messages ("Teilen → Klartext"). The audio is read once through the
 * granted content URI and transcribed on the device; nothing is uploaded.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {
    private val viewModel: ShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        viewModel.start(sharedAudio(intent))
        setContent {
            KlartextTheme {
                Surface {
                    ShareScreen(
                        viewModel = viewModel,
                        onClose = ::finish,
                        onOpen = ::openApp,
                        onShareOn = ::shareOn,
                    )
                }
            }
        }
    }

    private fun openApp(target: AppTarget) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(AppTarget.EXTRA, target.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    private fun shareOn(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, null))
    }

    private companion object {
        fun sharedAudio(intent: Intent): Uri? {
            if (intent.action != Intent.ACTION_SEND) return null
            val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            return stream ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }
    }
}

