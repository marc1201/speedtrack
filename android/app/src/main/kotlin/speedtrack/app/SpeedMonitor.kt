package speedtrack.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import speedtrack.logic.Date
import speedtrack.logic.GeoPoint
import speedtrack.logic.JourneyStore
import speedtrack.logic.LocationAccess
import speedtrack.logic.RouteTrack
import speedtrack.logic.SpeedReading
import speedtrack.logic.Speedometer
import speedtrack.logic.StillnessDetector
import speedtrack.logic.TopSpeedStore
import speedtrack.logic.TravelInstruments

/**
 * Follows the phone's location and motion while the app is on screen, as App/SpeedMonitor.swift
 * does on iOS, and keeps the speed, the instruments and the position for the screen. Location
 * comes from the platform's GPS provider, never from Google Play services, which Google's map needs
 * for itself: the map draws the position that this monitor gives it. Fixes stay in memory only.
 *
 * While a path is recorded, location goes on when the app leaves the screen, with [RecordingService]
 * and its notification, and then feeds only the path and the top speed of the day, as on iOS. The
 * process has one monitor, [shared], which outlives the activity while that service runs, also when
 * the user swipes the app away, so that the screen finds the path again when it comes back.
 *
 * [askPermission] shows the system's dialog; the activity answers through [permissionAnswered].
 */
