package de.dsadm.klartext.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModeTest {
    @Test
    fun `only Woertlich works without a provider`() {
        assertEquals(listOf(Mode.WOERTLICH), Mode.entries.filterNot { it.needsProvider })
    }
}
