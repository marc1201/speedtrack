package speedtrack.logic

import java.util.Locale
import kotlin.math.abs

/**
 * What the row under the speed shows: the direction of travel, the altitude, and whether altitude
 * and speed are rising or falling. It comes from the fixes the speed comes from, and like them it
 * stays in memory: the last half minute only, dropped when the app leaves the screen.
 *
 * Swift's struct is copied when it is assigned, and this class is shared: the app drops the fixes by
 * making new instruments, as SpeedMonitor does. [record] replaces [samples] instead of changing the
 * list, so a list read from it stays as it was.
 */
class TravelInstruments {
    /**
     * One fix, reduced to what the row needs. Core Location marks an invalid value with a negative
     * accuracy or course, which arrives here as nil.
     *
     * On Android the app passes -1 for what a Location lacks: a bearing, its accuracy or a vertical
     * accuracy. Equality is Swift's: the values compare as numbers, so -0.0 equals 0.0 and a time
     * that is not a number equals nothing.
     */
    class Sample(
        reading: SpeedReading,
        altitude: Double,
        verticalAccuracy: Double,
        course: Double,
        courseAccuracy: Double,
    ) {
        val measuredAt: Date = reading.measuredAt

        /** Metres per second, as the speed on screen has it. */
        val speed: Double? = reading.metersPerSecond

        /**
         * Metres above sea level, from GPS. A barometer would give the cabin's pressure altitude.
         *
         * On Android a Location's altitude is above the WGS84 ellipsoid instead: the app converts it
         * to sea level from Android 14 on, and below that it can be tens of metres off (ANDROID.md).
         */
        val altitude: Double? = if (verticalAccuracy > 0.0 && altitude.isFinite()) altitude else null

        /**
         * Degrees clockwise from true north, in which the device moves over the ground. In a plane
         * that is its track: a compass needle would follow the cabin's metal, not the flight.
         */
        val course: Double?

        init {
            // Below walking pace the course wanders, so there is no direction to show.
            val isMoving = (reading.metersPerSecond ?: 0.0) >= SpeedReading.standstillSpeed
            // % is Swift's truncatingRemainder, so a course of -0.0 stays -0.0, as in Swift.
            this.course =
                if (isMoving && course.isFinite() && course >= 0.0 && courseAccuracy >= 0.0) course % 360.0 else null
        }

        override fun equals(other: Any?): Boolean =
            other is Sample &&
                measuredAt.timeIntervalSinceReferenceDate == other.measuredAt.timeIntervalSinceReferenceDate &&
                speed == other.speed && altitude == other.altitude && course == other.course

        /** Adding 0.0 turns -0.0 into 0.0, so samples that are equal hash alike. */
        override fun hashCode(): Int {
            var result = (measuredAt.timeIntervalSinceReferenceDate + 0.0).hashCode()
            result = 31 * result + (speed?.plus(0.0)).hashCode()
            result = 31 * result + (altitude?.plus(0.0)).hashCode()
            return 31 * result + (course?.plus(0.0)).hashCode()
        }

        override fun toString(): String =
            "Sample(measuredAt: ${measuredAt.timeIntervalSinceReferenceDate}, speed: $speed, altitude: $altitude, " +
                "course: $course)"
    }

    /**
     * The labels of the row. A value that is no longer current shows in grey, as the speed does.
     *
     * Swift's fields are var, which its shown sets one by one; here they are val, and [shown] sets
     * them with copy. Equality is Swift's: the courses compare as numbers, so -0.0 equals 0.0.
     */
    data class Shown(
        val direction: String = SpeedReading.unknownLabel,
        /** The compass needle's angle, nil without a direction. */
        val course: Double? = null,
        val directionIsCurrent: Boolean = false,
        val altitude: String = SpeedReading.unknownLabel,
        val altitudeIsCurrent: Boolean = false,
        val climb: String = SpeedReading.unknownLabel,
        val speedChange: String = SpeedReading.unknownLabel,
        /** What the speed change is counted over: empty unless it is a number. */
        val speedChangePeriod: String = "",
    ) {
        override fun equals(other: Any?): Boolean =
            other is Shown && direction == other.direction && course == other.course &&
                directionIsCurrent == other.directionIsCurrent && altitude == other.altitude &&
                altitudeIsCurrent == other.altitudeIsCurrent && climb == other.climb &&
                speedChange == other.speedChange && speedChangePeriod == other.speedChangePeriod

        /** Adding 0.0 turns -0.0 into 0.0, so labels that are equal hash alike. */
        override fun hashCode(): Int {
            var result = direction.hashCode()
            result = 31 * result + (course?.plus(0.0)).hashCode()
            result = 31 * result + directionIsCurrent.hashCode()
            result = 31 * result + altitude.hashCode()
            result = 31 * result + altitudeIsCurrent.hashCode()
            result = 31 * result + climb.hashCode()
            result = 31 * result + speedChange.hashCode()
            return 31 * result + speedChangePeriod.hashCode()
        }
    }

