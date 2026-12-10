package speedtrack.logic

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The path taken while tracking, which the map draws. Start begins it, a pause leaves a gap that
 * the line does not cross, and Stop removes it, once the user has chosen whether to keep it as a
 * [Journey]. Until then it stays in memory only, so it is also gone when iOS ends the app.
 *
 * On Android it is gone when the system ends the app's process. Swift's RouteTrack is a struct,
 * which every assignment copies: here [copy] makes that copy, and [segments] is a list that no later
 * change alters, as a Swift array is a value.
 */
class RouteTrack() {
    enum class State {
        off,
        recording,
        paused,
    }

    /**
     * Where a fix was, with its speed and altitude, which a saved journey keeps too (Marc,
     * 2026-12-05).
     *
     * Equal as Swift's synthesized `==` is: field by field as IEEE 754 compares, so 0.0 equals -0.0, a
     * NaN equals nothing, and a missing speed or altitude equals only a missing one. Swift's Point is
     * also Codable, for the journeys that are saved; [JourneyStore] writes and reads it.
     */
    class Point(
        val position: GeoPoint,
        /** Metres per second, null without a valid speed. */
        val speed: Double?,
        /** Metres above sea level, from GPS, null without a valid altitude. */
        val altitude: Double?,
    ) {
        override fun equals(other: Any?): Boolean =
            other is Point && position == other.position && speed == other.speed && altitude == other.altitude

        /** Adding 0.0 turns -0.0 into 0.0, so points that are equal hash alike. */
        override fun hashCode(): Int =
            31 * (31 * position.hashCode() + (speed?.plus(0.0)).hashCode()) + (altitude?.plus(0.0)).hashCode()

        override fun toString(): String = "Point(position: $position, speed: $speed, altitude: $altitude)"
    }

    companion object {
        /**
         * Metres of horizontal accuracy beyond which a fix is left out, so that a poor fix after a
         * tunnel, or an approximate one, draws no spike.
         */
        const val worstAccuracy = 50.0

        /** Metres a fix must lie from the last point, so that a phone standing still adds none. */
        const val minimumStep = 10.0

        /**
         * Points kept at most, so that a long flight still draws quickly. Past it every second point
         * goes, which halves the detail of the path so far but keeps its shape and the ends of each
         * stretch.
         */
        const val pointLimit = 5_000
    }

    var state = State.off
        private set

    /** When tracking started, null while it is off. */
    var startedAt: Date? = null
        private set

    /** The stretches recorded, oldest first, each drawn as a line of its own. */
    var segments: List<List<Point>> = emptyList()
        private set

    /** Goes up whenever the path changes, so that a map redraws it only then. */
    var revision = 0L
        private set

    private var pointCount = 0

    /** A path that is no longer recorded, such as a saved journey's, for a map to draw. */
    constructor(finished: List<List<Point>>) : this() {
        // Copied, as Swift copies the array it is given.
        segments = finished.map { it.toList() }
        pointCount = segments.sumOf { it.size }
    }

    /** Whether a stretch has a line to draw, which a journey needs to be worth saving. */
    val hasPath: Boolean
        get() = segments.any { it.size > 1 }

    /** [at] is now unless given, as Swift's `.now`. */
    fun start(at: Date = Date.now()) {
        if (state != State.off) return
        state = State.recording
        startedAt = at
        segments = listOf(emptyList())
    }

    fun pause() {
        if (state != State.recording) return
        state = State.paused
    }

    fun resume() {
        if (state != State.paused) return
        state = State.recording
        if (segments.lastOrNull()?.isEmpty() == false) {
            segments = segments.plusElement(emptyList())
        }
    }

    fun stop() {
        if (state == State.off) return
        state = State.off
        startedAt = null
        segments = emptyList()
        pointCount = 0
        revision += 1
    }

    /** Adds a fix taken within [accuracy] metres. */
    fun record(point: Point, accuracy: Double) {
        // As Swift's guard: an accuracy that is not a number fails it too.
        if (!(state == State.recording && accuracy > 0.0 && accuracy <= worstAccuracy)) return
        val stretch = segments.lastIndex
        if (stretch < 0) return
        val last = segments[stretch].lastOrNull()
        if (last != null && last.position.distance(to = point.position) < minimumStep) return
        segments = segments.subList(0, stretch).plusElement(segments[stretch] + point)
        pointCount += 1
        if (pointCount > pointLimit) {
            thin()
        }
        revision += 1
    }

    /**
     * The copy that a Swift assignment makes of this struct: whatever happens to either afterwards
     * leaves the other as it was.
     */
    fun copy(): RouteTrack {
        val copy = RouteTrack()
        copy.state = state
        copy.startedAt = startedAt
        copy.segments = segments
        copy.revision = revision
        copy.pointCount = pointCount
        return copy
    }

    /** Drops every second point of each stretch, keeping its first and last. */
    private fun thin() {
        segments = segments.map { points ->
            if (points.size <= 2) {
                points
            } else {
                (0 until points.size - 1 step 2).map { points[it] } + points[points.size - 1]
            }
        }
        pointCount = segments.sumOf { it.size }
    }
}

/**
 * Metres along the Earth's surface to another point, on a sphere of the Earth's mean radius:
 * within half a percent, which is plenty between two fixes.
 *
 * As Swift's `min(1, x)`, a haversine that is not a number counts as 1, so a point that is not a
 * number lies half the world away from every other.
 */
fun GeoPoint.distance(to: GeoPoint): Double {
    val other = to
    val radian = PI / 180
    val latitudeChange = (other.latitude - latitude) * radian
    val longitudeChange = (other.longitude - longitude) * radian
    val haversine = sin(latitudeChange / 2) * sin(latitudeChange / 2) +
        cos(latitude * radian) * cos(other.latitude * radian) *
        sin(longitudeChange / 2) * sin(longitudeChange / 2)
    return 2 * 6_371_000.0 * asin(swiftMin(1.0, sqrt(haversine)))
}
