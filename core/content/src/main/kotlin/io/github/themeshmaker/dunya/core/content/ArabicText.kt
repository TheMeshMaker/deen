/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.core.content

/** Arabic text matching that ignores diacritics and the usual spelling variants. */
object ArabicText {
    private val marks = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")

    /** The mushaf writes "the night" with one lam. */
    private val night = Regex("ٱل[\u064E\u0651]{2}ي\u0652ل")
    private val longAlif = Regex("و\u0670|ى\u0670(?=\\p{L})")
    private val vocative = Regex("(^| )يا ")

    /**
     * What the Uthmani spelling and everyday spelling have in common, so typing العالمين finds ٱلْعَـٰلَمِينَ and
     * الصلاة finds ٱلصَّلَوٰةَ: long alifs are often unwritten in the mushaf, so alif and hamza are left out of both.
     */
    fun skeleton(text: String): String {
        val everyday = text.replace(night, "الليل").replace('\u06E7', 'ي').replace(longAlif, "ا")
        return normalize(everyday).replace(vocative, "$1يا").filter { it != 'ا' && it != 'ء' }
    }

    fun normalize(text: String): String {
        val stripped = marks.replace(text, "")
        val out = StringBuilder(stripped.length)
        var lastSpace = true
        for (ch in stripped) {
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                else -> if (ch.isLetterOrDigit()) ch.lowercaseChar() else ' '
            }
            if (mapped == ' ') {
                if (!lastSpace) out.append(' ')
                lastSpace = true
            } else {
                out.append(mapped)
                lastSpace = false
            }
        }
        return out.toString().trim()
    }
}
