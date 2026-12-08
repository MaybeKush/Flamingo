/*
 * Copyright (c) 2026 Auxio Project
 * JapaneseReader.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.lyrics

import android.os.Handler
import android.os.Looper
import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer
import kotlin.concurrent.thread
import timber.log.Timber as L

/**
 * Turns Japanese into spaced out kana using a dictionary, so the romanizer never sees kanji. On its
 * own it reads them as Chinese.
 */
object JapaneseReader {
    private val KANA = Regex("[ぁ-ゖァ-ヺ]")
    private val JAPANESE = Regex("[々぀-ヿ㐀-䶿一-鿿]+")
    private val CONJUGATING = setOf("動詞", "形容詞", "助動詞")
    private val CONTRACTIONS = listOf("て", "で", "ちゃ", "じゃ", "と")
    // Written ha and he, said wa and e
    private val PARTICLES = mapOf("は" to "ワ", "へ" to "エ")
    // Where the dictionary's pick isn't what usually gets sung
    private val OVERRIDES =
        mapOf("私" to "ワタシ", "明日" to "アシタ", "こんにちは" to "コンニチワ", "こんばんは" to "コンバンワ")

    private val tokenizer: Tokenizer? by lazy {
        runCatching { Tokenizer() }
            .onFailure { L.e(it, "Couldn't load the dictionary") }
            .getOrNull()
    }

    var isReady = false
        private set

    /** Chinese has no kana, so any at all means the lyrics are Japanese. */
    fun isJapanese(lines: List<String>) = lines.any { KANA.containsMatchIn(it) }

    /** The dictionary takes a moment to load, [onReady] runs on the main thread once it's in. */
    fun load(onReady: () -> Unit) {
        thread {
            tokenizer
            Handler(Looper.getMainLooper()).post {
                isReady = true
                onReady()
            }
        }
    }

    fun toKana(line: String): String {
        val tokenizer: Tokenizer = tokenizer ?: return line
        val out = StringBuilder()
        var end = 0
        // Only the Japanese bits, so english words and punctuation are left as they are
        for (run in JAPANESE.findAll(line)) {
            out.join(line.substring(end, run.range.first))
            out.join(spell(tokenizer, run.value))
            end = run.range.last + 1
        }
        out.join(line.substring(end))
        return out.toString()
    }

    private fun StringBuilder.join(next: String) {
        if (isNotEmpty() && next.isNotEmpty() && last().isLetterOrDigit())
            if (next.first().isLetterOrDigit()) append(' ')
        append(next)
    }

    private fun spell(tokenizer: Tokenizer, run: String): String {
        val out = StringBuilder()
        var previous: Token? = null
        for (token in tokenizer.tokenize(run)) {
            val before: Token? = previous
            val glued: Boolean =
                before == null ||
                    out.endsWith("ッ") ||
                    token.partOfSpeechLevel1 == "記号" ||
                    attaches(token, before)
            if (!glued) out.append(' ')
            out.append(read(token))
            previous = token
        }
        return out.toString()
    }

    // Endings stay on their word: tabemashita, not tabe mashi ta
    private fun attaches(token: Token, previous: Token): Boolean {
        if (token.partOfSpeechLevel2 == "接尾") return true
        if (previous.partOfSpeechLevel1 !in CONJUGATING) return false
        return token.partOfSpeechLevel1 == "助動詞" ||
            token.partOfSpeechLevel2 == "接続助詞" ||
            (token.partOfSpeechLevel2 == "非自立" && CONTRACTIONS.any { token.surface.startsWith(it) })
    }

    private fun read(token: Token): String {
        if (token.partOfSpeechLevel1 == "助詞")
            PARTICLES[token.surface]?.let {
                return it
            }
        // Words it doesn't know have no reading
        return OVERRIDES[token.surface] ?: token.reading.takeIf { it != "*" } ?: token.surface
    }
}
