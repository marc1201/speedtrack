package speedtrack.logic

import java.time.ZoneId
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SpeedReadingTest {
    /** UserDefaults in memory, holding the doubles that TopSpeedStore and the vectors write. */
    private class MemoryDefaults : UserDefaults {
        val values = sortedMapOf<String, Double>()

        override fun contains(key: String): Boolean = key in values

        override fun double(forKey: String): Double = values[forKey] ?: 0.0

        override fun set(value: Double, forKey: String) {
            values[forKey] = value
        }
    }

    private fun unit(rawValue: Any?): SpeedUnit = SpeedUnit(rawValue = rawValue as String) ?: error("no unit $rawValue")

    /** A reading from rawSpeed, measuredAt and, where given, deviceIsStill. */
    private fun reading(input: Map<String, Any?>) = SpeedReading(
        rawSpeed = input.double("rawSpeed"),
        measuredAt = Date(input.double("measuredAt")),
        deviceIsStill = if ("deviceIsStill" in input) input.bool("deviceIsStill") else false,
    )

    private fun value(reading: SpeedReading): Map<String, Any?> = mapOf(
        "metersPerSecond" to reading.metersPerSecond,
        "measuredAt" to reading.measuredAt.timeIntervalSinceReferenceDate,
    )

    @Test
    fun vectors() = Spec.load("SpeedReading").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf(
                "unknownLabel" to SpeedReading.unknownLabel,
                "unknown" to value(SpeedReading.unknown),
                "maximumAge" to SpeedReading.maximumAge,
                "locationMaximumAge" to SpeedReading.locationMaximumAge,
                "standstillSpeed" to SpeedReading.standstillSpeed,
                "speedKey" to TopSpeedStore.speedKey,
                "timeKey" to TopSpeedStore.timeKey,
            )
            "units" -> mapOf(
                "units" to SpeedUnit.allCases.map {
                    mapOf("rawValue" to it.rawValue, "title" to it.title, "rateUnit" to it.rateUnit.rawValue)
                },
            )
            "rawValue" -> mapOf("units" to input.list("rawValues").map { SpeedUnit(rawValue = it as String)?.rawValue })
            // The JVM knows no measurement system for a locale, so the one Swift read is the input.
            "default" -> mapOf(
                "units" to input.list("locales").map { element ->
                    val identifier = element.obj().string("measurementSystem")
                    SpeedUnit.default(MeasurementSystem.entries.single { it.identifier == identifier }).rawValue
                },
            )
            "label", "rateLabel" -> {
                val values = input.doubles("values")
                mapOf(
                    "labels" to input.list("units").associate { name ->
                        val unit = unit(name)
                        unit.rawValue to values.map {
                            if (case.call == "label") unit.label(metersPerSecond = it) else unit.rateLabel(metersPerSecond = it)
                        }
                    },
                )
            }
            "altitudeLabel", "climbLabel", "distanceLabel" -> {
                val locale = input.locale("locale")
                val values = input.doubles("values")
                mapOf(
                    "labels" to SpeedUnit.allCases.associate { unit ->
                        unit.rawValue to values.map { value ->
                            normalizedSpaces(
                                when (case.call) {
                                    "altitudeLabel" -> unit.altitudeLabel(meters = value, locale = locale)
                                    "climbLabel" -> unit.climbLabel(metersPerSecond = value, locale = locale)
                                    else -> unit.distanceLabel(meters = value, locale = locale)
                                },
                            )
                        }
                    },
                )
            }
            "reading" -> {
                val reading = reading(input)
                mapOf(
                    "metersPerSecond" to reading.metersPerSecond,
                    "measuredAt" to reading.measuredAt.timeIntervalSinceReferenceDate,
                    "queries" to input.list("queries").map { element ->
                        val query = element.obj()
                        val now = Date(query.double("at"))
                        mapOf(
                            "currentSpeed" to reading.currentSpeed(at = now),
                            "hasLocation" to reading.hasLocation(at = now),
                            "label" to reading.label(`in` = unit(query["unit"]), at = now),
                        )
                    },
                )
            }
            "equality" -> mapOf(
                "equal" to input.list("pairs").map { pair ->
                    val (first, second) = Json.asArray(pair)!!.map { reading(it.obj()) }
                    first == second
                },
            )
            "speedometer" -> speedometer(input)
            else -> error("no such call")
        }
    }

    /** One speedometer, and its store if the case has one, given the case's steps, with each step's result. */
    private fun speedometer(input: Map<String, Any?>): Map<String, Any?> {
        val timeZone = ZoneId.of(input.string("timeZone"))
        val defaults = MemoryDefaults()
        val store = if (input.bool("store")) TopSpeedStore(defaults) else null
        var speedometer = Speedometer()
        val results = input.list("steps").map { element ->
            val step = element.obj()
            when {
                "start" in step -> {
                    val now = step.doubleOrNull("start")
                    speedometer = if (now == null) Speedometer(store = store) else Speedometer(store = store, now = Date(now))
                    null
                }
                "record" in step -> {
                    speedometer.record(reading(step.obj("record")), timeZone = timeZone)
                    null
                }
                "forgetLocation" in step -> {
                    speedometer.forgetLocation()
                    null
                }
                "shown" in step -> {
                    val query = step.obj("shown")
                    val shown = speedometer.shown(`in` = unit(query["unit"]), at = Date(query.double("at")))
                    mapOf("label" to shown.label, "isCurrent" to shown.isCurrent)
                }
                "topSpeedLine" in step -> {
                    val query = step.obj("topSpeedLine")
                    speedometer.topSpeedLine(`in` = unit(query["unit"]), at = Date(query.double("at")), timeZone = timeZone)
                }
                "state" in step -> mapOf(
                    "latest" to value(speedometer.latest),
                    "lastSpeed" to value(speedometer.lastSpeed),
                    "topSpeed" to value(speedometer.topSpeed),
                )
                "save" in step -> {
                    checkNotNull(store).save(reading(step.obj("save")))
                    null
                }
                "load" in step -> value(checkNotNull(store).load(at = Date(step.double("load"))))
                "set" in step -> {
                    val set = step.obj("set")
                    defaults.set(set.double("value"), forKey = set.string("key"))
                    null
                }
                "remove" in step -> {
                    defaults.values.remove(step.string("remove"))
                    null
                }
                "stored" in step -> defaults.values.toMap()
                else -> error("no such step: $step")
            }
        }
        return mapOf("steps" to results)
    }

    /** Swift's == takes -0.0 and 0.0, and two missing speeds, as equal, so their hashes must be too. */
    @Test
    fun equalReadingsHashAlike() {
        val pairs = listOf(
            SpeedReading(rawSpeed = -0.0, measuredAt = Date(1_000.0)) to SpeedReading(rawSpeed = 0.0, measuredAt = Date(1_000.0)),
            SpeedReading(rawSpeed = 10.0, measuredAt = Date(-0.0)) to SpeedReading(rawSpeed = 10.0, measuredAt = Date(0.0)),
            SpeedReading(rawSpeed = -1.0, measuredAt = Date(1_000.0)) to
                SpeedReading(rawSpeed = Double.NaN, measuredAt = Date(1_000.0)),
        )
        for ((first, second) in pairs) {
            assertEquals(first, second)
            assertEquals(first.hashCode(), second.hashCode())
        }
    }

    /**
     * Where Swift's Int() stops the app, swiftInt throws: a pace of -0.0 m/s given to the unit
     * itself is minus infinity seconds, which passes the guard (a reading turns -0.0 into zero
     * first), and an altitude or climb that is not finite has no whole number. The vectors cannot
     * hold a stop.
     */
    @Test
    fun swiftsStopsAreMirrored() {
        assertFailsWith<IllegalArgumentException> { SpeedUnit.minutesPerMile.label(metersPerSecond = -0.0) }
        val english = Locale.forLanguageTag("en-US")
        assertFailsWith<IllegalArgumentException> { SpeedUnit.kilometersPerHour.altitudeLabel(meters = Double.NaN, locale = english) }
        assertFailsWith<IllegalArgumentException> {
            SpeedUnit.milesPerHour.climbLabel(metersPerSecond = Double.POSITIVE_INFINITY, locale = english)
        }
    }

    /**
     * What the box's Swift 6.4.2 gave on 2026-12-09, which the vectors leave out because Apple's
     * Foundation is not checked for it: a stored time that is not a number is not <= now, and a
     * calendar puts it, or a time beyond Instant's range, on no day shared with noon.
     */
    @Test
    fun timesThatAreNotNumbersCountForNothing() {
        val defaults = MemoryDefaults()
        defaults.set(20.0, forKey = TopSpeedStore.speedKey)
        defaults.set(Double.NaN, forKey = TopSpeedStore.timeKey)
        assertEquals(SpeedReading.unknown, TopSpeedStore(defaults).load(at = Date(43_200.0)))

        val utc = ZoneId.of("UTC")
        val speedometer = Speedometer()
        speedometer.record(SpeedReading(rawSpeed = 20.0, measuredAt = Date(43_200.0)), timeZone = utc)
        speedometer.record(SpeedReading(rawSpeed = 30.0, measuredAt = Date(Double.NaN)), timeZone = utc)
        speedometer.record(SpeedReading(rawSpeed = 40.0, measuredAt = Date(-1e300)), timeZone = utc)
        assertEquals(SpeedReading(rawSpeed = 20.0, measuredAt = Date(43_200.0)), speedometer.topSpeed)
        assertEquals(
            "Top speed today: 72 km/h",
            speedometer.topSpeedLine(`in` = SpeedUnit.kilometersPerHour, at = Date(43_200.0), timeZone = utc),
        )
    }
}
