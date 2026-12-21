# sherpa-onnx reads its Kotlin config classes field by field from native code (JNI).
# Its AAR ships no rules, so R8 must not rename or strip anything in it.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# sherpa-onnx calls the diarization progress callback from native code by name and signature,
# GetMethodID(cls, "invoke", "(IIJ)Ljava/lang/Integer;"). Nothing calls that typed method from
# Java, so without this rule R8 removes it and the native lookup aborts the process.
-keep class de.dsadm.klartext.stt.meeting.DiarizationProgress {
    java.lang.Integer invoke(int, int, long);
}
