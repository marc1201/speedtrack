package speedtrack.logic

import java.util.Locale
import kotlin.math.nextDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FoundationTest {
    private val english = Locale.forLanguageTag("en-US")

    @Test
    fun vectors() = Spec.load("Foundation").check { case ->
        val input = case.input
        fun pairs() = input.list("pairs").map { element ->
            val (x, y) = Json.asArray(element)!!.map { specDouble(it, "pair") }
            x to y
        }
        fun sequences() = input.list("sequences").map { element -> Json.asArray(element)!!.map { specDouble(it, "sequence") } }
        when (case.call) {
            "rounded" -> mapOf("values" to input.doubles("values").map { it.rounded() })
            "int" -> mapOf("values" to input.doubles("values").map { swiftInt(it) })
            "format" -> mapOf(
                "strings" to input.list("arguments").map { arguments ->
                    swiftFormat(input.string("format"), *Json.asArray(arguments)!!.map { it!! }.toTypedArray())
                },
            )
            "max" -> mapOf("values" to pairs().map { (x, y) -> swiftMax(x, y) })
            "min" -> mapOf("values" to pairs().map { (x, y) -> swiftMin(x, y) })
            // Swift's truncatingRemainder(dividingBy:) is Kotlin's %, not mod().
            "truncatingRemainder" -> mapOf("values" to pairs().map { (x, y) -> x % y })
            "sequenceMax" -> mapOf("values" to sequences().map { it.swiftMax() })
            "sequenceMin" -> mapOf("values" to sequences().map { it.swiftMin() })
            "formattedInteger" -> {
                val locale = input.locale("locale")
                mapOf("strings" to input.list("values").map { normalizedSpaces((it as Long).formatted(locale)) })
            }
            "formattedNumber" -> {
                val locale = input.locale("locale")
                val fractionLength = input.long("fractionLength").toInt()
                mapOf("strings" to input.doubles("values").map { normalizedSpaces(it.formatted(fractionLength, locale)) })
            }
            "iso8601" -> mapOf("strings" to input.doubles("dates").map { Date(it).iso8601() })
            "fromIso8601" -> mapOf(
                "dates" to input.list("strings").map { Date.fromIso8601(it as String)?.timeIntervalSinceReferenceDate },
            )
            "date" -> {
                val since1970 = input.doubles("since1970")
                mapOf(
                    "distantPast" to Date.distantPast.timeIntervalSinceReferenceDate,
                    "distantFuture" to Date.distantFuture.timeIntervalSinceReferenceDate,
                    "timeIntervalBetween1970AndReferenceDate" to Date.timeIntervalBetween1970AndReferenceDate,
                    "sinceReferenceDate" to since1970.map { Date.since1970(it).timeIntervalSinceReferenceDate },
                    "backSince1970" to since1970.map { Date.since1970(it).timeIntervalSince1970 },
                )
            }
            else -> error("no such call")
        }
    }

    /**
     * Ties that only ICU's shortest decimal decides, which the vectors leave out because Apple's ICU
     * is not checked for them: these are what the box's Swift 6.4.2 gave on 2026-12-09.
     */
    @Test
    fun icuRoundsTheShortestDecimalWherePrintfRoundsTheExactValue() {
        val icu = listOf(0.05, 0.15, 0.35, 0.45, 12.35, 99.95).map { it.formatted(1, english) }
        assertEquals(listOf("0.0", "0.2", "0.4", "0.4", "12.4", "100.0"), icu)
        val printf = listOf(0.05, 0.15, 0.35, 0.45, 12.35, 99.95).map { swiftFormat("%.1f", it) }
        assertEquals(listOf("0.1", "0.1", "0.3", "0.5", "12.3", "100.0"), printf)
        assertEquals("-0.0", (-0.04).formatted(1, english))
        assertEquals("12.345,7", normalizedSpaces(12_345.67.formatted(1, Locale.forLanguageTag("de-DE"))))
    }

    @Test
    fun swiftIntStopsWhereSwiftStops() {
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 9.223372036854775807E18)) {
            assertFailsWith<IllegalArgumentException>("$value") { swiftInt(value) }
        }
        assertEquals(Long.MIN_VALUE, swiftInt(-9.223372036854775808E18))
        assertEquals(9_223_372_036_854_774_784, swiftInt(9.2233720368547748E18))
    }

    @Test
    fun swiftFormatPadsAndSignsAsPrintf() {
        assertEquals("   42", swiftFormat("%5d", 42))
        assertEquals("-0042", swiftFormat("%05d", -42L))
        assertEquals("100%", swiftFormat("%d%%", 100))
        assertEquals("nan inf -inf", swiftFormat("%.0f %.1f %.2f", Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY))
        assertEquals("  nan", swiftFormat("%05.1f", Double.NaN))
        assertEquals("-0.000", swiftFormat("%.3f", -0.0))
        assertEquals("2.500000", swiftFormat("%f", 2.5))
        assertEquals("007.5", swiftFormat("%05.1f", 7.5))
    }

    @Test
    fun swiftFormatRefusesWhatItDoesNotMirror() {
        for ((format, arguments) in listOf(
            "%s" to listOf<Any>("text"),
            "%x" to listOf<Any>(255),
            "%d" to listOf<Any>(2.5),
            "%f" to listOf<Any>(2),
            "%.1d" to listOf<Any>(2),
            "%-5d" to listOf<Any>(2),
            "%d %d" to listOf<Any>(1),
            "%d" to listOf<Any>(1, 2),
            "50%" to listOf<Any>(),
        )) {
            assertFailsWith<IllegalArgumentException>(format) { swiftFormat(format, *arguments.toTypedArray()) }
        }
    }

    /**
     * The last Double before a whole second, which the vectors leave out: what JSONEncoder's
     * `.iso8601` gave in the box's Swift 6.4.2 on 2026-12-10. Counting from 1970 before the fraction
     * is dropped rounds each of these up to the next second.
     */
    @Test
    fun iso8601DropsTheFractionBeforeItCountsFrom1970() {
        val swift = listOf(
            0.0 to "2000-12-31T23:59:59Z",
            1.0 to "2001-01-01T00:00:00Z",
            86_400.0 to "2001-01-01T23:59:59Z",
            817_689_600.0 to "2026-11-29T23:59:59Z",
            817_692_801.0 to "2026-11-30T00:53:20Z",
            2_147_483_648.0 to "2069-01-19T03:14:07Z",
            -86_400.0 to "2000-12-30T23:59:59Z",
        )
        for ((whole, text) in swift) {
            assertEquals(text, Date(whole.nextDown()).iso8601(), "$whole")
        }
        for (seconds in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException>("$seconds") { Date(seconds).iso8601() }
        }
    }

    @Test
    fun fromIso8601ReadsOnlyWhatIso8601Writes() {
        for (text in listOf(
            "2026-11-30T00:53:20.5Z", "2026-11-30T01:53:20+01:00", "2026-11-30t00:53:20z", "2026-11-30 00:53:20Z",
            "2026-1-30T00:53:20Z", "2026-02-30T00:00:00Z", "not a date", "",
        )) {
            assertNull(Date.fromIso8601(text), text)
        }
        for (seconds in listOf(0.0, 817_692_800.0, -978_307_200.0, 857_131_200.0)) {
            assertEquals(seconds, Date.fromIso8601(Date(seconds).iso8601())?.timeIntervalSinceReferenceDate)
        }
    }

    @Test
    fun datesCompareByTheirSeconds() {
        assertTrue(Date(1.0) < Date(2.0))
        assertTrue(Date(-63_114_076_800.0) == Date.distantPast)
        assertEquals(0, Date(-0.0).compareTo(Date(0.0)))
        assertEquals(1.5, Date(1.0).addingTimeInterval(0.5).timeIntervalSince(Date(0.0)))
    }
}
