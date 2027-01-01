package de.dsadm.klartext.llm.labor

import de.dsadm.klartext.core.Mode
import de.dsadm.klartext.llm.Completion
import java.util.Locale

/** A fixed dictation the lab rewrites in every mode, so runs stay comparable across models and builds. */
data class LaborSample(val id: String, val title: String, val transcript: String)

object LaborSamples {
    val kurz = LaborSample(
        id = "kurz",
        title = "Kurz",
        transcript = "ja hallo ich bin in zehn minuten da kannst du bitte schon mal die unterlagen ausdrucken danke",
    )

    val absatz = LaborSample(
        id = "absatz",
        title = "Absatz",
        transcript = "also wegen dem meeting morgen ich hab mir das nochmal angeschaut und ich glaube wir sollten " +
            "zuerst über das budget reden weil das ja noch nicht final ist und dann ähm über den zeitplan für " +
            "den relaunch der webseite der ist ja eigentlich für ende märz geplant aber das wird knapp wenn die " +
            "agentur die entwürfe erst nächste woche schickt und dann sollten wir noch klären wer die texte " +
            "schreibt weil das letztes mal total untergegangen ist und am ende keiner zuständig war also " +
            "vielleicht kannst du das kurz in die agenda aufnehmen",
    )

    val wutrede = LaborSample(
        id = "wutrede",
        title = "Wutrede",
        transcript = "ich fass es echt nicht jetzt ist die lieferung schon wieder zu spät das ist das dritte mal " +
            "diesen monat und jedes mal heißt es morgen kommt sie ganz sicher und dann kommt wieder nichts ich hab " +
            "dem kunden schon zweimal was versprochen und steh jetzt komplett blöd da ich erwarte dass sich das " +
            "jetzt sofort jemand anschaut und mir bis heute abend sagt wann die ware wirklich kommt sonst können " +
            "wir uns die zusammenarbeit echt sparen",
    )

    val all = listOf(kurz, absatz, wutrede)

    /** Modes the lab runs on each sample. */
    val modes = listOf(Mode.SAUBER, Mode.GELASSEN, Mode.LOCKER)
}

/** What happened to one sample in one mode. */
data class LaborRun(
    val sample: LaborSample,
    val mode: Mode,
    /** The rewritten text after guards and filters; null when the rewrite was rejected or failed. */
    val output: String?,
    /** What the model actually answered, also when the guards rejected it. */
    val completion: Completion?,
    /** The app's PSS right after the run, in bytes. */
    val pssBytes: Long,
)

/** One model's lab session. */
data class LaborSession(
    val modelName: String,
    val backend: String,
    val threads: Int,
    val contextSize: Int,
    val loadMillis: Long,
    /** PSS right after loading, in bytes. */
    val pssAfterLoadBytes: Long,
    val runs: List<LaborRun>,
)

/** Plain text of all results, for copying into a message or an issue. */
object LaborReport {
    fun format(device: String, sessions: List<LaborSession>): String = buildString {
        appendLine("Klartext Labor · $device")
        for (session in sessions) {
            appendLine()
            appendLine("== ${session.modelName} ==")
            appendLine(
                "Backend ${session.backend} · ${session.threads} Threads · Kontext ${session.contextSize} · " +
                    "Laden ${seconds(session.loadMillis)} · Speicher nach Laden ${megabytes(session.pssAfterLoadBytes)}",
            )
            for (run in session.runs) {
                appendLine()
                appendLine("[${run.sample.title} · ${modeName(run.mode)}]")
                appendLine(metrics(run))
                when {
                    run.output != null -> appendLine(run.output)
                    run.completion != null -> {
                        appendLine("Abgelehnt (${run.completion.stopReason}). Rohantwort:")
                        appendLine(run.completion.text.trim())
                    }
                    else -> appendLine("Fehlgeschlagen, keine Antwort.")
                }
            }
        }
    }.trimEnd() + "\n"

    /** One line of numbers for a run, as shown on the screen too. */
    fun metrics(run: LaborRun): String {
        val c = run.completion ?: return "Speicher ${megabytes(run.pssBytes)}"
        val speed = c.tokensPerSecond?.let { String.format(Locale.ROOT, "%.1f Token/s", it) } ?: "– Token/s"
        return "erstes Token ${seconds(c.firstTokenMillis)} · $speed · gesamt ${seconds(c.totalMillis)} · " +
            "Token ${c.promptTokens} rein (${c.cachedTokens} wiederverwendet)/${c.generatedTokens} raus · Speicher ${megabytes(run.pssBytes)}"
    }

    fun seconds(millis: Long): String = String.format(Locale.ROOT, "%.2f s", millis / 1000.0)

    fun megabytes(bytes: Long): String = "${bytes / (1024 * 1024)} MB"

    private fun modeName(mode: Mode) = when (mode) {
        Mode.BuiltIn.WOERTLICH -> "Wörtlich"
        Mode.BuiltIn.SAUBER -> "Sauber"
        Mode.BuiltIn.GELASSEN -> "Gelassen"
        Mode.BuiltIn.LOCKER -> "Locker"
        is Mode.Custom -> mode.name
    }
}
