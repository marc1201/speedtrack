package speedtrack.logic

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class TravelInstrumentsTest {
    private fun unit(rawValue: String): SpeedUnit = SpeedUnit(rawValue = rawValue) ?: error("no unit $rawValue")

    /**
     * The sample of a fix as the vectors hold it: an array of its time in seconds since 2001, the raw
     * speed, whether the device is still, the altitude, its vertical accuracy, the course and the
     * course's accuracy.
     */
    private fun sample(fix: Any?): TravelInstruments.Sample {
        val values = Json.asArray(fix) ?: error("a fix is not an array: $fix")
        require(values.size == 7) { "a fix has 7 values: $fix" }
        return TravelInstruments.Sample(
            SpeedReading(
                rawSpeed = specDouble(values[1], "rawSpeed"),
                measuredAt = Date(specDouble(values[0], "at")),
                deviceIsStill = values[2] as? Boolean ?: error("deviceIsStill is ${values[2]}"),
            ),
            altitude = specDouble(values[3], "altitude"),
            verticalAccuracy = specDouble(values[4], "verticalAccuracy"),
            course = specDouble(values[5], "course"),
            courseAccuracy = specDouble(values[6], "courseAccuracy"),
        )
    }

    private fun value(sample: TravelInstruments.Sample): Map<String, Any?> = mapOf(
        "measuredAt" to sample.measuredAt.timeIntervalSinceReferenceDate,
        "speed" to sample.speed,
        "altitude" to sample.altitude,
        "course" to sample.course,
    )

    /** The labels, those formatted for a locale with plain spaces. */
    private fun value(shown: TravelInstruments.Shown): Map<String, Any?> = mapOf(
        "direction" to shown.direction,
        "course" to shown.course,
        "directionIsCurrent" to shown.directionIsCurrent,
        "altitude" to normalizedSpaces(shown.altitude),
        "altitudeIsCurrent" to shown.altitudeIsCurrent,
        "climb" to normalizedSpaces(shown.climb),
        "speedChange" to shown.speedChange,
        "speedChangePeriod" to shown.speedChangePeriod,
    )

    private fun shown(value: Map<String, Any?>) = TravelInstruments.Shown(
        direction = value.string("direction"),
        course = value.doubleOrNull("course"),
        directionIsCurrent = value.bool("directionIsCurrent"),
        altitude = value.string("altitude"),
        altitudeIsCurrent = value.bool("altitudeIsCurrent"),
        climb = value.string("climb"),
        speedChange = value.string("speedChange"),
        speedChangePeriod = value.string("speedChangePeriod"),
    )

    /** The two elements of a pair in the vectors. */
    private fun pair(element: Any?): List<Any?> =
        Json.asArray(element)?.takeIf { it.size == 2 } ?: error("$element is not a pair")

    @Test
    fun vectors() = Spec.load("TravelInstruments").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf(
                "window" to TravelInstruments.window,
                "minimumSpan" to TravelInstruments.minimumSpan,
                "levelClimb" to TravelInstruments.levelClimb,
                "steadyChange" to TravelInstruments.steadyChange,
                "shown" to value(TravelInstruments.Shown()),
            )
            "sample" -> mapOf("samples" to input.list("fixes").map { value(sample(it)) })
            // Each fix on its own instruments, shown at its own time.
            "oneFix" -> {
                val unit = unit(input.string("unit"))
                val locale = input.locale("locale")
                mapOf(
                    "shown" to input.list("fixes").map { fix ->
                        val sample = sample(fix)
                        val instruments = TravelInstruments()
                        instruments.record(sample)
                        value(instruments.shown(`in` = unit, at = sample.measuredAt, locale = locale))
                    },
                )
            }
            "steps" -> {
                val instruments = TravelInstruments()
                val results = input.list("steps").map { element ->
                    val step = element.obj()
                    when {
                        "record" in step -> {
                            instruments.record(sample(step["record"]))
                            null
                        }
                        "shown" in step -> {
                            val query = step.obj("shown")
                            value(
                                instruments.shown(
                                    `in` = unit(query.string("unit")),
                                    at = Date(query.double("at")),
                                    locale = query.locale("locale"),
                                ),
                            )
                        }
                        "samples" in step -> instruments.samples.map { value(it) }
                        else -> error("no such step: $step")
                    }
                }
                mapOf("steps" to results)
            }
            "equality" -> mapOf(
                "samples" to input.list("samples").map { element ->
                    val (first, second) = pair(element).map { sample(it) }
                    first == second
                },
                "shown" to input.list("shown").map { element ->
                    val (first, second) = pair(element).map { shown(it.obj()) }
                    first == second
                },
            )
            else -> error("no such call")
        }
    }

    private val english: Locale = Locale.forLanguageTag("en-US")

    private fun fix(at: Double, altitude: Double = 10_000.0, course: Double = 90.0) = TravelInstruments.Sample(
        SpeedReading(rawSpeed = 250.0, measuredAt = Date(at)),
        altitude = altitude,
        verticalAccuracy = 10.0,
        course = course,
        courseAccuracy = 1.0,
    )

    /** The times of the fixes the instruments keep, in seconds since 2001. */
    private fun times(instruments: TravelInstruments): List<Double> =
        instruments.samples.map { it.measuredAt.timeIntervalSinceReferenceDate }

    /** Swift's == takes -0.0 and 0.0 as equal, so their hashes must be too. */
    @Test
    fun equalValuesHashAlike() {
        val samples = listOf(
            fix(at = 1_000.0, course = -0.0) to fix(at = 1_000.0, course = 0.0),
            fix(at = 1_000.0, altitude = -0.0) to fix(at = 1_000.0, altitude = 0.0),
            fix(at = -0.0) to fix(at = 0.0),
        )
        for ((first, second) in samples) {
            assertEquals(first, second)
            assertEquals(first.hashCode(), second.hashCode())
        }
        val first = TravelInstruments.Shown(direction = "N 0°", course = -0.0, directionIsCurrent = true)
        val second = TravelInstruments.Shown(direction = "N 0°", course = 0.0, directionIsCurrent = true)
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertNotEquals(first, second.copy(course = null))
    }

    /** Swift's array is copied, so the fixes read before a record stay as they were. */
    @Test
    fun samplesReadEarlierStayAsTheyWere() {
        val instruments = TravelInstruments()
        instruments.record(fix(at = 1_000.0))
        val before = instruments.samples
        instruments.record(fix(at = 1_031.0))
        assertEquals(listOf(1_000.0), before.map { it.measuredAt.timeIntervalSinceReferenceDate })
        assertEquals(listOf(1_031.0), times(instruments))
    }

    /**
     * Where Swift's Int() stops the app, swiftInt throws: an altitude, or a climb, beyond Int's 64
     * bits has no whole number. The vectors cannot hold a stop.
     */
    @Test
    fun swiftsStopsAreMirrored() {
        val high = TravelInstruments()
        high.record(fix(at = 1_000.0, altitude = 1e19))
        assertFailsWith<IllegalArgumentException> {
            high.shown(`in` = SpeedUnit.kilometersPerHour, at = Date(1_000.0), locale = english)
        }

        val falling = TravelInstruments()
        falling.record(fix(at = 990.0, altitude = 1e300))
        falling.record(fix(at = 995.0, altitude = 1e300))
        falling.record(fix(at = 1_000.0, altitude = 0.0))
        assertFailsWith<IllegalArgumentException> {
            falling.shown(`in` = SpeedUnit.milesPerHour, at = Date(1_000.0), locale = english)
        }
    }

    /**
     * What the box's Swift 6.4.2 gave on 2026-12-09, which the vectors leave out because Apple's
     * Foundation is not checked for it: a fix at a time that is not a number is not <= the newest, so
     * it is kept, and no later fix drops it. Its age is not a number either, so it never shows, and
     * at a time that is not a number nothing does.
     */
    @Test
    fun timesThatAreNotNumbersAreKeptButCountForNothing() {
        val kmh = SpeedUnit.kilometersPerHour
        val now = Date(1_000.0)
        val between = TravelInstruments()
        between.record(fix(at = 990.0))
        between.record(fix(at = Double.NaN, altitude = 5.0))
        between.record(fix(at = 1_000.0, altitude = 7.0))
        assertEquals(listOf(990.0, Double.NaN, 1_000.0), times(between))
        val current = TravelInstruments.Shown(
            direction = "E 90°",
            course = 90.0,
            directionIsCurrent = true,
            altitudeIsCurrent = true,
        )
        assertEquals(current.copy(altitude = "7 m"), between.shown(`in` = kmh, at = now, locale = english))

        val around = TravelInstruments()
        around.record(fix(at = Double.NaN))
        around.record(fix(at = 1_000.0))
        around.record(fix(at = Double.NaN))
        assertEquals(listOf(Double.NaN, 1_000.0, Double.NaN), times(around))
        assertEquals(current.copy(altitude = "10,000 m"), around.shown(`in` = kmh, at = now, locale = english))
        assertEquals(TravelInstruments.Shown(), around.shown(`in` = kmh, at = Date(Double.NaN), locale = english))

        val flight = TravelInstruments()
        for (second in 0..40) flight.record(fix(at = 960.0 + second, altitude = 9_960.0 + second))
        assertEquals(TravelInstruments.Shown(), flight.shown(`in` = kmh, at = Date(Double.NaN), locale = english))
    }
}
