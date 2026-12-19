package org.pbdrop.android.util

/**
 * Builds ASCII-safe file names so old browsers do not mangle non-Latin
 * titles on download. Characters without a transliteration entry are
 * dropped; if nothing remains, a fallback base name is used. Modern
 * clients keep the original title via the UTF-8 filename* header.
 */
object Translit {

    private const val FALLBACK_BASE = "book"

    private val CYRILLIC: Map<Char, String> = buildMap {
        val lower = mapOf(
            'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e",
            'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k",
            'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
            'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts",
            'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
            'э' to "e", 'ю' to "yu", 'я' to "ya", 'ў' to "u", 'і' to "i", 'ї' to "yi",
            'є' to "ye", 'ґ' to "g",
        )
        lower.forEach { (ch, value) ->
            put(ch, value)
            put(ch.uppercaseChar(), value.replaceFirstChar { it.uppercase() })
        }
        put('Ъ', "")
        put('Ь', "")
    }

    fun asciiName(original: String, fallbackBase: String = FALLBACK_BASE): String {
        val dot = original.lastIndexOf('.')
        val base = if (dot > 0) original.substring(0, dot) else original
        val ext = if (dot > 0) original.substring(dot + 1) else ""

        val sb = StringBuilder()
        for (ch in base) {
            val mapped = CYRILLIC[ch]
            when {
                mapped != null -> sb.append(mapped)
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' -> sb.append(ch)
                ch == ' ' -> sb.append('_')
                ch == '_' || ch == '-' || ch == '.' -> sb.append(ch)
                // Other scripts (CJK, Greek, ...) have no transliteration
                // table: drop them and rely on the fallback base name.
            }
        }

        var name = sb.toString().trim('_', '-', '.')
        if (name.isEmpty()) name = fallbackBase
        if (name.length > 80) name = name.substring(0, 80)
        return if (ext.isNotEmpty() && ext.length <= 8) "$name.$ext" else name
    }
}