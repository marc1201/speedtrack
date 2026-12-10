package speedtrack.logic

/** JSON that [Json.parse] cannot read. */
class JsonException(message: String) : Exception(message)

/**
 * JSON for the logic: the journeys that JourneyStore saves, App/CountryMaps.json, the MapLibre style
 * of LibreStyle, and the vectors in spec/ that the tests read. A small reader and writer of its own,
 * so that the logic needs no library and the same code runs in these tests and on the phone; Android's
 * built-in org.json is not the org.json a JVM would test with.
 *
 * Values are what Foundation's JSONSerialization gives in Swift: a Map<String, Any?> for an object,
 * in the order of its keys, a List<Any?> for an array, String, Boolean, null, and a number as a Long
 * when it has neither fraction nor exponent and fits, and as a Double otherwise.
 */
object Json {
    /** How deep arrays and objects may nest, as in Foundation's reader. */
    const val maximumDepth = 512

    /**
     * Reads one JSON value, strictly by RFC 8259: no comments, trailing commas, NaN or leading zeros.
     * It also refuses a key that comes twice, a lone surrogate escape and a number beyond a Double.
     */
    fun parse(text: String): Any? = Reader(text).document()

    /**
     * Writes a value as compact JSON: maps with String keys in their order, lists, strings, booleans,
     * null, Int, Long and finite Double. Anything else is a programming error.
     */
    fun write(value: Any?): String = StringBuilder().also { write(value, it) }.toString()

    /** [value] as the object that [parse] makes of one, or null for any other value. */
    @Suppress("UNCHECKED_CAST")
    fun asObject(value: Any?): Map<String, Any?>? =
        if (value is Map<*, *> && value.keys.all { it is String }) value as Map<String, Any?> else null

    /** [value] as the array that [parse] makes of one, or null for any other value. */
    fun asArray(value: Any?): List<Any?>? = value as? List<Any?>

    /** A number of either kind as a Double, or null for any other value. */
    fun asDouble(value: Any?): Double? = when (value) {
        is Long -> value.toDouble()
        is Double -> value
        else -> null
    }

