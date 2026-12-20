package de.dsadm.klartext.ui.labor

import android.content.Context
import android.os.Build
import android.os.Debug
import de.dsadm.klartext.llm.GemmaOnDevice
import de.dsadm.klartext.llm.LocalLlm
import de.dsadm.klartext.llm.model.LlmModelStore
import de.dsadm.klartext.llm.model.LlmModels

/** Everything Android-specific the lab needs, so its ViewModel stays free of Context and system calls. */
class LaborUmgebung(
    val stores: List<LlmModelStore>,
    /** Device and Android version for the report, e.g. "Google Pixel 10 Pro XL · Android 17". */
    val geraet: String,
    /** The app process's proportional set size (PSS) in bytes, model memory included. */
    val pssBytes: () -> Long,
    val neuesModell: () -> LocalLlm,
    /** Frees the provider's model first, so two copies never fill the memory. */
    val anbieterFreigeben: suspend () -> Unit = {},
) {
    companion object {
        fun android(context: Context, gemma: GemmaOnDevice) = LaborUmgebung(
            // 4B is the provider's model: share its store, so both always agree on download and status.
            stores = LlmModels.all.map { if (it == gemma.store.model) gemma.store else LlmModelStore(context, it) },
            // The app version first: reports from different builds must not be mixed up.
            geraet = "${appVersion(context)} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            pssBytes = {
                val info = Debug.MemoryInfo()
                Debug.getMemoryInfo(info)
                info.totalPss * 1024L
            },
            neuesModell = { LocalLlm() },
            anbieterFreigeben = gemma::release,
        )

        private fun appVersion(context: Context): String =
            "Version " + context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }
}
