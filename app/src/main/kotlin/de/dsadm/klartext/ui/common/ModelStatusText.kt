package de.dsadm.klartext.ui.common

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.dsadm.klartext.R
import de.dsadm.klartext.stt.model.ModelStatus

/** One-line status of the speech model, used as row summary and screen headline. */
@Composable
fun modelStatusText(status: ModelStatus): String {
    val context = LocalContext.current
    return when (status) {
        ModelStatus.Checking -> stringResource(R.string.model_status_checking)
        ModelStatus.NotLoaded -> stringResource(R.string.model_status_not_loaded)
        is ModelStatus.Downloading -> stringResource(
            R.string.model_status_downloading,
            Formatter.formatShortFileSize(context, status.downloadedBytes),
            Formatter.formatShortFileSize(context, status.totalBytes),
        )
        ModelStatus.Verifying -> stringResource(R.string.model_status_verifying)
        ModelStatus.Ready -> stringResource(R.string.model_status_ready)
        is ModelStatus.Failed -> stringResource(
            when (status.reason) {
                ModelStatus.Reason.NO_STORAGE -> R.string.model_error_no_storage
                ModelStatus.Reason.NOT_ENOUGH_SPACE -> R.string.model_error_space
                ModelStatus.Reason.NETWORK -> R.string.model_error_network
                ModelStatus.Reason.CORRUPT -> R.string.model_error_corrupt
            },
        )
    }
}
