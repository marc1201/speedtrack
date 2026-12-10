package speedtrack.logic

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RouteTrackTest {
    @Test
    fun vectors() = Spec.load("RouteTrack").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf(
                "worstAccuracy" to RouteTrack.worstAccuracy,
                "minimumStep" to RouteTrack.minimumStep,
                "pointLimit" to RouteTrack.pointLimit,
            )
            "distance" -> mapOf(
                "distances" to input.list("pairs").map { pair ->
                    val (first, second) = Json.asArray(pair) ?: error("a pair is not an array")
                    RouteVectors.position(first).distance(to = RouteVectors.position(second))
                },
            )
            "steps" -> {
                val route = when {
                    "finished" in input -> RouteTrack(finished = RouteVectors.segments(input["finished"]))
                    "finishedSteps" in input -> RouteTrack(
                        finished = input.list("finishedSteps").map { range ->
                            RouteVectors.steps(range).map { RouteVectors.stepPoint(it) }
                        },
                    )
                    else -> RouteTrack()
                }
                mapOf("steps" to input.list("steps").map { RouteVectors.apply(it.obj(), route) })
            }
            "equality" -> mapOf(
                "equal" to input.list("pairs").map { pair ->
                    val (first, second) = Json.asArray(pair) ?: error("a pair is not an array")
                    RouteVectors.point(first) == RouteVectors.point(second)
                },
            )
            else -> error("no such call")
        }
    }

    /** A Swift RouteTrack is a value: the copy that an assignment makes goes its own way. */
    @Test
    fun aCopyGoesItsOwnWay() {
        val route = RouteTrack()
        route.start(at = Date(0.0))
        route.record(point = RouteVectors.stepPoint(0), accuracy = 5.0)
        val copy = route.copy()
        copy.record(point = RouteVectors.stepPoint(1), accuracy = 5.0)
        copy.pause()
        assertEquals(listOf(listOf(RouteVectors.stepPoint(0))), route.segments)
        assertEquals(RouteTrack.State.recording, route.state)
        assertEquals(1L, route.revision)
        assertEquals(listOf(listOf(RouteVectors.stepPoint(0), RouteVectors.stepPoint(1))), copy.segments)
        assertEquals(RouteTrack.State.paused, copy.state)
        assertEquals(2L, copy.revision)
        // The copy counts the points it was given, so it thins at the limit, and the original not.
        val full = RouteTrack()
        full.start(at = Date(0.0))
        for (step in 0L until RouteTrack.pointLimit) full.record(point = RouteVectors.stepPoint(step), accuracy = 5.0)
        val fuller = full.copy()
        fuller.record(point = RouteVectors.stepPoint(RouteTrack.pointLimit.toLong()), accuracy = 5.0)
        assertEquals(RouteTrack.pointLimit / 2 + 1, fuller.segments.single().size)
        assertEquals(RouteTrack.pointLimit, full.segments.single().size)
    }

    /** Segments read once stay as they were, as a Swift array does, whatever the route records later. */
    @Test
    fun segmentsReadBeforeAChangeStayAsTheyWere() {
        val route = RouteTrack()
        route.start(at = Date(0.0))
        route.record(point = RouteVectors.stepPoint(0), accuracy = 5.0)
        val before = route.segments
        route.record(point = RouteVectors.stepPoint(1), accuracy = 5.0)
        route.pause()
        route.resume()
        assertEquals(listOf(listOf(RouteVectors.stepPoint(0))), before)
        assertEquals(listOf(listOf(RouteVectors.stepPoint(0), RouteVectors.stepPoint(1)), emptyList()), route.segments)
    }

    /** A finished path is copied, as Swift copies the array it is given. */
    @Test
    fun aFinishedPathIsCopied() {
        val stretch = mutableListOf(RouteVectors.stepPoint(0), RouteVectors.stepPoint(1))
        val segments = mutableListOf<List<RouteTrack.Point>>(stretch)
        val route = RouteTrack(finished = segments)
        stretch.add(RouteVectors.stepPoint(2))
        segments.add(emptyList())
        assertEquals(listOf(listOf(RouteVectors.stepPoint(0), RouteVectors.stepPoint(1))), route.segments)
    }

    /** Points compare as Swift's `==`, field by field by IEEE 754, and points that are equal hash alike. */
    @Test
    fun pointsCompareAsSwiftDoes() {
        val zero = RouteTrack.Point(position = GeoPoint(0.0, 0.0), speed = 0.0, altitude = 0.0)
        val minusZero = RouteTrack.Point(position = GeoPoint(-0.0, -0.0), speed = -0.0, altitude = -0.0)
        assertEquals(zero, minusZero)
        assertEquals(zero.hashCode(), minusZero.hashCode())
        val notANumber = RouteTrack.Point(position = GeoPoint(0.0, 0.0), speed = Double.NaN, altitude = null)
        val alsoNotANumber = RouteTrack.Point(position = GeoPoint(0.0, 0.0), speed = Double.NaN, altitude = null)
        assertNotEquals(notANumber, alsoNotANumber)
        assertNotEquals(zero, RouteTrack.Point(position = GeoPoint(0.0, 0.0), speed = null, altitude = 0.0))
    }

    /** Without a time, tracking starts now, as Swift's `.now`. */
    @Test
    fun startWithoutATimeIsNow() {
        val route = RouteTrack()
        val now = System.currentTimeMillis() / 1_000.0 - Date.timeIntervalBetween1970AndReferenceDate
        route.start()
        val startedAt = assertNotNull(route.startedAt)
        assertTrue(abs(startedAt.timeIntervalSinceReferenceDate - now) < 5.0)
    }
}

