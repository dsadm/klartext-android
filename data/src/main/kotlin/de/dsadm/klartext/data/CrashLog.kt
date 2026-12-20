package de.dsadm.klartext.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import de.dsadm.klartext.core.crash.TombstoneSummary
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The last crash, kept only on this device so the user can copy it into a bug report.
 * Nothing is sent anywhere. Holds stack traces only, never dictated text or keys.
 */
class CrashLog(context: Context) : ErrorRecorder {
    private val app = context.applicationContext
    private val file = File(app.filesDir, "last_crash.txt")
    private val prefs by lazy { app.getSharedPreferences("crash_log", Context.MODE_PRIVATE) }

    /** Caught errors are written here, one after the other, so callers on the main thread never touch the disk. */
    private val writer by lazy {
        Executors.newSingleThreadExecutor { Thread(it, "CrashLog").apply { isDaemon = true } }
    }

    /** Catches uncaught exceptions in this process (app and keyboard), notes them, then lets Android handle them. */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Writing the note must never stop Android's own crash handling.
            try {
                write("Absturz im Thread ${thread.name}", error)
            } catch (_: Exception) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Notes an error the keyboard caught and survived. Returns at once; the note is written in the background. */
    override fun record(error: Throwable) {
        try {
            writer.execute {
                try {
                    write("Abgefangener Fehler", error)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
            // Losing a note is better than crashing over it.
        }
    }

    /** The last crash report, including what Android says about the last unexpected exit. Null when there is none. Call off the main thread. */
    fun read(): String? {
        val exit = lastExit()
        val trace = file.takeIf { it.isFile }?.readText()
        if (exit == null && trace == null) return null
        return listOfNotNull(header(), exit, trace).joinToString("\n\n")
    }

    /** Call off the main thread. */
    @Synchronized
    fun clear() {
        file.delete()
        prefs.edit().putLong(SEEN_EXIT, System.currentTimeMillis()).apply()
    }

    /** Newest first; keeps the last [KEEP] entries so a crash during teardown can't hide the one before it. */
    @Synchronized
    private fun write(title: String, error: Throwable) {
        val entry = "$title · ${now()}\n${error.stackTraceToString().take(MAX_CHARS)}"
        val older = file.takeIf { it.isFile }?.readText()?.split(SEPARATOR).orEmpty()
        file.writeText((listOf(entry) + older).take(KEEP).joinToString(SEPARATOR))
    }

    private fun header(): String {
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        return "Klartext $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · " +
            "${Build.SUPPORTED_ABIS.firstOrNull()} · RAM ${totalRamMb()} MB"
    }

    private fun lastExit(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val am = app.getSystemService(ActivityManager::class.java) ?: return null
        val seen = prefs.getLong(SEEN_EXIT, 0)
        val info = am.getHistoricalProcessExitReasons(app.packageName, 0, 10)
            .firstOrNull { it.timestamp > seen && it.reason in INTERESTING }
            ?: return null
        val reason = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH -> "Absturz (Java/Kotlin)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Absturz im nativen Code"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Vom System beendet: zu wenig Speicher"
            ApplicationExitInfo.REASON_ANR -> "Hing und wurde beendet (ANR)"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Vom System beendet: zu viele Ressourcen"
            ApplicationExitInfo.REASON_SIGNALED -> "Vom System beendet (Signal ${info.status})"
            else -> "Grund ${info.reason}"
        }
        return "Letztes Ende · ${format(info.timestamp)}\n$reason\nProzess: ${info.processName}\n" +
            "Speicher: PSS ${info.pss / 1024} MB, RSS ${info.rss / 1024} MB\n" +
            "Beschreibung: ${info.description ?: "–"}" +
            (details(info)?.let { "\n\n$it" } ?: "")
    }

    /** Ab Android 12: der Stack aus dem Tombstone bei nativen Abstürzen, der Hauptthread bei ANRs. */
    private fun details(info: ApplicationExitInfo): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            val bytes = info.traceInputStream?.use { readAtMost(it, MAX_TRACE_BYTES) } ?: return null
            when (info.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> TombstoneSummary.read(bytes)
                ApplicationExitInfo.REASON_ANR -> mainThread(bytes.decodeToString())
                else -> null
            }
        }.getOrNull()
    }

    private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() < limit) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** Der Block des Hauptthreads aus einem ANR-Trace, gekürzt. */
    private fun mainThread(trace: String): String? {
        val lines = trace.lines()
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }.takeIf { it >= 0 } ?: return null
        return lines.drop(start).takeWhile { it.isNotBlank() }.take(MAX_ANR_LINES).joinToString("\n")
    }

    private fun totalRamMb(): Long {
        val am = app.getSystemService(ActivityManager::class.java) ?: return 0
        return ActivityManager.MemoryInfo().also(am::getMemoryInfo).totalMem / (1024 * 1024)
    }

    private fun now() = format(System.currentTimeMillis())
    private fun format(millis: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(millis))

    private companion object {
        const val SEEN_EXIT = "seen_exit"
        const val MAX_CHARS = 8_000
        const val KEEP = 3
        const val MAX_TRACE_BYTES = 4 * 1024 * 1024
        const val MAX_ANR_LINES = 40
        const val SEPARATOR = "\n\n――――――――\n\n"
        val INTERESTING = setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_LOW_MEMORY,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            ApplicationExitInfo.REASON_SIGNALED,
        )
    }
}
