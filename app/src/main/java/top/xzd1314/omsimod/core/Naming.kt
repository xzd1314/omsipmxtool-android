// SPDX-License-Identifier: AGPL-3.0-only
// Android port of naming.py and export.character_name().
package top.xzd1314.omsimod.core

object Naming {

    private val pinyinTransliterator by lazy {
        try {
            android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII")
        } catch (exc: Throwable) {
            null
        }
    }

    /** Chinese characters become toneless pinyin, matching pypinyin's default style. */
    fun pinyin(value: String): String {
        val transliterator = pinyinTransliterator ?: return value
        val out = StringBuilder(value.length * 2)
        for (ch in value) {
            if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) {
                out.append(transliterator.transliterate(ch.toString()).replace(" ", ""))
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    fun pinyinName(value: String): String {
        val text = pinyin(value).replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_')
        return characterName(text)
    }

    private val reserved = HashSet(
        listOf("CON", "PRN", "AUX", "NUL") +
            (0..9).map { "COM$it" } + (0..9).map { "LPT$it" },
    )

    /** Keep Unicode model names while producing a portable directory component. */
    fun characterName(value: String): String {
        var text = value.replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001f]"), "_")
        text = text.trim(' ', '.').take(48).trimEnd(' ', '.')
        if (text.isEmpty()) text = "CustomDriver"
        if (text.substringBefore('.').uppercase() in reserved) text = "_$text"
        return text.take(48)
    }
}