package de.dsadm.klartext.core.crash

/**
 * Liest aus einem nativen Tombstone (Protobuf aus debuggerd, so wie ihn
 * ApplicationExitInfo.getTraceInputStream() ab Android 12 liefert) das Nötigste
 * für den Absturzbericht: Signal, Abbruchmeldung, Ursache und den Stack des
 * abgestürzten Threads.
 *
 * Feldnummern nach system/core/debuggerd/proto/tombstone.proto. Unbekannte Felder
 * werden übersprungen; ist die Datei kaputt, gibt es null statt eines Fehlers.
 */
object TombstoneSummary {
    const val MAX_FRAMES = 32

    fun read(bytes: ByteArray): String? = runCatching { summarize(bytes) }.getOrNull()

    private class Frame(val file: String, val function: String, val offset: Long, val relPc: Long)
    private class Thread(val id: Long, val name: String, val frames: List<Frame>)

    private fun summarize(bytes: ByteArray): String? {
        var tid = -1L
        var signal: String? = null
        var abort = ""
        var cause = ""
        val threads = mutableMapOf<Long, Thread>()
        // Ein abgeschnittener Tombstone (Größengrenze) behält, was bis zum Schnitt gelesen wurde.
        runCatching {
            Reader(bytes).forEachField { field, value ->
                when (field) {
                    6 -> tid = value.varint
                    10 -> signal = signal(value.bytes)
                    14 -> abort = value.string
                    15 -> if (cause.isEmpty()) cause = cause(value.bytes)
                    16 -> entry(value.bytes)?.let { threads[it.id] = it }
                }
            }
        }
        val thread = threads[tid] ?: threads.values.firstOrNull()
        if (signal == null && thread == null) return null
        return buildString {
            signal?.let { appendLine(it) }
            if (abort.isNotBlank()) appendLine("Abbruch: ${abort.trim()}")
            if (cause.isNotBlank()) appendLine("Ursache: ${cause.trim()}")
            thread?.let { t ->
                appendLine("Thread ${t.name.ifBlank { "?" }} (${t.id}):")
                t.frames.take(MAX_FRAMES).forEachIndexed { i, f ->
                    val where = if (f.function.isNotEmpty()) "${f.function}+${f.offset}" else "pc ${f.relPc.toString(16)}"
                    appendLine("  #%02d %s (%s)".format(i, f.file.substringAfterLast('/').ifEmpty { "?" }, where))
                }
                if (t.frames.size > MAX_FRAMES) appendLine("  … ${t.frames.size - MAX_FRAMES} weitere")
            }
        }.trimEnd()
    }

    private fun signal(bytes: ByteArray): String {
        var name = ""
        var codeName = ""
        var hasAddress = false
        var address = 0L
        Reader(bytes).forEachField { field, value ->
            when (field) {
                2 -> name = value.string
                4 -> codeName = value.string
                8 -> hasAddress = value.varint != 0L
                9 -> address = value.varint
            }
        }
        return buildString {
            append("Signal ").append(name.ifBlank { "?" })
            if (codeName.isNotBlank()) append(" (").append(codeName).append(')')
            if (hasAddress) append(", Adresse 0x").append(address.toULong().toString(16))
        }
    }

    private fun cause(bytes: ByteArray): String {
        var text = ""
        Reader(bytes).forEachField { field, value -> if (field == 1) text = value.string }
        return text
    }

    /** Ein Eintrag der map<uint32, Thread>: key = 1, value = 2. */
    private fun entry(bytes: ByteArray): Thread? {
        var thread: Thread? = null
        Reader(bytes).forEachField { field, value -> if (field == 2) thread = thread(value.bytes) }
        return thread
    }

    private fun thread(bytes: ByteArray): Thread {
        var id = 0L
        var name = ""
        val frames = mutableListOf<Frame>()
        Reader(bytes).forEachField { field, value ->
            when (field) {
                1 -> id = value.varint
                2 -> name = value.string
                4 -> frames += frame(value.bytes)
            }
        }
        return Thread(id, name, frames)
    }

    private fun frame(bytes: ByteArray): Frame {
        var relPc = 0L
        var function = ""
        var offset = 0L
        var file = ""
        Reader(bytes).forEachField { field, value ->
            when (field) {
                1 -> relPc = value.varint
                4 -> function = value.string
                5 -> offset = value.varint
                6 -> file = value.string
            }
        }
        return Frame(file, function, offset, relPc)
    }

    private class Value(val varint: Long, val bytes: ByteArray) {
        val string: String get() = bytes.decodeToString()
    }

    /** Ein minimaler Protobuf-Leser: Varint, 64 Bit, Länge+Bytes, 32 Bit. */
    private class Reader(private val data: ByteArray) {
        private var pos = 0

        fun forEachField(block: (Int, Value) -> Unit) {
            while (pos < data.size) {
                val key = varint()
                val field = (key ushr 3).toInt()
                require(field > 0)
                val value = when ((key and 7).toInt()) {
                    0 -> Value(varint(), EMPTY)
                    1 -> Value(fixed(8), EMPTY)
                    2 -> {
                        val length = varint()
                        require(length >= 0 && length <= data.size - pos)
                        val bytes = data.copyOfRange(pos, pos + length.toInt())
                        pos += length.toInt()
                        Value(0, bytes)
                    }
                    5 -> Value(fixed(4), EMPTY)
                    else -> throw IllegalArgumentException("Wire-Typ")
                }
                block(field, value)
            }
        }

        private fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(pos < data.size && shift < 64)
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }

        private fun fixed(size: Int): Long {
            require(size <= data.size - pos)
            var result = 0L
            for (i in 0 until size) result = result or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
            pos += size
            return result
        }

        companion object {
            val EMPTY = ByteArray(0)
        }
    }
}