class SpeedMonitor private constructor(
    private val context: Context,
    settings: Settings,
) : LocationListener, SensorEventListener {
    val speedometer = Speedometer(store = TopSpeedStore(defaults = settings.defaults))

    var access by mutableStateOf(LocationAccess.undecided)
        private set

    /** The screen's clock, which moves every second, so that a speed that stops updating turns grey. */
    var now by mutableStateOf(Date.now())
        private set

    /**
     * Counts the changes to what the screen shows, so that it redraws for each: a fix, an altitude
     * that comes a moment after its fix, and the loss of access.
     */
    var fixes by mutableIntStateOf(0)
        private set

    /**
     * The newest fix's position and accuracy, for the map under the speed, as
     * App/SpeedMonitor.swift publishes it: set on screen only, kept in memory only, and gone with
     * the permission and whenever the app leaves the screen. iOS's map draws the position from the
     * system's own, where this map draws this one, so back on screen it waits for a new fix rather
     * than show an old one.
     */
    var location by mutableStateOf<MapFix?>(null)
        private set

    /**
     * The direction, altitude and trends under the speed, from the fixes of the last half minute,
     * which stay in memory only and are dropped whenever the app leaves the screen.
     */
    var instruments = TravelInstruments()
        private set

    /**
     * The path while tracking, which stays in memory only, as RouteTrack describes, and is written
     * nowhere until the user saves it. Each change replaces it with a changed copy, as a change to
     * the Swift struct does, so that the screen redraws.
     */
    var route by mutableStateOf(RouteTrack())
        private set

    /**
     * The saved journeys: the process's one library, which [saveJourney] saves into and the
     * Journeys tab lists. It reads their files on a thread of its own.
     */
    val journeys = JourneyLibrary(
        JourneyStore(File(context.filesDir, journeysFolder)),
        reader = { Thread(it, "Journeys").start() },
        main = context.mainExecutor,
    )

    /** Shows the system's dialog for location: the activity that is the screen sets it. */
    var askPermission: (() -> Unit)? = null

    /** Gives the altitude above sea level from Android 14 on, as iOS does, and is null below. */
    private val seaLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        SeaLevel(context)
    } else {
        null
    }

    /** Counts the drops of [instruments], so that an altitude converted after one records nothing. */
    private var drops = 0

    private val locationManager = context.getSystemService(LocationManager::class.java)
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var stillness = StillnessDetector()
    private var isOnScreen = false
    private var isFollowing = false
    private var isAsking = false
    private var answered = false
    private var askedForNotifications = false

    private val tick = object : Runnable {
        override fun run() {
            now = Date.now()
            // Android announces no change of a permission or of the location switch to an app on
            // screen in a way that covers every case, so the state is read again every second.
            refreshAccess()
            handler.postDelayed(this, 1_000)
        }
    }

    fun start() {
        isOnScreen = true
        refreshAccess()
        handler.removeCallbacks(tick)
        handler.post(tick)
        // CoreMotion's user acceleration is gravity removed, which Android's linear acceleration is.
        sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
            sensorManager.registerListener(this, it, 100_000)
        }
    }

    fun stop() {
        isOnScreen = false
        handler.removeCallbacks(tick)
        // While a path is recorded, location goes on, which RecordingService allows; otherwise it
        // ends with the screen.
        if (route.state != RouteTrack.State.recording) stopFollowing()
        sensorManager?.unregisterListener(this)
        stillness = StillnessDetector()
        dropInstruments()
        location = null
    }

    private fun dropInstruments() {
        instruments = TravelInstruments()
        drops++
    }

    /** The system's dialog came back. */
    fun permissionAnswered() {
        isAsking = false
        answered = true
        refreshAccess()
    }

    fun startTracking() = changeTracking { it.start() }

    fun pauseTracking() = changeTracking { it.pause() }

    fun resumeTracking() = changeTracking { it.resume() }

    /** Removes the path, when the user chose so at Stop, or after it was saved. */
    fun stopTracking() = changeTracking { it.stop() }

    /**
     * Saves the path as a journey, which Journeys then lists at once, and only then stops tracking,
     * so a failure loses nothing. False when it could not be saved.
     */
    fun saveJourney(): Boolean {
        writeJourney(route, journeys, endedAt = Date.now()) ?: return false
        stopTracking()
        return true
    }

    /**
     * Whether Start asks now whether the app may show notifications: on its first tap in this run,
     * as the app asks for location once a run, from Android 13 on, while they are not allowed.
     */
    fun asksForNotifications(): Boolean {
        if (askedForNotifications) return false
        askedForNotifications = true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted(Manifest.permission.POST_NOTIFICATIONS)
    }

    /**
     * Notifications were allowed: while a path is recorded, its notification shows from now on.
     * Android hands the dialog's answer to the activity while it is visible, so the service starts
     * on the screen here too, as [RecordingService.start] requires.
     */
    fun notificationsAllowed() {
        if (route.state == RouteTrack.State.recording) RecordingService.start(context)
    }

    private fun changeTracking(change: (RouteTrack) -> Unit) {
        route = route.copy().also(change)
        recordOffScreen()
    }

    /**
     * While a path is recorded, location goes on when the app leaves the screen, by Marc's decision
     * of 2026-12-05: the path then has no gap, and GPS keeps its signal, which on a plane takes long
     * to find again. RecordingService keeps it meanwhile and shows its notification, as iOS shows
     * its indicator. Paused or stopped, location ends with the screen, as it did before.
     */
    private fun recordOffScreen() {
        if (route.state == RouteTrack.State.recording) {
            RecordingService.start(context)
        } else {
            RecordingService.stop()
            if (!isOnScreen) stopFollowing()
        }
    }

    private fun refreshAccess() {
        val old = access
        access = locationAccess(
            fine = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
            answered = answered,
            locationOn = locationManager?.isLocationEnabled == true,
        )
        // Without permission no fix counts, but the last speed stays on screen.
        if (access != old && access != LocationAccess.precise && access != LocationAccess.approximate) {
            speedometer.forgetLocation()
            location = null
            dropInstruments()
            fixes++
        }
        // Without precise fixes the path cannot go on, so it waits, paused, and location no longer
        // goes on off screen.
        if (access != LocationAccess.precise && route.state == RouteTrack.State.recording) pauseTracking()
        if (isOnScreen) follow()
    }

    /**
     * Does what the current permission calls for. Only a precise location gives a speed, and the
     * GPS provider, the app's one source, needs it: an approximate one would come from the network
     * or from Google Play services, so it is not followed, and the map then shows no position.
     */
    private fun follow() {
        when (access) {
            LocationAccess.undecided -> {
                stopFollowing()
                val ask = askPermission
                if (!isAsking && ask != null) {
                    isAsking = true
                    ask()
                }
            }
            LocationAccess.precise -> startFollowing()
            else -> stopFollowing()
        }
    }

    private fun startFollowing() {
        if (isFollowing) return
        val manager = locationManager ?: return
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, this, Looper.getMainLooper())
        isFollowing = true
    }

    private fun stopFollowing() {
        if (!isFollowing) return
        locationManager?.removeUpdates(this)
        isFollowing = false
    }

    private fun granted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onLocationChanged(location: Location) {
        // As on iOS, a fix without a positive accuracy is not trusted.
        if (!location.hasAccuracy() || !(location.accuracy > 0f)) return
        // The phone's clock can be seconds off GPS time in airplane mode, so the fix's time is its
        // age on the clock that counts since boot, taken from now.
        val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1e9
        val measuredAt = Date.now().addingTimeInterval(-age.coerceAtLeast(0.0))
        val reading = SpeedReading(
            rawSpeed = if (location.hasSpeed()) location.speed.toDouble() else -1.0,
            measuredAt = measuredAt,
            deviceIsStill = stillness.isStill(at = measuredAt),
        )
        // Off screen, which happens only while a path is recorded, the speed still counts towards
        // the top speed, and the path keeps each point's speed and altitude, by Marc's word of
        // 2026-12-05.
        speedometer.record(reading)
        fixes++
        val latitude = location.latitude
        val longitude = location.longitude
        val accuracy = location.accuracy.toDouble()
        // The map's position, as the instruments, is for the screen only.
        if (isOnScreen) this.location = MapFix(GeoPoint(latitude = latitude, longitude = longitude), accuracy)
        val bearing = if (location.hasBearing()) location.bearing else null
        val bearingAccuracy = if (location.hasBearingAccuracy()) location.bearingAccuracyDegrees else null
        val dropsAtFix = drops
        altitude(location) { altitude, altitudeAccuracy ->
            if (route.state == RouteTrack.State.recording) {
                route = route.copy().also {
                    it.record(pathPoint(latitude, longitude, reading, altitude, altitudeAccuracy), accuracy)
                }
            }
            // The instruments are for the screen only. A fix whose altitude comes back after they
            // were dropped went with them.
            if (isOnScreen && dropsAtFix == drops) {
                instruments.record(instrumentSample(reading, altitude, altitudeAccuracy, bearing, bearingAccuracy))
                fixes++
            }
        }
    }

    /**
     * Gives [done] the fix's altitude and its accuracy, each null where the fix lacks it. From
     * Android 14 on the altitude is converted to sea level first, off the main thread, so it comes a
     * moment after the speed, in the order of the fixes. Below Android 14 it is the GPS's own, above
     * the WGS84 ellipsoid.
     */
    private fun altitude(location: Location, done: (altitude: Double?, accuracy: Float?) -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && seaLevel != null) {
            seaLevel.altitude(location, done)
        } else {
            done(
                if (location.hasAltitude()) location.altitude else null,
                if (location.hasVerticalAccuracy()) location.verticalAccuracyMeters else null,
            )
        }
    }

    // Android 9 and 10 have no default for these three, so a phone there calls them as they are.
    @Deprecated("Android calls it only before Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) {}

    /**
     * Location turned off for the whole phone. On screen the clock reads the access again every
     * second; off screen this alone tells, so that the path pauses there too.
     */
    override fun onProviderDisabled(provider: String) = refreshAccess()

    override fun onSensorChanged(event: SensorEvent) {
        val g = SensorManager.STANDARD_GRAVITY.toDouble()
        stillness.record(
            x = event.values[0] / g,
            y = event.values[1] / g,
            z = event.values[2] / g,
            at = Date.now(),
        )
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}

    companion object {
        /** The process's one monitor. It holds the application's context, never an activity's. */
        @SuppressLint("StaticFieldLeak")
        private var instance: SpeedMonitor? = null

        fun shared(context: Context): SpeedMonitor =
            instance ?: SpeedMonitor(context.applicationContext, Settings(context.applicationContext)).also {
                instance = it
            }
    }
}
