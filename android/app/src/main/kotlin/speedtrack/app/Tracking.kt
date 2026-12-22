package speedtrack.app

import speedtrack.logic.Date
import speedtrack.logic.GeoPoint
import speedtrack.logic.Journey
import speedtrack.logic.JourneyStore
import speedtrack.logic.LocationAccess
import speedtrack.logic.RouteTrack
import speedtrack.logic.SpeedReading

// What route tracking shows and does, as App/TrackingControls.swift and App/SpeedMonitor.swift do
// on iOS, in plain Kotlin, so that JVM tests reach it. SpeedMonitor holds the path, and
// TrackingControls.kt draws the buttons.

/**
 * The folder of the saved journeys in the app's own files, as Journeys in Application Support is on
 * iOS. The backup rules name it, so that the journeys go into Google's backup of the phone where a
 * screen lock encrypts it end to end, and onto a new phone.
 */
const val journeysFolder = "Journeys"

/** The button in the middle of the controls: its label, and what a screen reader says for it. */
enum class TrackingButton(val label: String, val spokenLabel: String) {
    Start("Start tracking", "Start tracking"),
    Pause("Pause", "Pause tracking"),
    Resume("Resume", "Resume tracking"),
}

/**
 * What the controls show: Start, Pause and Resume are one button that stays in the middle, so the
 * button under the finger never turns into Stop, and Stop shows at the edge once tracking started.
 */
data class ControlsShown(val button: TrackingButton, val isEnabled: Boolean, val showsStop: Boolean)

/**
 * The controls for a path in [state] while the app has [access] to location. Approximate fixes are
 * too coarse for a path, as they are for a speed, so Start needs precise access. Here Resume needs
 * it too, where iOS leaves it enabled: the service that records off screen needs access to
 * location, and a path resumed without precise fixes would record nothing.
 */
fun controlsShown(state: RouteTrack.State, access: LocationAccess): ControlsShown {
    val precise = access == LocationAccess.precise
    return when (state) {
        RouteTrack.State.off -> ControlsShown(TrackingButton.Start, isEnabled = precise, showsStop = false)
        RouteTrack.State.recording -> ControlsShown(TrackingButton.Pause, isEnabled = true, showsStop = true)
        RouteTrack.State.paused -> ControlsShown(TrackingButton.Resume, isEnabled = precise, showsStop = true)
    }
}

/**
 * What Stop asks before the path goes: whether to save it as a journey, which it offers only for a
 * path with a line to draw, or to remove it.
 */
data class StopQuestion(val offersSave: Boolean, val message: String)

fun stopQuestion(hasPath: Boolean) = StopQuestion(
    offersSave = hasPath,
    // iOS's texts, with "this phone" for "this iPhone". Journeys lists the saved ones from work
    // package 6 of ANDROID.md on.
    message = if (hasPath) "A saved journey stays on this phone, under Journeys." else "There is no path to save yet.",
)

/**
 * Writes the path being tracked into [store] as a journey that ended at [endedAt], as
 * App/TrackingControls.swift saves it: the journey once its file is written, or null when the path
 * has no line to save or its file could not be written. The path itself stays as it is: tracking
 * stops only once the journey is saved, so a failure loses nothing.
 */
fun writeJourney(route: RouteTrack, store: JourneyStore, endedAt: Date): Journey? {
    val journey = Journey(route = route, endedAt = endedAt) ?: return null
    return try {
        store.save(journey)
        journey
    } catch (_: Exception) {
        // Whatever went wrong, as on iOS, such as a full disk or a folder that cannot be made.
        null
    }
}

/**
 * The point that a fix adds to the path, as App/SpeedMonitor.swift makes it: where the fix was, the
 * speed of its [reading], and its altitude where the fix has one with a vertical accuracy above 0.
 * The instruments' sample of the fix decides that, so the path keeps the altitude that they keep.
 */
fun pathPoint(
    latitude: Double,
    longitude: Double,
    reading: SpeedReading,
    altitude: Double?,
    altitudeAccuracy: Float?,
): RouteTrack.Point = RouteTrack.Point(
    position = GeoPoint(latitude = latitude, longitude = longitude),
    speed = reading.metersPerSecond,
    altitude = instrumentSample(reading, altitude, altitudeAccuracy, bearing = null, bearingAccuracy = null).altitude,
)
