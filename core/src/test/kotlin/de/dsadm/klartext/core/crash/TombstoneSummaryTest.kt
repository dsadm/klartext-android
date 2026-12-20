package de.dsadm.klartext.core.crash

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class TombstoneSummaryTest {
    // A tiny protobuf writer, enough to build tombstones the way debuggerd does.
    private class Proto {
        private val out = ByteArrayOutputStream()
        private fun varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }
        fun int(field: Int, value: Long) = apply { varint((field shl 3).toLong()); varint(value) }
        fun bytes(field: Int, value: ByteArray) = apply { varint(((field shl 3) or 2).toLong()); varint(value.size.toLong()); out.write(value) }
        fun string(field: Int, value: String) = bytes(field, value.toByteArray())
        fun message(field: Int, value: Proto) = bytes(field, value.toBytes())
        fun fixed64(field: Int, value: Long) = apply {
            varint(((field shl 3) or 1).toLong())
            repeat(8) { out.write(((value ushr (8 * it)) and 0xFF).toInt()) }
        }
        fun toBytes(): ByteArray = out.toByteArray()
    }

    private fun frame(function: String, offset: Long, file: String, relPc: Long) =
        Proto().int(1, relPc).int(2, relPc + 0x7000_0000).string(4, function).int(5, offset).string(6, file)

    private fun thread(id: Long, name: String, vararg frames: Proto) =
        Proto().int(1, id).string(2, name).apply { frames.forEach { message(4, it) } }

    private fun threadEntry(id: Long, thread: Proto) = Proto().int(1, id).message(2, thread)

    private fun tombstone(): ByteArray = Proto()
        .string(2, "google/pixel/10:17/XYZ")
        .int(5, 4242)
        .int(6, 4300)
        .message(10, Proto().int(1, 11).string(2, "SIGSEGV").int(3, 1).string(4, "SEGV_MAPERR").int(8, 1).int(9, 0x10))
        .string(14, "")
        .message(15, Proto().string(1, "null pointer dereference"))
        .message(16, threadEntry(4242, thread(4242, "main", frame("epoll_wait", 8, "/apex/libc.so", 0x100))))
        .message(
            16,
            threadEntry(
                4300,
                thread(
                    4300, "DefaultDispatch",
                    frame("llama_decode", 0x40, "/data/app/~~x/lib/arm64/libllama.so", 0x1234),
                    frame("Java_de_dsadm_klartext_llm_LlamaBridge_nativeComplete", 0x88, "/data/app/~~x/lib/arm64/libklartext_llm.so", 0x5678),
                    frame("", 0, "/apex/libart.so", 0x9abc),
                ),
            ),
        )
        .fixed64(30, 1234) // an unknown field of another wire type is skipped
        .toBytes()

    @Test
    fun `the crashing thread, signal and cause are read`() {
        val summary = TombstoneSummary.read(tombstone())!!
        assertEquals(
            """
            Signal SIGSEGV (SEGV_MAPERR), Adresse 0x10
            Ursache: null pointer dereference
            Thread DefaultDispatch (4300):
              #00 libllama.so (llama_decode+64)
              #01 libklartext_llm.so (Java_de_dsadm_klartext_llm_LlamaBridge_nativeComplete+136)
              #02 libart.so (pc 9abc)
            """.trimIndent(),
            summary,
        )
    }

    @Test
    fun `an abort message is part of the summary`() {
        val bytes = Proto()
            .int(6, 7)
            .message(10, Proto().string(2, "SIGABRT"))
            .string(14, "terminating due to uncaught exception")
            .message(16, threadEntry(7, thread(7, "llm", frame("abort", 4, "/apex/libc.so", 1))))
            .toBytes()
        val summary = TombstoneSummary.read(bytes)!!
        assertTrue(summary.startsWith("Signal SIGABRT\nAbbruch: terminating due to uncaught exception\nThread llm (7):"), summary)
    }

    @Test
    fun `long backtraces are cut`() {
        val frames = Array(40) { frame("f$it", 0, "/lib/libx.so", it.toLong()) }
        val bytes = Proto().int(6, 1).message(16, threadEntry(1, thread(1, "t", *frames))).toBytes()
        val lines = TombstoneSummary.read(bytes)!!.lines()
        assertEquals(1 + TombstoneSummary.MAX_FRAMES + 1, lines.size)
        assertEquals("  … 8 weitere", lines.last())
    }

    @Test
    fun `a tombstone cut after the threads still gives the stack`() {
        val whole = Proto()
            .int(6, 7)
            .message(10, Proto().string(2, "SIGSEGV"))
            .message(16, threadEntry(7, thread(7, "llm", frame("llama_decode", 1, "/lib/libllama.so", 1))))
            .bytes(18, ByteArray(500) { 1 })
            .toBytes()
        val summary = TombstoneSummary.read(whole.copyOf(whole.size - 100))!!
        assertTrue(summary.contains("libllama.so (llama_decode+1)"), summary)
    }

    @Test
    fun `garbage gives no summary instead of an error`() {
        assertNull(TombstoneSummary.read(byteArrayOf(0x7F, 0x7F, 0x7F, 0x01)))
        assertNull(TombstoneSummary.read(ByteArray(0)))
    }
}
