package speedtrack.app

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import speedtrack.logic.Date
import speedtrack.logic.GeoPoint
import speedtrack.logic.JourneyStore
import speedtrack.logic.LocationAccess
import speedtrack.logic.RouteTrack
import speedtrack.logic.SpeedReading

class TrackingTest {
    private val startTime = 817_692_800.0

    /** A point [step] thousandths of a degree north of the equator, about 111 metres apart. */
    private fun point(step: Int) = RouteTrack.Point(
        position = GeoPoint(latitude = step / 1_000.0, longitude = 0.0),
        speed = step.toDouble(),
        altitude = step * 10.0,
    )

    /** A path of two stretches with a pause between them, still recording, as Stop finds one. */
    private fun recordedRoute() = RouteTrack().apply {
        start(at = Date(startTime))
        record(point(0), accuracy = 5.0)
        record(point(1), accuracy = 5.0)
        pause()
        resume()
        record(point(5), accuracy = 5.0)
        record(point(6), accuracy = 5.0)
    }

    private fun <T> inTemporaryFolder(body: (File) -> T): T {
        val folder = Files.createTempDirectory("tracking-test").toFile()
        try {
            return body(folder)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun startNeedsPreciseLocation() {
        assertEquals(
            ControlsShown(TrackingButton.Start, isEnabled = true, showsStop = false),
            controlsShown(RouteTrack.State.off, LocationAccess.precise),
        )
        for (access in LocationAccess.entries - LocationAccess.precise) {
            assertEquals(
                ControlsShown(TrackingButton.Start, isEnabled = false, showsStop = false),
                controlsShown(RouteTrack.State.off, access),
            )
        }
    }

    /** Stop shows once tracking has started, beside Pause while it records and Resume while paused. */
    @Test
    fun stopShowsOnceTrackingStarted() {
        for (access in LocationAccess.entries) {
            assertEquals(
                ControlsShown(TrackingButton.Pause, isEnabled = true, showsStop = true),
                controlsShown(RouteTrack.State.recording, access),
            )
            // Resume, like Start, waits for precise access, which SpeedMonitor pauses the path without.
            assertEquals(
                ControlsShown(TrackingButton.Resume, isEnabled = access == LocationAccess.precise, showsStop = true),
                controlsShown(RouteTrack.State.paused, access),
            )
        }
    }

    /** iOS's labels, and what a screen reader says for them. */
    @Test
    fun theButtonsSayWhatTheyDo() {
        assertEquals(
            listOf("Start tracking" to "Start tracking", "Pause" to "Pause tracking", "Resume" to "Resume tracking"),
            TrackingButton.entries.map { it.label to it.spokenLabel },
        )
    }

    @Test
    fun stopOffersToSaveOnlyAPathWithALine() {
        assertEquals(
            StopQuestion(offersSave = true, message = "A saved journey stays on this phone, under Journeys."),
            stopQuestion(hasPath = true),
        )
        assertEquals(StopQuestion(offersSave = false, message = "There is no path to save yet."), stopQuestion(hasPath = false))
    }

    /** One file named by the journey's id, which reads back as the path was, with no time per point. */
    @Test
    fun aSavedJourneyIsOneFileThatReadsBack() = inTemporaryFolder { root ->
        val store = JourneyStore(File(root, journeysFolder))
        val route = recordedRoute()
        val journey = assertNotNull(writeJourney(route, store, endedAt = Date(startTime + 600)))
        assertEquals(listOf("${journey.id.toString().uppercase()}.json"), store.directory.list()?.toList())
        assertEquals(listOf(journey), store.load())
        assertEquals(startTime, journey.startedAt.timeIntervalSinceReferenceDate)
        assertEquals(startTime + 600, journey.endedAt.timeIntervalSinceReferenceDate)
        assertEquals(listOf(listOf(point(0), point(1)), listOf(point(5), point(6))), journey.segments)
        // Tracking goes on until SpeedMonitor stops it, once the journey is saved.
        assertEquals(RouteTrack.State.recording, route.state)
    }

    /** A save that fails writes nothing and leaves the path as it was, so the user can try again. */
    @Test
    fun aFailedSaveKeepsThePath() = inTemporaryFolder { root ->
        // A file where the folder should be, so that the folder cannot be made.
        val folder = File(root, journeysFolder)
        folder.writeText("not a folder")
        val route = recordedRoute()
        val segments = route.segments
        assertNull(writeJourney(route, JourneyStore(folder), endedAt = Date(startTime + 600)))
        assertEquals(RouteTrack.State.recording, route.state)
        assertEquals(segments, route.segments)
        assertEquals(listOf(journeysFolder), root.list()?.toList())
        assertEquals("not a folder", folder.readText())
    }

    /**
     * The path is written nowhere until it is saved: recording writes nothing, a removed path is
     * gone, and a path of one point has no line to save.
     */
    @Test
    fun aRemovedPathLeavesNothing() = inTemporaryFolder { root ->
        val store = JourneyStore(File(root, journeysFolder))
        val removed = recordedRoute()
        assertTrue(removed.hasPath)
        removed.stop()
        assertEquals(RouteTrack.State.off, removed.state)
        assertFalse(removed.hasPath)
        assertNull(writeJourney(removed, store, endedAt = Date(startTime + 600)))
        val short = RouteTrack().apply {
            start(at = Date(startTime))
            record(point(0), accuracy = 5.0)
        }
        assertNull(writeJourney(short, store, endedAt = Date(startTime + 60)))
        assertEquals(emptyList<String>(), root.list()?.toList())
    }

    /** A point keeps the fix's speed, and an altitude only with a vertical accuracy above 0. */
    @Test
    fun aPointKeepsAnAltitudeOnlyWithItsAccuracy() {
        val reading = SpeedReading(rawSpeed = 12.5, measuredAt = Date(startTime))
        assertEquals(
            RouteTrack.Point(GeoPoint(latitude = 47.5, longitude = 8.25), speed = 12.5, altitude = 410.0),
            pathPoint(47.5, 8.25, reading, altitude = 410.0, altitudeAccuracy = 3f),
        )
        val withoutAltitude = listOf<Pair<Double?, Float?>>(
            410.0 to null,
            410.0 to 0f,
            410.0 to -1f,
            410.0 to Float.NaN,
            null to 3f,
            Double.NaN to 3f,
            Double.POSITIVE_INFINITY to 3f,
        )
        for ((altitude, accuracy) in withoutAltitude) {
            assertNull(pathPoint(47.5, 8.25, reading, altitude, accuracy).altitude, "$altitude ± $accuracy")
        }
        assertNull(pathPoint(47.5, 8.25, SpeedReading(rawSpeed = -1.0, measuredAt = Date(startTime)), 410.0, 3f).speed)
    }
}
