package de.dsadm.klartext.core.text

import java.io.FileNotFoundException
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Answers "is this a real word?" for the Wörterbuch, ignoring case.
 *
 * Keeps one 64-bit hash per word instead of the words: about 6 MB for the bundled list, where a
 * set of strings would take ten times that. Two words sharing a hash is too unlikely to matter.
 */
class WordList private constructor(private val sortedHashes: LongArray) {
    operator fun contains(word: String): Boolean = sortedHashes.binarySearch(hash(word)) >= 0

    companion object {
        private val bundledFiles = listOf("words-de.gz", "words-en.gz")

        fun of(words: Iterable<String>): WordList = Builder().apply { words.forEach(::add) }.build()

        /**
         * German and English with inflected forms, without most names; see THIRD_PARTY_NOTICES.md.
         * Reads and unpacks several megabytes, so never call it on the main thread.
         *
         * @throws java.io.IOException when a list is missing or damaged.
         */
        fun bundled(): WordList {
            val builder = Builder()
            for (file in bundledFiles) {
                val stream = WordList::class.java.getResourceAsStream("/de/dsadm/klartext/core/text/$file")
                    ?: throw FileNotFoundException(file)
                stream.use { GZIPInputStream(it).bufferedReader().forEachLine(builder::add) }
            }
            return builder.build()
        }

        /** FNV-1a over the lowercased, composed (NFC) word. */
        private fun hash(word: String): Long {
            val lowercase = word.lowercase(Locale.ROOT)
            val composed = if (lowercase.all { it.code < 128 }) lowercase else Normalizer.normalize(lowercase, Normalizer.Form.NFC)
            var hash = -0x340d631b7bdddcdbL
            for (character in composed) hash = (hash xor character.code.toLong()) * 0x100000001b3L
            return hash
        }
    }

    private class Builder {
        private var hashes = LongArray(1024)
        private var size = 0

        fun add(word: String) {
            if (size == hashes.size) hashes = hashes.copyOf(size * 2)
            hashes[size++] = hash(word)
        }

        fun build(): WordList = WordList(hashes.copyOf(size).apply { sort() })
    }
}
