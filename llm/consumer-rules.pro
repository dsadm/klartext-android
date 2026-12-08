# The JNI symbols in klartext_llm.cpp are derived from these names (Java_de_dsadm_klartext_llm_LlamaBridge_*),
# so R8 must neither rename nor remove the bridge or its native methods.
-keep class de.dsadm.klartext.llm.LlamaBridge {
    native <methods>;
    public static final de.dsadm.klartext.llm.LlamaBridge INSTANCE;
}
