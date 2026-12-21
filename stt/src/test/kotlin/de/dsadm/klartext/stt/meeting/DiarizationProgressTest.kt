package de.dsadm.klartext.stt.meeting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DiarizationProgressTest {

    /** sherpa-onnx finds the callback with GetMethodID(cls, "invoke", "(IIJ)Ljava/lang/Integer;"). */
    @Test
    fun `has the typed invoke method native code looks up`() {
        val method = DiarizationProgress::class.java.getDeclaredMethod(
            "invoke", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Long::class.javaPrimitiveType,
        )
        assertEquals(Integer::class.java, method.returnType)
    }

    @Test
    fun `reports progress and returns zero`() {
        var seen: Pair<Int, Int>? = null
        val progress = DiarizationProgress { done, total -> seen = done to total }
        assertEquals(0, progress(3, 10, 0L))
        assertEquals(3 to 10, seen)
    }
}
