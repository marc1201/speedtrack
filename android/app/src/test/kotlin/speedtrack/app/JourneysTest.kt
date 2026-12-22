package speedtrack.app

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import speedtrack.logic.Date
import speedtrack.logic.Journey
import speedtrack.logic.SpeedUnit

class JourneysTest {
    private val english: Locale = Locale.forLanguageTag("en-US")
    private val german: Locale = Locale.forLanguageTag("de-DE")

    /**
     * Dates in UTC and in one fixed form, so that each label shows which moment it is. The phone
     * writes them in its own language and time zone.
     */
    private val dates = object : DateLabels {
        override fun day(millisSince1970: Long) = utc("yyyy-MM-dd", millisSince1970)

        override fun dayAndTime(millisSince1970: Long) = utc("yyyy-MM-dd HH:mm", millisSince1970)

        private fun utc(pattern: String, millisSince1970: Long): String =
            SimpleDateFormat(pattern, Locale.ROOT)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(java.util.Date(millisSince1970))
    }

    /**
     * The journey of a [recordedRoute], which started at [startTime], on 30 November 2026 at
     * 00:53:20 UTC, and stopped ten minutes later: two stretches of one step each, about 111
     * metres, at an altitude of 400 metres and at [speeds] metres per second in turn.
     */
    private fun journey(vararg speeds: Double?): Journey {
        val route = recordedRoute { step -> stepPoint(step, speed = speeds[step % speeds.size], altitude = 400.0) }
        return assertNotNull(Journey(route = route, endedAt = Date(startTime + 600)))
    }

    /** As on iOS: when it started, and how far and fast it went, in the unit chosen. */
    @Test
    fun aRowShowsWhenItStartedAndHowFarAndFast() {
        val journey = journey(10.0, 25.0)
        assertEquals(
            JourneyRow("2026-11-30 00:53", "0.2 km, top speed 90 km/h"),
            journeyRow(journey, SpeedUnit.kilometersPerHour, english, dates),
        )
        assertEquals(
            JourneyRow("2026-11-30 00:53", "0.1 mi, top speed 56 mph"),
            journeyRow(journey, SpeedUnit.milesPerHour, english, dates),
        )
        // A pace shows its system's speed, and the distance follows the phone's language.
        assertEquals(
            JourneyRow("2026-11-30 00:53", "0,2 km, top speed 90 km/h"),
            journeyRow(journey, SpeedUnit.minutesPerKilometer, german, dates),
        )
        // Without a speed at any point, the distance alone.
        assertEquals(
            JourneyRow("2026-11-30 00:53", "0.2 km"),
            journeyRow(journey(null), SpeedUnit.kilometersPerHour, english, dates),
        )
    }

    /** As on iOS: the day as the title, then when it ran, how far it went and how fast. */
    @Test
    fun aPageShowsWhenItRanHowFarAndHowFast() {
        assertEquals(
            JourneyDetail(
                title = "2026-11-30",
                facts = listOf(
                    "Started" to "2026-11-30 00:53",
                    "Stopped" to "2026-11-30 01:03",
                    "Distance" to "0.2 km",
                    "Top speed" to "90 km/h",
                ),
            ),
            journeyDetail(journey(10.0, 25.0), SpeedUnit.kilometersPerHour, english, dates),
        )
        // The top speed only where a point had a speed.
        assertEquals(
            JourneyDetail(
                title = "2026-11-30",
                facts = listOf("Started" to "2026-11-30 00:53", "Stopped" to "2026-11-30 01:03", "Distance" to "0.1 mi"),
            ),
            journeyDetail(journey(null), SpeedUnit.minutesPerMile, english, dates),
        )
    }
}
