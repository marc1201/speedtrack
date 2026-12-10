package speedtrack.logic

import java.text.BreakIterator
import java.util.Locale

/**
 * A country's OpenStreetMap file, which Settings downloads and MapLibre draws. `CountryMaps.json`
 * lists them, and the map server publishes exactly the files that list names, so the app and the
 * server read one list. `tools/extract-country-map.py` makes the files.
 */
data class CountryMap(
    /**
     * The file's name on the server and on the phone. It carries the date of its data, so a name
     * never gets other bytes.
     */
    val name: String,
    val bytes: Long,
    /** Of the whole file, in lowercase hex. */
    val sha256: String,
    val title: String,
) {
    val id: String get() = name

    class FormatError : Exception()

    /**
     * [server] and the name, percent-encoded where a URL's path cannot hold a character, as Swift's
     * `appendingPathComponent` does. Swift's is a URL, this its text.
     */
    val url: String get() = server + percentEncodedPath(name)

    /**
     * What a download does with the map server's answer, before it writes a byte. The cases of
     * Swift's enum, named as Kotlin names types; `refused`'s unlabelled text is [Refused.message].
     */
    sealed interface Answer {
        /** The rest of the file follows: add it to the partial file. */
        data object Append : Answer

        /** The whole file follows: start the partial file over. */
        data object Restart : Answer

        /** The partial file is whole already, and only needs its check. */
        data object Complete : Answer

        data class Paused(val until: Date) : Answer

        data class Refused(val message: String, val discardPart: Boolean) : Answer
    }

    /**
     * `offset` is how much of the file the phone has already, and a request with an offset asked
     * for the rest only. [status] is an Int, as HttpURLConnection gives it, where Swift's has 64
     * bits: every HTTP status fits.
     */
    fun answer(status: Int, contentRange: String?, retryAfter: String?, offset: Long, now: Date): Answer = when (status) {
        200 -> Answer.Restart
        206 -> if (offset > 0 && contentRange?.hasPrefixAsSwift("bytes $offset-") == true) {
            Answer.Append
        } else {
            Answer.Refused("The map server sent the wrong part. Try again later.", discardPart = false)
        }
        416 -> if (offset == bytes) {
            Answer.Complete
        } else {
            Answer.Refused("The download did not fit the map. Download again.", discardPart = true)
        }
        503 -> resumption(retryAfter, now)?.let { Answer.Paused(until = it) }
            ?: Answer.Refused("The map server is busy. Try again later.", discardPart = false)
        404 -> Answer.Refused("This map is not on the map server yet.", discardPart = false)
        else -> Answer.Refused("The map server answered $status.", discardPart = false)
    }

    companion object {
        /**
         * Where the files are published. The server pauses downloads when its monthly budget is spent.
         * Swift's is a URL, this its text.
         */
        const val server = "https://maps.1201.de/"

        /**
         * Reads the list, and refuses an entry whose name could leave the maps directory, or whose size
         * or hash cannot be right.
         *
         * It throws [FormatError] where Swift does, and [JsonException] where Swift's JSONDecoder throws
         * a DecodingError. It reads UTF-8, with or without a byte order mark, through [Json], which is
         * strict where JSONDecoder is lenient: JSONDecoder takes one trailing comma in an array or an
         * object, a key that comes twice (the first wins), anything in a value the list ignores (a
         * number beyond a Double, a bad escape, a control character, a lone surrogate, bytes that are
         * not UTF-8), and UTF-16 or UTF-32 text, all of which this refuses. A size of 2^53 or more
         * written with a fraction or an exponent goes through the nearest Double here, where Swift
         * reads the exact decimal: 9007199254740993.0 is 9007199254740992 here. Nothing writes such a
         * list.
         */
        fun list(from: ByteArray): List<CountryMap> {
            // RFC 8259 lets a reader pass over a byte order mark, and JSONDecoder does.
            val bom = from.size >= 3 && from[0] == 0xEF.toByte() && from[1] == 0xBB.toByte() && from[2] == 0xBF.toByte()
            val text = try {
                from.decodeToString(startIndex = if (bom) 3 else 0, endIndex = from.size, throwOnInvalidSequence = true)
            } catch (_: CharacterCodingException) {
                throw JsonException("the list is not UTF-8")
            }
            val root = Json.asObject(Json.parse(text)) ?: throw JsonException("the list is not an object")
            val files = Json.asArray(root["files"]) ?: throw JsonException("the list's files are not an array")
            // As JSONDecoder does, every entry is decoded before any is checked.
            val maps = files.mapIndexed { index, entry -> decoded(entry, "files[$index]") }
            for (map in maps) {
                if (!(namePattern.matchesAsSwift(map.name) && map.bytes > 0 &&
                        sha256Pattern.matchesAsSwift(map.sha256) && map.title.isNotEmpty())
                ) {
                    throw FormatError()
                }
            }
            // The names are ASCII here, so Swift's Set, which compares canonical equivalents, finds
            // the same duplicates as Kotlin's.
            if (maps.map { it.name }.toSet().size != maps.size) throw FormatError()
            return maps
        }

        /**
         * The list in the app. A damaged list offers no downloads rather than stopping the app.
         * Swift reads `CountryMaps.json` from the app's bundle, once. On Android the app reads its copy
         * from the assets and passes the bytes, or null when it cannot read them.
         */
        fun all(data: ByteArray?): List<CountryMap> {
            if (data == null) return emptyList()
            return try {
                list(from = data)
            } catch (_: JsonException) {
                emptyList()
            } catch (_: FormatError) {
                emptyList()
            }
        }

        /** When a paused server takes downloads again. Its answer 503 says in how many seconds. */
        fun resumption(retryAfter: String?, now: Date): Date? {
            if (retryAfter == null) return null
            val seconds = swiftIntOrNull(retryAfter.trim(::isSwiftWhitespace)) ?: return null
            if (seconds < 0) return null
            return now.addingTimeInterval(seconds.toDouble())
        }

        private val namePattern = Regex("[a-z0-9][a-z0-9-]*\\.pmtiles")
        private val sha256Pattern = Regex("[0-9a-f]{64}")

        /** An entry as JSONDecoder decodes it, field by field in their order, before any check. */
        private fun decoded(value: Any?, path: String): CountryMap {
            val entry = Json.asObject(value) ?: throw JsonException("$path is not an object")
            fun string(key: String): String = entry[key] as? String ?: throw JsonException("$path.$key is not a string")
            val name = string("name")
            val bytes = when (val number = entry["bytes"]) {
                is Long -> number
                // Json gives a Double for a number with a fraction or an exponent, which Swift takes
                // when it is whole and fits, -2^63 excepted, and for a whole number beyond a Long.
                is Double -> number
                    .takeIf { it % 1.0 == 0.0 && it > -9.223372036854775808E18 && it < 9.223372036854775808E18 }
                    ?.toLong()
                else -> null
            } ?: throw JsonException("$path.bytes is not a whole number of 64 bits")
            return CountryMap(name = name, bytes = bytes, sha256 = string("sha256"), title = string("title"))
        }
    }
}

