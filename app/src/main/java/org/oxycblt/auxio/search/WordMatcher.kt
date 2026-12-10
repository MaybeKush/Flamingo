/*
 * Copyright (c) 2026 Auxio Project
 * WordMatcher.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.search

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Scores how close a text is to the words of a query. Half of it is how many of them are in there,
 * the other half is if they come in the order they were typed. One search at a time.
 */
class WordMatcher(private val words: List<String>, private val typos: Boolean) {
    // How close each word got so far, and in the text being read right now
    private val __closest = FloatArray(words.size)
    private val __near = FloatArray(words.size)
    // Best run of words in order that ends on each word, and where in the text that was
    private val __runs = FloatArray(words.size)
    private val __ends = IntArray(words.size)
    // Where each word shows up next in the text, -1 if it doesn't anymore
    private val __next = IntArray(words.size)
    private val __edits = IntArray((words.maxOfOrNull { it.length } ?: 0) + MAX_EDITS + 2)
    private var __run = 0f
    private var __order = 0f

    /** Every word was found somewhere. */
    val complete: Boolean
        get() = __closest.all { it > 0f }

    val percent: Int
        get() {
            val score: Float = (__closest.sum() + __order) / (2 * words.size)
            return if (score > 0.9999f) 100 else (score * 100).roundToInt().coerceAtMost(99)
        }

    fun start() {
        __closest.fill(0f)
        __order = 0f
    }

    /** Adds another text, words split by single spaces. Order between texts is free. */
    fun read(text: String) {
        __near.fill(0f)
        __runs.fill(0f)
        __ends.fill(0)
        __run = 0f
        for (i in words.indices) __next[i] = text.indexOf(words[i])
        var start = 0
        var at = 0
        while (start < text.length) {
            val space: Int = text.indexOf(' ', start)
            val end: Int = if (space == -1) text.length else space
            if (end > start) place(text, start, end, at++)
            start = end + 1
        }
        // Only words no earlier text had can add to the order, the file name repeats the title
        var fresh = 0f
        for (i in words.indices) {
            if (__closest[i] == 0f) fresh += __near[i]
            __closest[i] = max(__closest[i], __near[i])
        }
        __order = max(__order + min(__run, fresh), __run)
    }

    /** Cheap check for long texts, at least half of the words have to be in there as typed. */
    fun worthReading(text: String): Boolean {
        val there: Int = words.count { text.contains(it) }
        return if (typos) there * 2 >= words.size else there == words.size
    }

    private fun place(text: String, start: Int, end: Int, at: Int) {
        // Backwards, so a word in the text can't follow itself
        for (i in words.indices.reversed()) {
            val close: Float = closeness(i, text, start, end)
            if (close == 0f) continue
            __near[i] = max(__near[i], close)
            var before = 0f
            for (j in 0 until i) before = max(before, __runs[j] - (at - __ends[j] - 1) * GAP)
            val run: Float = before + close
            __run = max(__run, run)
            if (run < __runs[i] - (at - __ends[i]) * GAP) continue
            __runs[i] = run
            __ends[i] = at
        }
    }

    private fun closeness(i: Int, text: String, start: Int, end: Int): Float {
        val word: String = words[i]
        if (__next[i] in 0 until start) __next[i] = text.indexOf(word, start)
        val hit: Int = __next[i]
        if (hit != -1 && hit + word.length <= end)
            return when {
                // No spaces between words in these, so being inside is all there is
                word.any { it >= FIRST_SPACELESS } -> 1f
                hit > start -> INSIDE
                word.length == end - start -> 1f
                else -> PREFIX
            }
        if (!typos) return 0f
        val allowed: Int = if (word.length >= 7) MAX_EDITS else if (word.length >= 4) 1 else 0
        if (allowed == 0) return 0f
        // One typo can't hit both ends, saves most of the work
        val sameFirst: Boolean = word[0] == text[start]
        if (!sameFirst && word.last() != text[end - 1]) return 0f
        val whole: Int = editDistance(word, text, start, end)
        if (whole <= allowed) return 1f - whole.toFloat() / word.length
        // Still typing the rest of it
        if (!sameFirst || end - start <= word.length + 1) return 0f
        val part: Int = editDistance(word, text, start, start + word.length + 1)
        return if (part <= allowed) PREFIX - part.toFloat() / word.length else 0f
    }

    private fun editDistance(word: String, text: String, start: Int, end: Int): Int {
        val size: Int = end - start
        if (abs(word.length - size) > MAX_EDITS) return Int.MAX_VALUE
        for (j in 0..size) __edits[j] = j
        for (i in 1..word.length) {
            var corner: Int = __edits[0]
            __edits[0] = i
            for (j in 1..size) {
                val swap: Int = corner + if (word[i - 1] == text[start + j - 1]) 0 else 1
                corner = __edits[j]
                __edits[j] = min(swap, min(corner, __edits[j - 1]) + 1)
            }
        }
        return __edits[size]
    }

    private companion object {
        const val MAX_EDITS = 2
        const val PREFIX = 0.95f
        const val INSIDE = 0.85f
        // Lost per word standing between two that should follow each other
        const val GAP = 0.05f
        // Japanese, Chinese and so on start around here
        const val FIRST_SPACELESS = '⺀'
    }
}

private val PLAIN_LETTERS: CharArray by lazy {
    CharArray(0x180) { Normalizer.normalize(it.toChar().toString(), Normalizer.Form.NFD)[0] }
}

/** Lowercase words split by single spaces, no accents or punctuation. "Don't" is one word. */
fun plainWords(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        when {
            c in 'a'..'z' -> out.append(c)
            c == '\'' || c == '’' || c in '̀'..'ͯ' -> {}
            c.isLetterOrDigit() ->
                out.append((if (c.code < 0x180) PLAIN_LETTERS[c.code] else c).lowercaseChar())
            // Vowel signs of Hindi and such, they belong to the letter before
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() -> out.append(c)
            out.isNotEmpty() && out.last() != ' ' -> out.append(' ')
        }
    }
    return out.trimEnd().toString()
}
