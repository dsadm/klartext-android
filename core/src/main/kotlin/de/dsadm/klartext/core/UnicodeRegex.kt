package de.dsadm.klartext.core

/**
 * Regexes whose `\b`, `\d`, `\s` and `\w` are Unicode-aware on every platform.
 *
 * The JVM (unit tests) needs the `(?U)` flag for that. Android's ICU-based regex engine is
 * Unicode-aware by default and rejects `(?U)` with a PatternSyntaxException. So never
 * write `(?U)` directly; build such patterns here.
 */
object UnicodeRegex {
    private val isAndroid = System.getProperty("java.vm.name") == "Dalvik"

    /** `(?U)` on the JVM, nothing on Android. */
    val FLAG: String = if (isAndroid) "" else "(?U)"

    operator fun invoke(pattern: String, options: Set<RegexOption> = emptySet()): Regex = Regex(FLAG + pattern, options)
}