/**
 * Swift's `range(of: "^...$", options: .regularExpression) != nil` for a pattern that cannot match a
 * line break. ICU's `$` also matches before one line terminator that ends the text, so a name may
 * end in one. Java's `$` does too, but it does not count a vertical tab or a form feed, which ICU
 * does, so this removes the terminator itself, the same on the JVM and on Android.
 */
private fun Regex.matchesAsSwift(text: String): Boolean {
    val end = when {
        text.endsWith("\r\n") -> text.length - 2
        text.isNotEmpty() && text.last() in "\n\u000B\u000C\r\u0085\u2028\u2029" -> text.length - 1
        else -> text.length
    }
    return matches(text.substring(0, end))
}

/**
 * Swift's `hasPrefix` for a [prefix] of printable ASCII. Swift compares characters, so a mark that
 * joins the prefix's last character, such as a combining accent after it, makes it no prefix. The
 * platform's BreakIterator finds where characters end, by its own Unicode version, which on an old
 * Android may not know the newest marks.
 */
private fun String.hasPrefixAsSwift(prefix: String): Boolean {
    if (!startsWith(prefix)) return false
    if (length == prefix.length) return true
    val characters = BreakIterator.getCharacterInstance(Locale.ROOT)
    characters.setText(this)
    return characters.isBoundary(prefix.length)
}

/**
 * Swift's `CharacterSet.whitespaces`, as CoreFoundation defines it: tab and the spaces of Unicode's
 * Zs, with U+200B. Kotlin's isWhitespace() also takes line breaks.
 */
private fun isSwiftWhitespace(character: Char): Boolean =
    character == '\t' || character == ' ' || character == '\u00A0' || character == '\u1680' ||
        character in '\u2000'..'\u200B' || character == '\u202F' || character == '\u205F' || character == '\u3000'

/**
 * Swift's `Int(text)`: an optional + or -, then ASCII digits, within 64 bits, or null. Kotlin's
 * toLongOrNull() also reads other scripts' digits, such as "٣".
 */
private fun swiftIntOrNull(text: String): Long? {
    val digits = if (text.startsWith('+') || text.startsWith('-')) text.substring(1) else text
    if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return null
    return text.toLongOrNull()
}

/** What a URL's path keeps as it is, by RFC 3986: the unreserved characters, the sub-delims, ":", "@" and "/". */
private const val pathCharacters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~!\$&'()*+,;=:@/"

/** [text] with every other character as the percent-encoded bytes of its UTF-8, in uppercase hex. */
private fun percentEncodedPath(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val value = byte.toInt() and 0xFF
        if (value < 0x80 && value.toChar() in pathCharacters) {
            append(value.toChar())
        } else {
            append('%').append("0123456789ABCDEF"[value shr 4]).append("0123456789ABCDEF"[value and 0xF])
        }
    }
}
