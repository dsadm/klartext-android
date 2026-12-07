# sherpa-onnx reads its Kotlin config classes field by field from native code (JNI).
# Its AAR ships no rules, so R8 must not rename or strip anything in it.
-keep class com.k2fsa.sherpa.onnx.** { *; }
