package speedtrack.logic

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.withSign

// What the Swift logic takes from its standard library and Foundation, with Swift's results where
// Kotlin's own functions give others. spec/Foundation.json holds what Swift gives, and
// FoundationTest checks these against it.

/** Seconds, as Foundation's TimeInterval. */
typealias TimeInterval = Double

/**
 * A moment as Foundation's Date holds it: seconds since 1 January 2001, 00:00 UTC, as a Double, so
 * that the arithmetic of the Swift logic gives the same bits here. For finite times only: unlike
 * Swift's, equality tells -0.0 from 0.0.
 */
@JvmInline
value class Date(val timeIntervalSinceReferenceDate: TimeInterval) : Comparable<Date> {
    val timeIntervalSince1970: TimeInterval
        get() = timeIntervalSinceReferenceDate + timeIntervalBetween1970AndReferenceDate

    fun timeIntervalSince(date: Date): TimeInterval =
        timeIntervalSinceReferenceDate - date.timeIntervalSinceReferenceDate

    fun addingTimeInterval(timeInterval: TimeInterval) = Date(timeIntervalSinceReferenceDate + timeInterval)

    override fun compareTo(other: Date): Int = when {
        timeIntervalSinceReferenceDate < other.timeIntervalSinceReferenceDate -> -1
        timeIntervalSinceReferenceDate > other.timeIntervalSinceReferenceDate -> 1
        else -> 0
    }

    /**
     * As JSONEncoder's `.iso8601` writes it, such as 2026-11-30T00:53:20Z: UTC, the fraction of a
     * second dropped. Like Swift this drops the fraction of the seconds since 2001 and only then
     * counts from 1970, because the sum could round up to the next second: the last Double before
     * 817692801 is 00:53:20, not 00:53:21. It writes what Swift writes from 15 October 1582 to the
     * year 9999; Swift writes earlier dates in the Julian calendar and later years without a plus. A
     * time that is not finite throws: Swift stops the app on one that is not a number and writes the
     * end of its calendar for an infinite one.
     */
    fun iso8601(): String {
        val seconds = swiftInt(floor(timeIntervalSinceReferenceDate))
        val referenceDate = Instant.ofEpochSecond(timeIntervalBetween1970AndReferenceDate.toLong())
        return DateTimeFormatter.ISO_INSTANT.format(referenceDate.plusSeconds(seconds))
    }

    companion object {
        const val timeIntervalBetween1970AndReferenceDate: TimeInterval = 978_307_200.0
        val distantPast = Date(-63_114_076_800.0)
        val distantFuture = Date(63_113_904_000.0)

        /** Swift's `Date(timeIntervalSince1970:)`. */
        fun since1970(timeInterval: TimeInterval) = Date(timeInterval - timeIntervalBetween1970AndReferenceDate)

        /** Swift's `Date()` and `.now`: now. */
        fun now(): Date = since1970(System.currentTimeMillis() / 1_000.0)

        private val iso8601Pattern = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""")

        /**
         * A date in the form [iso8601] writes, or null. Swift's `.iso8601` also reads fractions of a
         * second and offsets, which nothing here writes.
         */
        fun fromIso8601(text: String): Date? {
            if (!iso8601Pattern.matches(text)) return null
            val instant = try {
                Instant.parse(text)
            } catch (_: java.time.format.DateTimeParseException) {
                return null
            }
            return since1970(instant.epochSecond.toDouble())
        }
    }
}

/**
 * Swift's `max(x, y)`, which is `y >= x ? y : x`. Kotlin's maxOf gives NaN if either is NaN, and
 * 0.0 for 0.0 and -0.0 in either order: here a NaN in [y] is passed over, and a NaN in [x] wins.
 */
fun swiftMax(x: Double, y: Double): Double = if (y >= x) y else x

/** Swift's `min(x, y)`, which is `y < x ? y : x`: see [swiftMax]. */
fun swiftMin(x: Double, y: Double): Double = if (y < x) y else x

/** Swift's `max()` of a sequence: the first element, replaced by each later one that is greater. */
fun Iterable<Double>.swiftMax(): Double? {
    val elements = iterator()
    if (!elements.hasNext()) return null
    var result = elements.next()
    while (elements.hasNext()) {
        val element = elements.next()
        if (result < element) result = element
    }
    return result
}

/** Swift's `min()` of a sequence: the first element, replaced by each later one that is smaller. */
fun Iterable<Double>.swiftMin(): Double? {
    val elements = iterator()
    if (!elements.hasNext()) return null
    var result = elements.next()
    while (elements.hasNext()) {
        val element = elements.next()
        if (element < result) result = element
    }
    return result
}

/**
 * Swift's `rounded()`: the nearest whole number, a half away from zero, so 2.5 gives 3 and -2.5
 * gives -3, and -0.4 gives -0.0. Kotlin's roundToLong() gives -2 for -2.5, and round() gives 2 for
 * 2.5.
 */
fun Double.rounded(): Double {
    if (!isFinite()) return this
    val magnitude = abs(this)
    val whole = floor(magnitude)
    // Exact: below 2^52 the fraction of a magnitude is exact, and above it there is none.
    val result = if (magnitude - whole >= 0.5) whole + 1 else whole
    return result.withSign(this)
}

/**
 * Swift's `Int(x)`: the whole part, towards zero. Swift stops the app on NaN, an infinity or a value
 * beyond Int's 64 bits, and so does this, where Kotlin's toLong() gives 0 or Long's limit.
 */
fun swiftInt(value: Double): Long {
    require(value >= -9.223372036854775808E18 && value < 9.223372036854775808E18) {
        "Swift's Int(_:) cannot convert $value"
    }
    return value.toLong()
}

/**
 * Swift's `String(format:)` for the conversions the logic uses: `%d` for an Int or Long, with an
 * optional zero flag and width such as `%02d`, `%.Nf` for a Double, and `%%`. Like
 * `String(format:)` without a locale it writes ASCII digits and a point, whatever the locale. `%f`
 * rounds as C's printf does: the exact binary value, a tie to even, so 2.5 gives "2" and 0.35
 * (really 0.34999…) gives "0.3", and a negative value keeps its minus even as zero ("-0"). Kotlin's
 * String.format rounds 2.5 to "3" and writes the default locale's digits.
 */
fun swiftFormat(format: String, vararg arguments: Any): String {
    val result = StringBuilder()
    var argument = 0
    var index = 0
    while (index < format.length) {
        val character = format[index++]
        if (character != '%') {
            result.append(character)
            continue
        }
        require(index < format.length) { "a format ends in %: $format" }
        if (format[index] == '%') {
            result.append('%')
            index++
            continue
        }
        val zeroPadded = format[index] == '0'
        if (zeroPadded) index++
        val widthStart = index
        while (index < format.length && format[index].isAsciiDigit()) index++
        val width = format.substring(widthStart, index).toIntOrNull() ?: 0
        var precision: Int? = null
        if (index < format.length && format[index] == '.') {
            val precisionStart = ++index
            while (index < format.length && format[index].isAsciiDigit()) index++
            precision = format.substring(precisionStart, index).toIntOrNull() ?: 0
        }
        require(index < format.length) { "a format ends inside a conversion: $format" }
        require(argument < arguments.size) { "too few arguments for $format" }
        val value = arguments[argument++]
        val text = when (format[index++]) {
            'd' -> {
                require(precision == null && (value is Int || value is Long)) { "%d needs an Int or Long without precision" }
                value.toString()
            }
            'f' -> {
                require(value is Double) { "%f needs a Double" }
                printfFixed(value, precision ?: 6)
            }
            else -> throw IllegalArgumentException("only %d, %f and %% are mirrored: $format")
        }
        result.append(padded(text, width, zeroPadded))
    }
    require(argument == arguments.size) { "too many arguments for $format" }
    return result.toString()
}

private fun Char.isAsciiDigit() = this in '0'..'9'

private fun printfFixed(value: Double, digits: Int): String {
    if (value.isNaN()) return "nan"
    if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
    // BigDecimal(Double) is the exact binary value; BigDecimal(String) and toBigDecimal() are not.
    val magnitude = BigDecimal(abs(value)).setScale(digits, RoundingMode.HALF_EVEN).toPlainString()
    return if (value.toRawBits() < 0) "-$magnitude" else magnitude
}

private fun padded(text: String, width: Int, zeroPadded: Boolean): String {
    if (text.length >= width) return text
    if (!zeroPadded || text.startsWith("nan") || text.startsWith("inf") || text.startsWith("-inf")) {
        return " ".repeat(width - text.length) + text
    }
    val sign = if (text.startsWith("-")) "-" else ""
    return sign + "0".repeat(width - text.length) + text.removePrefix(sign)
}

/**
 * Swift's `Int.formatted(.number.locale(locale))`: grouped as the locale groups, such as 10,970 or
 * 10.970. The spaces are the platform's own, such as French's narrow no-break space, which the vector
 * tests read as plain spaces.
 */
fun Long.formatted(locale: Locale): String = NumberFormat.getIntegerInstance(locale).format(this)

/**
 * Swift's `formatted(.number.precision(.fractionLength(n)).locale(locale))`. ICU rounds the shortest
 * decimal that reads back as the double, a tie to even: 0.35 gives "0.4" here and "0.3" from
 * [swiftFormat], whose printf rounds the exact binary value. Double.toString() is that shortest
 * decimal on JDK 19 or later; Android's may be longer for some doubles of 16 or 17 digits, where no
 * tie can arise. A minus stays on a value that rounds to zero and on -0.0, as in Swift: "-0.0".
 */
fun Double.formatted(fractionLength: Int, locale: Locale): String {
    val format = NumberFormat.getNumberInstance(locale)
    format.minimumFractionDigits = fractionLength
    format.maximumFractionDigits = fractionLength
    format.roundingMode = RoundingMode.HALF_EVEN
    // A BigDecimal has no -0.0, so zero goes as the double, whose sign NumberFormat keeps.
    return if (isFinite() && this != 0.0) format.format(BigDecimal(toString())) else format.format(this)
}
