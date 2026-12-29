package com.chs.memoboard

import java.text.Normalizer
import java.util.UUID

/** One list of names. The Mac app reads and writes the same JSON. */
data class WordList(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Default",
    val text: String = "",
    /** Last edit in milliseconds since 1970; 0 for the untouched starting list, which is never sent. */
    val updated: Long = 0,
    val deleted: Boolean = false,
) {
    companion object {
        /** The newer edit of each list wins. There is always at least one list left to use. */
        fun merge(a: List<WordList>, b: List<WordList>): List<WordList> {
            val out = a.toMutableList()
            for (r in b) {
                val i = out.indexOfFirst { it.id == r.id }
                if (i < 0) out += r else if (r.updated > out[i].updated) out[i] = r
            }
            if (out.any { !it.deleted && it.updated > 0 }) out.removeAll { it.updated == 0L }
            if (out.none { !it.deleted }) out += WordList()
            return out
        }
    }
}

/**
 * The names in a list, one per line:
 *   서연우
 *   서연우 = 서여누, 서연호     (after "=": spellings often misheard, turned into 서연우 afterwards)
 */
class WordBook(text: String) {
    val terms: List<String>
    private val fixes = HashMap<String, String>()

    init {
        val found = LinkedHashSet<String>()
        for (line in text.lines()) {
            val term = line.substringBefore('=').trim()
            if (term.isEmpty()) continue
            found += term
            // A single letter would also change it inside ordinary words.
            for (w in line.substringAfter('=', "").split(',').map { it.trim() }) if (w.length >= 2 && w != term) fixes[w] = term
        }
        terms = found.toList()
    }

    /** Correct names are matched too and left alone, so a fix for "서연" does not turn "서연우" into "서연우우". */
    fun corrected(text: String): String {
        if (fixes.isEmpty()) return text
        val words = (fixes.keys + terms).sortedByDescending { it.length }
        return Regex(words.joinToString("|") { Regex.escape(it) })
            .replace(Normalizer.normalize(text, Normalizer.Form.NFC)) { m -> fixes[m.value] ?: m.value }
    }
}