    companion object {
        /**
         * Seconds of fixes the trends look back over. An older value is not shown at all, as a
         * location no longer is.
         */
        const val window: TimeInterval = SpeedReading.locationMaximumAge

        /** Seconds the fixes of a trend must span, so that a moment of GPS noise makes none. */
        const val minimumSpan: TimeInterval = 10.0

        /**
         * Metres per second of climb or descent below which the altitude counts as level: about 100
         * feet a minute, the least a plane's instrument shows.
         */
        const val levelClimb = 0.5

        /** Metres per second gained or lost in a minute below which the speed counts as steady. */
        const val steadyChange = 1.0

        private val compassPoints = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

        private fun arrow(change: Double): String = if (change > 0.0) "↑" else "↓"
    }

    /** The fixes of the last [window] seconds, oldest first. */
    var samples: List<Sample> = emptyList()
        private set

    fun record(sample: Sample) {
        // Core Location delivers fixes in order. One that is not newer, such as a cached one, could
        // only bend a trend.
        val newest = samples.lastOrNull()
        // Swift's Date compares as its seconds do, so a time that is not a number is not <= another
        // and its fix is kept; Date.compareTo here would call the two equal and drop it.
        if (newest != null &&
            sample.measuredAt.timeIntervalSinceReferenceDate <= newest.measuredAt.timeIntervalSinceReferenceDate
        ) {
            return
        }
        samples = (samples + sample).filterNot { sample.measuredAt.timeIntervalSince(it.measuredAt) > window }
    }

    /**
     * The labels at [at] in the unit [in]. The locale is java.util.Locale, whose grouping comes from
     * the platform's number format, as in [SpeedUnit.altitudeLabel].
     */
    fun shown(`in`: SpeedUnit, at: Date, locale: Locale): Shown {
        val unit = `in`
        val now = at
        var shown = Shown()
        val directionSample = newest(Sample::course, now)
        val course = directionSample?.course
        if (directionSample != null && course != null) {
            val point = compassPoints[(swiftInt((course + 22.5) / 45.0) % 8).toInt()]
            shown = shown.copy(
                direction = "$point ${swiftInt(course.rounded()) % 360}°",
                course = course,
                directionIsCurrent = isCurrent(directionSample, now),
            )
        }
        val altitudeSample = newest(Sample::altitude, now)
        val altitude = altitudeSample?.altitude
        if (altitudeSample != null && altitude != null) {
            shown = shown.copy(
                altitude = unit.altitudeLabel(meters = altitude, locale = locale),
                altitudeIsCurrent = isCurrent(altitudeSample, now),
            )
        }
        val climb = slope(Sample::altitude, now)
        if (climb != null) {
            shown = shown.copy(
                climb = if (abs(climb) < levelClimb) {
                    "Level"
                } else {
                    "${arrow(climb)} ${unit.climbLabel(metersPerSecond = abs(climb), locale = locale)}"
                },
            )
        }
        val change = slope(Sample::speed, now)?.let { it * 60.0 }
        if (change != null) {
            shown = if (abs(change) < steadyChange) {
                shown.copy(speedChange = "Steady")
            } else {
                shown.copy(
                    speedChange = "${arrow(change)} ${unit.rateLabel(metersPerSecond = abs(change))}",
                    speedChangePeriod = "a minute",
                )
            }
        }
        return shown
    }

    private fun newest(value: (Sample) -> Double?, now: Date): Sample? =
        samples.lastOrNull { value(it) != null && now.timeIntervalSince(it.measuredAt) <= window }

    private fun isCurrent(sample: Sample, now: Date): Boolean =
        now.timeIntervalSince(sample.measuredAt) <= SpeedReading.maximumAge

    /** One value of a fix, at its time in seconds before `now` (negative). */
    private class Point(val time: Double, val value: Double)

    /** A value's fixes within the window, oldest first. */
    private fun series(value: (Sample) -> Double?, now: Date): List<Point> = samples.mapNotNull { sample ->
        val reading = value(sample)
        if (reading != null && now.timeIntervalSince(sample.measuredAt) <= window) {
            Point(time = sample.measuredAt.timeIntervalSince(now), value = reading)
        } else {
            null
        }
    }

    /**
     * How fast a value changes, per second, by least squares over the window. Only three fixes, a
     * current one and a stretch of [minimumSpan] make a trend.
     */
    private fun slope(value: (Sample) -> Double?, now: Date): Double? {
        val points = series(value, now)
        val first = points.firstOrNull()
        val last = points.lastOrNull()
        if (points.size < 3 || first == null || last == null ||
            !(-last.time <= SpeedReading.maximumAge) || !(last.time - first.time >= minimumSpan)
        ) {
            return null
        }
        val count = points.size.toDouble()
        // Summed from the first point on, as Swift's reduce does, so that the bits are the same.
        val meanTime = points.fold(0.0) { sum, point -> sum + point.time } / count
        val meanValue = points.fold(0.0) { sum, point -> sum + point.value } / count
        val covariance = points.fold(0.0) { sum, point -> sum + (point.time - meanTime) * (point.value - meanValue) }
        val variance = points.fold(0.0) { sum, point -> sum + (point.time - meanTime) * (point.time - meanTime) }
        return covariance / variance
    }
}
