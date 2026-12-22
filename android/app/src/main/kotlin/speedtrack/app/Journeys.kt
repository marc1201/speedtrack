package speedtrack.app

import java.util.Locale
import speedtrack.logic.Date
import speedtrack.logic.Journey
import speedtrack.logic.SpeedUnit

// What the Journeys tab shows, as App/JourneysView.swift shows it on iOS, without Android's
// framework, so that JVM tests reach it. JourneysScreen.kt draws it, and JourneyLibrary holds the
// journeys.

/**
 * How the phone writes a moment, given in milliseconds since 1970: [day] alone, as iOS's
 * `formatted(date: .abbreviated, time: .omitted)`, and [dayAndTime], as its
 * `formatted(date: .abbreviated, time: .shortened)`.
 */
interface DateLabels {
    fun day(millisSince1970: Long): String

    fun dayAndTime(millisSince1970: Long): String
}

/** A journey in the list: when it started, and under it how far and how fast it went. */
data class JourneyRow(val started: String, val summary: String)

fun journeyRow(journey: Journey, unit: SpeedUnit, locale: Locale, dates: DateLabels) = JourneyRow(
    started = dates.dayAndTime(journey.startedAt.millisSince1970),
    summary = journey.summary(`in` = unit, locale = locale),
)

/**
 * A journey's page besides its map, as App/JourneysView.swift's JourneyDetail: the day it started
 * as the title, and the facts under the map, each a title and its value. The top speed is there
 * only where a point had a speed.
 */
data class JourneyDetail(val title: String, val facts: List<Pair<String, String>>)

fun journeyDetail(journey: Journey, unit: SpeedUnit, locale: Locale, dates: DateLabels) = JourneyDetail(
    title = dates.day(journey.startedAt.millisSince1970),
    facts = listOfNotNull(
        "Started" to dates.dayAndTime(journey.startedAt.millisSince1970),
        "Stopped" to dates.dayAndTime(journey.endedAt.millisSince1970),
        "Distance" to unit.distanceLabel(meters = journey.distance, locale = locale),
        journey.topSpeed?.let { "Top speed" to unit.rateLabel(metersPerSecond = it) },
    ),
)

/** Milliseconds since 1970, as Android counts the time. */
private val Date.millisSince1970: Long
    get() = (timeIntervalSince1970 * 1_000).toLong()
