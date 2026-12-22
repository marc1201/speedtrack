package speedtrack.app

import java.io.File
import java.nio.file.Files
import speedtrack.logic.Date
import speedtrack.logic.GeoPoint
import speedtrack.logic.RouteTrack

// What the app's tests share: a folder of their own for the files they write, and a path as route
// tracking records one.

/** When the tests' paths start: 30 November 2026 at 00:53:20 UTC, in Date's seconds since 2001. */
const val startTime = 817_692_800.0

/** Runs [body] with a new, empty folder, and then removes the folder with whatever [body] left. */
fun <T> inTemporaryFolder(body: (File) -> T): T {
    val folder = Files.createTempDirectory("speedtrack-app-test").toFile()
    try {
        return body(folder)
    } finally {
        folder.deleteRecursively()
    }
}

/**
 * A point [step] thousandths of a degree north of the equator, so about 111 metres a step, by
 * default with a speed of [step] metres per second and an altitude of ten times [step] metres, as
 * android/logic's RouteTrackTest has it.
 */
fun stepPoint(step: Int, speed: Double? = step.toDouble(), altitude: Double? = step * 10.0) = RouteTrack.Point(
    position = GeoPoint(latitude = step / 1_000.0, longitude = 0.0),
    speed = speed,
    altitude = altitude,
)

/**
 * A path of two stretches with a pause between them, still recording, as Stop finds one: started at
 * [startingAt], with the [point]s of the steps 0 and 1 and then 5 and 6, each stretch about 111
 * metres long.
 */
fun recordedRoute(
    startingAt: Double = startTime,
    point: (step: Int) -> RouteTrack.Point = { stepPoint(it) },
) = RouteTrack().apply {
    start(at = Date(startingAt))
    record(point(0), accuracy = 5.0)
    record(point(1), accuracy = 5.0)
    pause()
    resume()
    record(point(5), accuracy = 5.0)
    record(point(6), accuracy = 5.0)
}
