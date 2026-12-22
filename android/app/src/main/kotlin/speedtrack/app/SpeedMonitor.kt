package speedtrack.app

import android.Manifest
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
import speedtrack.logic.Date
import speedtrack.logic.LocationAccess
import speedtrack.logic.SpeedReading
import speedtrack.logic.Speedometer
import speedtrack.logic.StillnessDetector
import speedtrack.logic.TopSpeedStore
import speedtrack.logic.TravelInstruments

/**
 * Follows the phone's location and motion while the app is on screen, as App/SpeedMonitor.swift
 * does on iOS, and keeps the speed and the instruments for the screen. Location comes from the
 * platform's GPS provider, not from Google Play services, so the app needs neither. Fixes stay in
 * memory only.
 *
 * [askPermission] shows the system's dialog; the activity answers through [permissionAnswered].
 */
class SpeedMonitor(
    private val context: Context,
    settings: Settings,
    private val askPermission: () -> Unit,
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
     * The direction, altitude and trends under the speed, from the fixes of the last half minute,
     * which stay in memory only and are dropped whenever the app leaves the screen.
     */
    var instruments = TravelInstruments()
        private set

    /** Gives the altitude above sea level from Android 14 on, as iOS does, and is null below. */
    private val seaLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        SeaLevel(context.applicationContext)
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
        stopFollowing()
        sensorManager?.unregisterListener(this)
        stillness = StillnessDetector()
        dropInstruments()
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
            dropInstruments()
            fixes++
        }
        if (isOnScreen) follow()
    }

    /**
     * Does what the current permission calls for. Only a precise location gives a speed, and the
     * app has no map yet, so an approximate one is not followed.
     */
    private fun follow() {
        when (access) {
            LocationAccess.undecided -> {
                stopFollowing()
                if (!isAsking) {
                    isAsking = true
                    askPermission()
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
        speedometer.record(reading)
        fixes++
        recordInstruments(location, reading)
    }

    /**
     * Gives the instruments the fix's course and altitude, with the time of its reading. From
     * Android 14 on the altitude is converted to sea level first, off the main thread, so it
     * reaches them a moment after the speed.
     */
    private fun recordInstruments(location: Location, reading: SpeedReading) {
        val bearing = if (location.hasBearing()) location.bearing else null
        val bearingAccuracy = if (location.hasBearingAccuracy()) location.bearingAccuracyDegrees else null
        fun record(altitude: Double?, altitudeAccuracy: Float?) {
            instruments.record(instrumentSample(reading, altitude, altitudeAccuracy, bearing, bearingAccuracy))
            fixes++
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && seaLevel != null) {
            // A fix whose altitude comes back after the instruments were dropped went with them.
            val dropsAtFix = drops
            seaLevel.altitude(location) { altitude, accuracy ->
                if (dropsAtFix == drops) record(altitude, accuracy)
            }
        } else {
            // Below Android 14 the altitude is the GPS's own, above the WGS84 ellipsoid.
            record(
                if (location.hasAltitude()) location.altitude else null,
                if (location.hasVerticalAccuracy()) location.verticalAccuracyMeters else null,
            )
        }
    }

    // Android 9 and 10 have no default for these three, so a phone there calls them as they are.
    @Deprecated("Android calls it only before Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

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
}
