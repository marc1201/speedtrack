package speedtrack.app

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import speedtrack.logic.Date
import speedtrack.logic.SpeedReading
import speedtrack.logic.SpeedUnit
import speedtrack.logic.TravelInstruments

class InstrumentsTest {
    private val english: Locale = Locale.forLanguageTag("en-US")

    /** A fix at [at] seconds since 2001, with what a Location can lack given or null. */
    private fun sample(
        at: Double = 1_000.0,
        speed: Double = 200.0,
        altitude: Double? = 3_000.0,
        altitudeAccuracy: Float? = 5f,
        bearing: Float? = 45f,
        bearingAccuracy: Float? = 2f,
    ) = instrumentSample(
        SpeedReading(rawSpeed = speed, measuredAt = Date(at)),
        altitude,
        altitudeAccuracy,
        bearing,
        bearingAccuracy,
    )

    @Test
    fun aFixGivesItsSpeedCourseAndAltitude() {
        val sample = sample(altitude = 123.4, bearing = 359.5f)
        assertEquals(1_000.0, sample.measuredAt.timeIntervalSinceReferenceDate)
        assertEquals(200.0, sample.speed)
        assertEquals(123.4, sample.altitude)
        assertEquals(359.5, sample.course)
    }

    /** Where Android leaves a value out, the sample gets what Core Location's -1 gives on iOS. */
    @Test
    fun aValueWithoutItsAccuracyCountsForNothing() {
        assertNull(sample(bearing = null).course)
        assertNull(sample(bearingAccuracy = null).course)
        assertNull(sample(altitude = null).altitude)
        assertNull(sample(altitudeAccuracy = null).altitude)
        // An accuracy of 0 is none, as on iOS, and below walking pace the course wanders.
        assertNull(sample(altitudeAccuracy = 0f).altitude)
        assertNull(sample(speed = 0.5).course)
    }

    /** A climb in miles, as the iPhone shows it: feet, and feet a minute in hundreds. */
    @Test
    fun aClimbingFlightFillsTheRow() {
        val instruments = TravelInstruments()
        for (second in 0..20) {
            instruments.record(sample(at = 1_000.0 + second, altitude = 3_000.0 + 10.0 * second))
        }
        val shown = instruments.shown(`in` = SpeedUnit.milesPerHour, at = Date(1_020.0), locale = english)
        assertEquals("NE 45°", shown.direction)
        assertEquals(45.0, shown.course)
        assertTrue(shown.directionIsCurrent)
        assertEquals(
            listOf(
                InstrumentColumn("Altitude", "10,499 ft", isCurrent = true, detail = "↑ 2,000 ft/min"),
                InstrumentColumn("Speed", "Steady", isCurrent = true, detail = ""),
            ),
            instrumentColumns(shown),
        )
    }

    /** Ten seconds after the last fix nothing is current, and the trends have gone. */
    @Test
    fun anOldFixTurnsGrey() {
        val instruments = TravelInstruments()
        for (second in 0..20) {
            instruments.record(sample(at = 1_000.0 + second, speed = 50.0 + second))
        }
        val shown = instruments.shown(`in` = SpeedUnit.kilometersPerHour, at = Date(1_030.0), locale = english)
        assertEquals("NE 45°", shown.direction)
        assertFalse(shown.directionIsCurrent)
        assertEquals(
            listOf(
                InstrumentColumn("Altitude", "3,000 m", isCurrent = false, detail = "--"),
                InstrumentColumn("Speed", "--", isCurrent = false, detail = ""),
            ),
            instrumentColumns(shown),
        )
    }

    @Test
    fun aRisingSpeedShowsItsChangeInAMinute() {
        val instruments = TravelInstruments()
        for (second in 0..20) {
            instruments.record(sample(at = 1_000.0 + second, speed = 50.0 + second))
        }
        val shown = instruments.shown(`in` = SpeedUnit.kilometersPerHour, at = Date(1_020.0), locale = english)
        assertEquals(
            listOf(
                InstrumentColumn("Altitude", "3,000 m", isCurrent = true, detail = "Level"),
                InstrumentColumn("Speed", "↑ 216 km/h", isCurrent = true, detail = "a minute"),
            ),
            instrumentColumns(shown),
        )
    }
}
