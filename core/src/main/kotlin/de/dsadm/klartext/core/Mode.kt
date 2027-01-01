package de.dsadm.klartext.core

import kotlinx.serialization.Serializable
import java.util.UUID

/** Ein Modus: einer der vier eingebauten oder ein eigener des Nutzers. Nur [WOERTLICH] läuft ohne Anbieter. */
sealed interface Mode {
    /** Permanent. Settings, history and kept dictations store this and nothing else about the mode's kind. */
    val id: String
    val needsProvider: Boolean

    /** The enum names are the stored ids since version 0.1; never rename them. */
    enum class BuiltIn(override val needsProvider: Boolean) : Mode {
        WOERTLICH(needsProvider = false),
        SAUBER(needsProvider = true),
        GELASSEN(needsProvider = true),
        LOCKER(needsProvider = true),
        ;

        override val id: String get() = name
    }

    /** A mode the user made: [instruction] tells the Anbieter what to do with the dictation. */
    @Serializable
    data class Custom(override val id: String, val name: String, val instruction: String) : Mode {
        override val needsProvider: Boolean get() = true

        companion object {
            fun new(name: String, instruction: String) =
                Custom("custom-${UUID.randomUUID()}", name.trim(), instruction.trim())
        }
    }

    companion object {
        val WOERTLICH: BuiltIn get() = BuiltIn.WOERTLICH
        val SAUBER: BuiltIn get() = BuiltIn.SAUBER
        val GELASSEN: BuiltIn get() = BuiltIn.GELASSEN
        val LOCKER: BuiltIn get() = BuiltIn.LOCKER

        val builtIn: List<Mode> get() = BuiltIn.entries

        /** The mode a stored [id] stands for, or null when it is unknown, e.g. a deleted own mode. */
        fun find(id: String?, custom: List<Custom>): Mode? =
            BuiltIn.entries.firstOrNull { it.id == id } ?: custom.firstOrNull { it.id == id }
    }
}
