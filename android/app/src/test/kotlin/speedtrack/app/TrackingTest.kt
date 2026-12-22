package speedtrack.app

import java.io.File
import java.util.concurrent.Executor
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
    /** A library of [store] that these tests never ask to read the files. */
    private fun library(store: JourneyStore) =
        JourneyLibrary(store, reader = Executor(Runnable::run), main = Executor(Runnable::run))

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

    /**
     * One file named by the journey's id, which reads back as the path was, with no time per point,
     * and which Journeys lists at once.
     */
    @Test
    fun aSavedJourneyIsOneFileThatReadsBack() = inTemporaryFolder { root ->
        val store = JourneyStore(File(root, journeysFolder))
        val journeys = library(store)
        val route = recordedRoute()
        val journey = assertNotNull(writeJourney(route, journeys, endedAt = Date(startTime + 600)))
        assertEquals(listOf("${journey.id.toString().uppercase()}.json"), store.directory.list()?.toList())
        assertEquals(listOf(journey), store.load())
        assertEquals(listOf(journey), journeys.journeys)
        assertEquals(startTime, journey.startedAt.timeIntervalSinceReferenceDate)
        assertEquals(startTime + 600, journey.endedAt.timeIntervalSinceReferenceDate)
        assertEquals(listOf(listOf(stepPoint(0), stepPoint(1)), listOf(stepPoint(5), stepPoint(6))), journey.segments)
        // Tracking goes on until SpeedMonitor stops it, once the journey is saved.
        assertEquals(RouteTrack.State.recording, route.state)
    }

    /**
     * A save that fails writes and lists nothing and leaves the path as it was, so the user can try
     * again.
     */
    @Test
    fun aFailedSaveKeepsThePath() = inTemporaryFolder { root ->
        // A file where the folder should be, so that the folder cannot be made.
        val folder = File(root, journeysFolder)
        folder.writeText("not a folder")
        val journeys = library(JourneyStore(folder))
        val route = recordedRoute()
        val segments = route.segments
        assertNull(writeJourney(route, journeys, endedAt = Date(startTime + 600)))
        assertEquals(emptyList(), journeys.journeys)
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
        val journeys = library(JourneyStore(File(root, journeysFolder)))
        val removed = recordedRoute()
        assertTrue(removed.hasPath)
        removed.stop()
        assertEquals(RouteTrack.State.off, removed.state)
        assertFalse(removed.hasPath)
        assertNull(writeJourney(removed, journeys, endedAt = Date(startTime + 600)))
        val short = RouteTrack().apply {
            start(at = Date(startTime))
            record(stepPoint(0), accuracy = 5.0)
        }
        assertNull(writeJourney(short, journeys, endedAt = Date(startTime + 60)))
        assertEquals(emptyList<String>(), root.list()?.toList())
        assertEquals(emptyList(), journeys.journeys)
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
