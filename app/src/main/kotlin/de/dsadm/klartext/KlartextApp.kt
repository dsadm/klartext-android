package de.dsadm.klartext

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import de.dsadm.klartext.data.CrashLog

@HiltAndroidApp
class KlartextApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Same process for app and keyboard: this also catches keyboard crashes.
        CrashLog(this).install()
    }
}