    private fun write(value: Any?, out: StringBuilder) {
        when (value) {
            null -> out.append("null")
            is Boolean -> out.append(value)
            is String -> quote(value, out)
            is Int, is Long -> out.append(value)
            is Double -> {
                require(value.isFinite()) { "JSON has no $value" }
                out.append(value)
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, element) in value) {
                    require(key is String) { "a JSON key must be a String, not $key" }
                    if (!first) out.append(',')
                    first = false
                    quote(key, out)
                    out.append(':')
                    write(element, out)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { index, element ->
                    if (index > 0) out.append(',')
                    write(element, out)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("JSON cannot hold a ${value::class.qualifiedName}")
        }
    }

    private fun quote(text: String, out: StringBuilder) {
        out.append('"')
        for (character in text) {
            when {
                character == '"' -> out.append("\\\"")
                character == '\\' -> out.append("\\\\")
                character == '\n' -> out.append("\\n")
                character == '\r' -> out.append("\\r")
                character == '\t' -> out.append("\\t")
                character < ' ' -> out.append("\\u").append(character.code.toString(16).padStart(4, '0'))
                else -> out.append(character)
            }
        }
        out.append('"')
    }

    private class Reader(private val text: String) {
        private var index = 0
        private var depth = 0

        fun document(): Any? {
            val value = value()
            skipWhitespace()
            if (index < text.length) fail("text after the value")
            return value
        }

        private fun value(): Any? {
            skipWhitespace()
            if (index >= text.length) fail("the text ends where a value should be")
            return when (text[index]) {
                '{' -> objectValue()
                '[' -> arrayValue()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun objectValue(): Map<String, Any?> {
            enter()
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
            } else {
                while (true) {
                    skipWhitespace()
                    if (peek() != '"') fail("a key should come")
                    val key = string()
                    if (key in result) fail("the key \"$key\" comes twice")
                    skipWhitespace()
                    if (peek() != ':') fail("a colon should come")
                    index++
                    result[key] = value()
                    skipWhitespace()
                    when (peek()) {
                        ',' -> index++
                        '}' -> { index++; break }
                        else -> fail("a comma or } should come")
                    }
                }
            }
            depth--
            return result
        }

        private fun arrayValue(): List<Any?> {
            enter()
            val result = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
            } else {
                while (true) {
                    result.add(value())
                    skipWhitespace()
                    when (peek()) {
                        ',' -> index++
                        ']' -> { index++; break }
                        else -> fail("a comma or ] should come")
                    }
                }
            }
            depth--
            return result
        }

        private fun enter() {
            if (++depth > maximumDepth) fail("arrays and objects nest deeper than $maximumDepth")
            index++
        }

        private fun string(): String {
            index++
            val result = StringBuilder()
            while (true) {
                if (index >= text.length) fail("a string does not end")
                val character = text[index++]
                when {
                    character == '"' -> return result.toString()
                    character == '\\' -> escape(result)
                    character < ' ' -> fail("a control character in a string")
                    else -> result.append(character)
                }
            }
        }

        private fun escape(result: StringBuilder) {
            if (index >= text.length) fail("a string does not end")
            when (val character = text[index++]) {
                '"', '\\', '/' -> result.append(character)
                'b' -> result.append('\b')
                'f' -> result.append('\u000C')
                'n' -> result.append('\n')
                'r' -> result.append('\r')
                't' -> result.append('\t')
                'u' -> {
                    val unit = hex()
                    when {
                        unit.isHighSurrogate() -> {
                            if (!text.startsWith("\\u", index)) fail("a lone surrogate")
                            index += 2
                            val low = hex()
                            if (!low.isLowSurrogate()) fail("a lone surrogate")
                            result.append(unit).append(low)
                        }
                        unit.isLowSurrogate() -> fail("a lone surrogate")
                        else -> result.append(unit)
                    }
                }
                else -> fail("an unknown escape \\$character")
            }
        }

        private fun hex(): Char {
            if (index + 4 > text.length) fail("a \\u escape is cut short")
            var code = 0
            repeat(4) {
                val digit = Character.digit(text[index], 16)
                if (digit < 0 || text[index] > 'f') fail("a \\u escape needs four hex digits")
                code = code * 16 + digit
                index++
            }
            return code.toChar()
        }

        private fun number(): Any {
            val start = index
            if (peek() == '-') index++
            when {
                peek() == '0' -> index++
                peek() in '1'..'9' -> skipDigits()
                else -> fail("a value should come")
            }
            var whole = true
            if (peek() == '.') {
                index++
                if (peek() !in '0'..'9') fail("a digit should follow the point")
                skipDigits()
                whole = false
            }
            if (peek() == 'e' || peek() == 'E') {
                index++
                if (peek() == '+' || peek() == '-') index++
                if (peek() !in '0'..'9') fail("a digit should follow the exponent")
                skipDigits()
                whole = false
            }
            val lexeme = text.substring(start, index)
            if (whole) lexeme.toLongOrNull()?.let { return it }
            val value = lexeme.toDouble()
            if (!value.isFinite()) fail("the number $lexeme is beyond a Double")
            return value
        }

        private fun skipDigits() {
            while (peek() in '0'..'9') index++
        }

        private fun literal(word: String, value: Boolean?): Boolean? {
            if (!text.startsWith(word, index)) fail("a value should come")
            index += word.length
            return value
        }

        private fun skipWhitespace() {
            while (index < text.length && text[index].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) {
                index++
            }
        }

        /** The character at the reading position, or NUL at the end, which JSON never has unescaped. */
        private fun peek(): Char = if (index < text.length) text[index] else '\u0000'

        private fun fail(reason: String): Nothing = throw JsonException("$reason at offset $index")
    }
}
