package com.chs.memoboard

/**
 * The Korean model has no sign for about half of the common syllables (잤, 옅, 쉼). This writes those with syllables
 * it has and that sound the same or close: 옅은 as 여튼, 잤다 as 자따.
 */
class KoreanRespelling(private val known: Set<Char>) {
    fun apply(text: String): String {
        val s = StringBuilder(text)
        val out = StringBuilder()
        for (i in s.indices) {
            val c = s[i]
            if (c in known || !isSyllable(c)) { out.append(c); continue }
            val next = s.getOrNull(i + 1)?.takeIf(::isSyllable)
            val joined = next?.let { joinNext(c, it) }
            if (joined != null) {
                s.setCharAt(i + 1, joined.second)
                out.append(if (joined.first in known) joined.first.toString() else closest(joined.first))
            } else {
                out.append(closest(c))
            }
        }
        return out.toString()
    }

    /** Both syllables as they sound when the final consonant moves on or changes the next, or null when neither happens. */
    private fun joinNext(c: Char, next: Char): Pair<Char, Char>? {
        val final = FINALS[final(c)]
        val start = INITIALS[initial(next)]
        if (final == ' ' || final == 'ㅇ') return null
        fun result(left: Char, sound: Char) =
            syllable(initial(c), vowel(c), FINALS.indexOf(left)) to syllable(INITIALS.indexOf(sound), vowel(next), final(next))
        val pair = DOUBLE[final]
        if (start == 'ㅇ') {
            val left = pair?.get(0) ?: ' '
            var sound = pair?.get(1) ?: final
            if (sound == 'ㅎ') return if (left == ' ') result(' ', 'ㅇ') else result(' ', left)
            if (VOWELS[vowel(next)] == 'ㅣ') sound = when (sound) { 'ㄷ' -> 'ㅈ'; 'ㅌ' -> 'ㅊ'; else -> sound }
            return result(left, sound)
        }
        if (final in "ㅎㄶㅀ") {
            val strong = "ㅋㅌㅊ".getOrNull("ㄱㄷㅈ".indexOf(start)) ?: return null
            return result(pair?.get(0) ?: ' ', strong)
        }
        // 잤다: the t sound only makes the next consonant tense.
        val tense = "ㄲㄸㅃㅆㅉ".getOrNull("ㄱㄷㅂㅅㅈ".indexOf(start))
        if (final in "ㅅㅆㄷㅈㅊㅌ" && tense != null && !hasSameSound(c)) return result(' ', tense)
        return null
    }

    private fun hasSameSound(c: Char): Boolean =
        sameFinals(FINALS[final(c)]).any { syllable(initial(c), vowel(c), FINALS.indexOf(it)) in known }

    private fun closest(c: Char): String {
        var best = ""
        var bestCost = Int.MAX_VALUE
        val f = FINALS[final(c)]
        val finals = listOf(f to 0) + sameFinals(f).map { it to 1 }
        // 쉼 as 쉬음
        val tail = if (f == ' ') null else finals.map { syllable(INITIALS.indexOf('ㅇ'), VOWELS.indexOf('ㅡ'), FINALS.indexOf(it.first)) }.find { it in known }
        for ((i, iCost) in initials(INITIALS[initial(c)])) for ((v, vCost) in vowels(VOWELS[vowel(c)], i)) {
            fun offer(final: Char, tail: String, cost: Int) {
                val x = syllable(INITIALS.indexOf(i), VOWELS.indexOf(v), FINALS.indexOf(final))
                val all = iCost + vCost + cost
                if (x in known && all < bestCost) { best = x + tail; bestCost = all }
            }
            finals.forEach { (x, cost) -> offer(x, "", cost) }
            if (tail != null) offer(' ', tail.toString(), 2)
            if (f != ' ') offer(' ', "", 6)
        }
        return best
    }

    /** Without those holding an ㅎ, which would change the next consonant: 쌌다 is not 쌓다. */
    private fun sameFinals(f: Char): String = FINAL_GROUPS.find { f in it }.orEmpty().filter { it != f && it !in "ㅎㄶㅀ" }

    private fun initials(i: Char): List<Pair<Char, Int>> {
        val plain = "ㄱㄷㅂㅅㅈ".getOrNull("ㄲㄸㅃㅆㅉ".indexOf(i)) ?: "ㄱㄷㅂㅈ".getOrNull("ㅋㅌㅍㅊ".indexOf(i))
        return listOfNotNull(i to 0, plain?.let { it to 4 })
    }

    private fun vowels(v: Char, initial: Char): List<Pair<Char, Int>> {
        val out = mutableListOf(v to 0)
        VOWEL_GROUPS.find { v in it }?.forEach { if (it != v) out += it to 1 }
        val simple = "ㅏㅐㅓㅔㅏㅐㅔㅗㅓㅔㅣㅜㅣ".getOrNull("ㅑㅒㅕㅖㅘㅙㅚㅛㅝㅞㅟㅠㅢ".indexOf(v))
        if (simple != null) out += simple to when {
            initial in "ㅈㅉㅊ" && v in "ㅑㅒㅕㅖㅛㅠ" -> 0 // 쪄 sounds like 쩌
            initial != 'ㅇ' && v in "ㅖㅢ" -> 1
            else -> 3
        }
        return out
    }

    private companion object {
        const val INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        const val VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        const val FINALS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
        /** Finals that sound the same at the end of a word. */
        val FINAL_GROUPS = listOf("ㄱㄲㅋㄳㄺ", "ㅅㄷㅈㅊㅌㅆㅎ", "ㅂㅍㅄㄿ", "ㄴㄵㄶ", "ㄹㄼㄽㄾㅀ", "ㅁㄻ")
        val VOWEL_GROUPS = listOf("ㅐㅔ", "ㅒㅖ", "ㅙㅚㅞ")
        val DOUBLE = mapOf('ㄳ' to "ㄱㅆ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "ㄴㅎ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ",
            'ㄽ' to "ㄹㅆ", 'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "ㄹㅎ", 'ㅄ' to "ㅂㅆ")

        fun isSyllable(c: Char) = c in '가'..'힣'
        fun initial(c: Char) = (c - '가') / 588
        fun vowel(c: Char) = (c - '가') / 28 % 21
        fun final(c: Char) = (c - '가') % 28
        fun syllable(i: Int, v: Int, f: Int) = '가' + (i * 588 + v * 28 + f)
    }
}
