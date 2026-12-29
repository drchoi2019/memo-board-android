package com.chs.memoboard

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

/** A model that turns a passage into sound, from -1 to 1. */
interface SpeechEngine : AutoCloseable {
    val sampleRate: Int
    fun speak(text: String, voice: String): FloatArray
}

/** Sentences, put together up to the limit but never across lines. */
fun passages(text: String, max: Int): List<String> {
    val out = mutableListOf<String>()
    val sentences = BreakIterator.getSentenceInstance(Locale.KOREAN)
    // Text from a Mac may hold Korean letters taken apart.
    for (line in Normalizer.normalize(text, Normalizer.Form.NFC).split('\n')) {
        val buf = StringBuilder()
        fun flush() { if (buf.any { it.isLetterOrDigit() }) out += buf.toString(); buf.clear() }
        sentences.setText(line)
        var start = sentences.first()
        var end = sentences.next()
        while (end != BreakIterator.DONE) {
            var s = line.substring(start, end).trim()
            while (s.length > max) {
                flush()
                val space = s.lastIndexOf(' ', max)
                val cut = if (space > 0) space else max
                buf.append(s, 0, cut)
                flush()
                s = s.substring(cut).trim()
            }
            if (buf.length + s.length + 1 > max) flush()
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(s)
            start = end
            end = sentences.next()
        }
        flush()
    }
    return out
}