/**
 * What RouteTrackTest and JourneyTest share: a RouteTrack driven by the steps of a vector, and how
 * points and paths stand in the vector files. It mirrors RouteVectors in
 * Tests/RouteTrackVectorTests.swift.
 */
internal object RouteVectors {
    /** A point [step] thousandths of a degree north of the equator, as the Swift vectors make them. */
    fun stepPoint(step: Long) = RouteTrack.Point(
        position = GeoPoint(latitude = step.toDouble() / 1_000, longitude = 0.0),
        speed = step.toDouble(),
        altitude = step.toDouble() * 10,
    )

    /** A range of steps, as [first, last]. */
    fun steps(value: Any?): LongRange {
        val (first, last) = Json.asArray(value) ?: error("$value is not a range")
        return (first as Long)..(last as Long)
    }

    fun position(value: Any?): GeoPoint {
        val (latitude, longitude) = Json.asArray(value) ?: error("$value is not a position")
        return GeoPoint(latitude = specDouble(latitude, "latitude"), longitude = specDouble(longitude, "longitude"))
    }

    fun point(value: Any?): RouteTrack.Point {
        val fields = value.obj()
        return RouteTrack.Point(
            position = position(fields["position"]),
            speed = fields.doubleOrNull("speed"),
            altitude = fields.doubleOrNull("altitude"),
        )
    }

    fun segments(value: Any?): List<List<RouteTrack.Point>> =
        (Json.asArray(value) ?: error("$value is not a path")).map { stretch ->
            (Json.asArray(stretch) ?: error("$stretch is not a stretch")).map { point(it) }
        }

    fun value(point: RouteTrack.Point): Map<String, Any?> = mapOf(
        "position" to listOf(point.position.latitude, point.position.longitude),
        "speed" to point.speed,
        "altitude" to point.altitude,
    )

    fun value(segments: List<List<RouteTrack.Point>>): List<List<Map<String, Any?>>> =
        segments.map { stretch -> stretch.map { value(it) } }

    fun state(route: RouteTrack): Map<String, Any?> = mapOf(
        "state" to route.state.name,
        "startedAt" to route.startedAt?.timeIntervalSinceReferenceDate,
        "revision" to route.revision,
        "hasPath" to route.hasPath,
        "segments" to value(route.segments),
    )

    /** The steps of a stretch of [stepPoint]s as runs of [first step, difference, count]. */
    fun runs(stretch: List<RouteTrack.Point>): List<List<Long>> {
        val steps = stretch.map { (it.speed ?: error("a point without a step")).toLong() }
        val runs = mutableListOf<List<Long>>()
        var first = 0
        while (first < steps.size) {
            val difference = if (first + 1 < steps.size) steps[first + 1] - steps[first] else 0L
            var last = first
            while (last + 1 < steps.size && steps[last + 1] - steps[last] == difference) last++
            runs.add(listOf(steps[first], difference, (last - first + 1).toLong()))
            first = last + 1
        }
        return runs
    }

    /** Applies a step to [route], and gives its output: null for a change, and what a look shows. */
    fun apply(step: Map<String, Any?>, route: RouteTrack): Any? {
        when {
            "start" in step -> route.start(at = Date(step.double("start")))
            "pause" in step -> route.pause()
            "resume" in step -> route.resume()
            "stop" in step -> route.stop()
            "record" in step -> route.record(point = point(step["record"]), accuracy = step.double("accuracy"))
            "recordSteps" in step -> {
                for (each in steps(step["recordSteps"])) route.record(point = stepPoint(each), accuracy = 5.0)
            }
            "state" in step -> return state(route)
            "runs" in step -> return mapOf("revision" to route.revision, "runs" to route.segments.map { runs(it) })
            else -> error("no such step: $step")
        }
        return null
    }

    /** A route given the steps of a vector, for a journey: a new one, or [from] given them. */
    fun route(steps: List<Any?>, from: RouteTrack = RouteTrack()): RouteTrack =
        from.also { route -> steps.forEach { apply(it.obj(), route) } }
}
