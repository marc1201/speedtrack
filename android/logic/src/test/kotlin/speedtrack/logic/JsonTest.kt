package speedtrack.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class JsonTest {
    @Test
    fun readsEveryKindOfValueInOrder() {
        val value = Json.parse(""" { "b" : [1, 2.5, -0.0, 1e3, -7, "x", true, false, null], "a": {} } """)
        val root = Json.asObject(value)!!
        assertEquals(listOf("b", "a"), root.keys.toList())
        assertEquals(listOf<Any?>(1L, 2.5, -0.0, 1000.0, -7L, "x", true, false, null), root["b"])
        assertEquals(emptyMap<String, Any?>(), root["a"])
        assertEquals((-0.0).toRawBits(), (Json.asArray(root["b"])!![2] as Double).toRawBits())
    }

    @Test
    fun aWholeNumberBeyondALongIsADouble() {
        assertEquals(1.2345678901234567E19, Json.parse("12345678901234567890"))
        assertEquals(Long.MAX_VALUE, Json.parse("9223372036854775807"))
        assertEquals(0.1, Json.parse("0.1"))
        assertEquals(5e-324, Json.parse("5e-324"))
        assertEquals(1e16, Json.parse("1e+16"))
    }

    @Test
    fun readsEscapes() {
        assertEquals("\"\\/\b\u000C\n\r\t\u00e9\ud83d\ude00", Json.parse(""""\"\\\/\b\f\n\r\t\u00E9\ud83d\ude00""""))
        assertEquals("é😀°", Json.parse("\"é😀°\""))
    }

    @Test
    fun refusesWhatIsNotStrictJson() {
        val wrong = listOf(
            "", " ", "01", "-01", "1.", ".5", "+1", "-", "1e", "1e+", "[1,]", "{\"a\":1,}", "{a:1}", "'a'", "NaN",
            "Infinity", "[1 2]", "{\"a\" 1}", "\"\\x\"", "\"\\u12\"", "\"\\u00G0\"", "\"\\u\u0660\u0660\u0660\u0660\"",
            "\"\\ud83d\"", "\"\\ude00\"", "\"\\ud83d\\u0041\"", "\"a\u0001\"", "\"open", "{\"a\":1,\"a\":2}", "1e400",
            "-1e400", "[1] x", "tru", "nul", "// note\n1", "[", "{", "{\"a\"", "\u00A01",
        )
        for (text in wrong) {
            assertFailsWith<JsonException>(text) { Json.parse(text) }
        }
    }

    @Test
    fun nestsUpToTheLimit() {
        val deepest = "[".repeat(Json.maximumDepth) + "]".repeat(Json.maximumDepth)
        Json.parse(deepest)
        assertFailsWith<JsonException> { Json.parse("[$deepest]") }
        assertFailsWith<JsonException> { Json.parse("{\"a\":".repeat(Json.maximumDepth + 1) + "1" + "}".repeat(Json.maximumDepth + 1)) }
    }

    @Test
    fun writesCompactlyInOrder() {
        val value = mapOf("b" to 1, "a" to listOf(1.5, "x\"y\\\n\u0001é/", null, true, 7L, 1e-5, -0.0, emptyMap<String, Any>()))
        assertEquals("""{"b":1,"a":[1.5,"x\"y\\\n\u0001é/",null,true,7,1.0E-5,-0.0,{}]}""", Json.write(value))
        assertEquals("[]", Json.write(emptyList<Any>()))
    }

    @Test
    fun writesWhatItReads() {
        val value = mapOf(
            "name" to "pt-z12-20261110.pmtiles",
            "bytes" to 90_611_760L,
            "points" to listOf(mapOf("latitude" to 38.7, "longitude" to -9.14, "speed" to null)),
        )
        assertEquals(value, Json.parse(Json.write(value)))
    }

    @Test
    fun refusesToWriteWhatJsonCannotHold() {
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, 1.5f, Any(), mapOf(1 to 2), listOf(arrayOf(1)))) {
            assertFailsWith<IllegalArgumentException>("$value") { Json.write(value) }
        }
    }

    @Test
    fun readsTypesForTheCaller() {
        assertNull(Json.asObject(listOf(1)))
        assertNull(Json.asObject(mapOf(1 to 2)))
        assertNull(Json.asArray("x"))
        assertEquals(3.0, Json.asDouble(3L))
        assertNull(Json.asDouble("3"))
    }
}
