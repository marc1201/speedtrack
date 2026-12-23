package speedtrack.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.altitude.AltitudeConverter
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import speedtrack.logic.CountryMap
import speedtrack.logic.Date
import speedtrack.logic.GeoPoint
import speedtrack.logic.Journey
import speedtrack.logic.LocationAccess
import speedtrack.logic.RouteTrack
import speedtrack.logic.SpeedReading
import speedtrack.logic.SpeedUnit
import speedtrack.logic.Speedometer
import speedtrack.logic.TopSpeedStore
import speedtrack.logic.TravelInstruments
import speedtrack.logic.distance

/**
 * The emulator test of ci/android-build-test.sh, which runs it on Actions in a headless emulator of
 * Android 16, once for each scenario: `am instrument -w -e scenario train|flight|tracking`. It runs
 * in the app's own process and needs nothing but the Android framework, so no test library: it
 * feeds the platform's GPS provider one full fix a second through a test provider, which the script
 * allows with the app-op mock_location, and it reads and taps the app's screen through the
 * accessibility nodes that UiAutomation sees, as a screen reader would. Each check and each tap is
 * a line that am instrument prints for the summary, and the last line says whether the scenario
 * passed. The rides are synthetic, never a real trip, because anyone signed in to GitHub can read
 * the run.
 *
 * The texts it expects come from where the app takes them: the logic of android/logic, given what
 * the fixes carry, and the labels of [TrackingButton]. Only the texts that the app writes inline
 * stand here as its screen shows them.
 */
class EmulatorTest : Instrumentation() {
    private var scenario = ""
    private var checks = 0
    private var failures = 0
    private lateinit var gps: LocationManager
    private val converter by lazy { AltitudeConverter() }

    /** The unit of the rides, which [run] sets in the app whatever the locale's measurement system. */
    private val unit = SpeedUnit.kilometersPerHour

    /** The locale that the app formats its numbers for: the emulator's, in the app's own process. */
    private val locale: Locale
        get() = Locale.getDefault()

    /** Metres in a degree of latitude, as RouteTrack measures the distance between two points. */
    private val metersPerDegree =
        GeoPoint(latitude = 0.0, longitude = 0.0).distance(to = GeoPoint(latitude = 1.0, longitude = 0.0))

    /** Where the next fix is, and when the last one went out, on the clock that counts since boot. */
    private var latitude = 0.0
    private var longitude = 0.0
    private var lastFix = 0L

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        scenario = arguments?.getString("scenario").orEmpty()
        start()
    }

    override fun onStart() {
        super.onStart()
        val passed = try {
            run()
            failures == 0
        } catch (failure: Exception) {
            report("  FAIL  ${failure.message ?: failure}")
            showSystem()
            false
        } finally {
            // The emulator's own GPS comes back, if the test provider was ever added.
            try {
                if (::gps.isInitialized) gps.removeTestProvider(LocationManager.GPS_PROVIDER)
            } catch (_: IllegalArgumentException) {
            }
        }
        val result = if (passed) "$scenario: passed, $checks checks" else "$scenario: failed"
        finish(
            if (passed) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString(REPORT_KEY_STREAMRESULT, result) },
        )
    }

    private fun run() {
        val ride: () -> Unit = when (scenario) {
            "train" -> ::train
            "flight" -> ::flight
            "tracking" -> ::tracking
            else -> error("there is no scenario \"$scenario\"")
        }
        // Each scenario starts as a new day would: no top speed yet, and in the test's unit.
        targetContext.getSharedPreferences(settingsFile, Context.MODE_PRIVATE).edit()
            .remove(TopSpeedStore.speedKey)
            .remove(TopSpeedStore.timeKey)
            .commit()
        Settings(targetContext).unit = unit
        Settings(targetContext).map = MapChoice.default
        // The test provider takes the place of the emulator's GPS before the app asks it for fixes,
        // so that no fix but the test's reaches the app.
        gps = targetContext.getSystemService(LocationManager::class.java)
        gps.addTestProvider(
            LocationManager.GPS_PROVIDER,
            ProviderProperties.Builder()
                .setHasSatelliteRequirement(true)
                .setHasAltitudeSupport(true)
                .setHasSpeedSupport(true)
                .setHasBearingSupport(true)
                .setPowerUsage(ProviderProperties.POWER_USAGE_HIGH)
                .setAccuracy(ProviderProperties.ACCURACY_FINE)
                .build(),
        )
        gps.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
        // Every window, so that a dialog counts too, and every node, also those a screen reader skips.
        uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        startActivitySync(
            Intent(Intent.ACTION_MAIN)
                .setClass(targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        ride()
        // The video ends on what the app shows last.
        SystemClock.sleep(2_000)
    }

    /** A train that accelerates to 300 km/h, then goes through a tunnel where no fix comes for 10 seconds. */
    private fun train() {
        report("train: from a standstill to 300 km/h, then 10 seconds in a tunnel without a fix")
        startAt(50.79, 7.2)
        val course = 135.0
        expect("before the first fix", status(sinceFix = null), topSpeed(kmh = null), seconds = 10.0)
        // The debug APK has no Maps key, so Google's map, which is chosen, gives way to the
        // built-in outlines, with a note that says why: Google's map is never drawn here. MapLibre
        // draws the outlines, which the map then tells the accessibility tree.
        expect("the map's note", MapCaption.noKey)
        expect("the built-in map", outlinesDrawn, seconds = 30.0)
        fix(0.0, course, 60.0)
        expect("standing", speed(0.0), status(sinceFix = 0.0))
        for (second in 1..30) {
            fix(second * 10.0, course, 60.0)
            if (second == 15) expect("accelerating", speed(150.0))
        }
        expect("at full speed", speed(300.0), status(sinceFix = 0.0))
        repeat(10) { fix(300.0, course, 60.0) }
        // After 5 seconds without a fix the speed is no longer current: it stays on screen, in grey,
        // and the line under it says why.
        expect("in the tunnel", speed(300.0), status(sinceFix = SpeedReading.maximumAge + 1), seconds = 8.0)
        fix(300.0, course, 60.0, afterSeconds = 10)
        expect("out of the tunnel", speed(300.0), status(sinceFix = 0.0))
        repeat(9) { fix(300.0, course, 60.0) }
        expect("at the end", topSpeed(kmh = 300.0))
        openStreetMapWithoutCountries()
    }

    /**
     * Settings lists every country of the app's CountryMaps.json with its Download button, and
     * offers OpenStreetMap, which with no country downloaded shows the outlines, with iOS's note
     * that says so. The test downloads nothing: maps.1201.de's budget is for users. It leaves the
     * stored choice of map as it found it.
     */
    private fun openStreetMapWithoutCountries() {
        val countries = CountryMap.all(targetContext.assets.open("CountryMaps.json").use { it.readBytes() })
        check(countries.isNotEmpty()) { "the app lists no country" }
        val chosen = Settings(targetContext).map
        try {
            // The tabs' names and the Download buttons' labels stand here as the app writes them,
            // in SpeedtrackApp.kt and SettingsScreen.kt.
            tap("Settings")
            scrollTo("Settings offers OpenStreetMap", MapChoice.OpenStreetMap.title)
            tap(MapChoice.OpenStreetMap.title)
            val rows = countries.flatMap { listOf(it.title, "Download ${it.title}") }
            scrollTo("Settings lists every country", *rows.toTypedArray())
            tap("Speed")
            expect("OpenStreetMap without a country", MapCaption.noCountry, seconds = 5.0)
            expect("the outlines on it", outlinesDrawn, seconds = 30.0)
        } finally {
            Settings(targetContext).map = chosen
        }
    }

    /** A flight at 900 km/h and 11,000 m above sea level, heading north-east. */
    private fun flight() {
        report("flight: 900 km/h at 11,000 m, heading north-east")
        startAt(50.05, 8.57)
        val kmh = 900.0
        val course = 45.0
        val altitude = 11_000.0
        val steady = steadyInstruments(kmh, course, altitude)
        for (second in 0..19) {
            fix(kmh, course, altitude)
            // The app converts the altitude to sea level on a thread of its own, the first time
            // after loading the geoid's model, so it may come a while after the speed. The trends
            // need fixes over 10 seconds.
            if (second == 0) expect("the first fix", speed(kmh), steady.direction, steady.altitude, seconds = 5.0)
            if (second == 12) expect("12 seconds on", steady.climb, steady.speedChange)
        }
        expect("at the end", topSpeed(kmh))
    }

    /** Start tracking, ten fixes 25 metres apart, Stop, save the journey, and the Journeys tab lists it. */
    private fun tracking() {
        report("tracking: Start tracking, ten fixes at 90 km/h, Stop, save the journey, then Journeys")
        startAt(38.72, -9.14)
        fix(90.0, 0.0, 20.0)
        expect("the first fix", speed(90.0), status(sinceFix = 0.0))
        tap(TrackingButton.Start.spokenLabel)
        expect("tracking", TrackingButton.Pause.spokenLabel)
        // The fixes since Start, recorded as the app records them, make the journey it is to save.
        val path = RouteTrack().apply { start() }
        repeat(10) { fix(90.0, 0.0, 20.0, path = path) }
        // The app writes Stop's label, its question and the tabs' names inline, in
        // TrackingControls.kt and SpeedtrackApp.kt, so they stand here as its screen shows them.
        tap("Stop tracking")
        expect("the question at Stop", "Stop tracking?", "Save the journey", seconds = 3.0)
        tap("Save the journey")
        expect("saved", TrackingButton.Start.spokenLabel, seconds = 3.0)
        tap("Journeys")
        val journey = checkNotNull(Journey(route = path, endedAt = Date.now())) { "the fixes made no path" }
        expect("on Journeys", journey.summary(`in` = unit, locale = locale), seconds = 5.0)
    }

    private fun startAt(latitude: Double, longitude: Double) {
        this.latitude = latitude
        this.longitude = longitude
    }

    /**
     * Sends a fix [afterSeconds] after the last one, the first at once, at [kmh] on [course] degrees
     * and [aboveSeaLevel] metres, having moved on at that speed meanwhile. A GPS gives the height
     * above the WGS84 ellipsoid, so the fix carries that, which the app converts back to sea level.
     * A [path] records the fix as the app's path does while tracking.
     */
    private fun fix(
        kmh: Double,
        course: Double,
        aboveSeaLevel: Double,
        afterSeconds: Int = 1,
        path: RouteTrack? = null,
    ) {
        val first = lastFix == 0L
        if (!first) {
            val wait = lastFix + afterSeconds * 1_000L - SystemClock.elapsedRealtime()
            if (wait > 0) SystemClock.sleep(wait)
            move(metersPerSecond(kmh) * afterSeconds, course)
        }
        val location = Location(LocationManager.GPS_PROVIDER).also {
            it.latitude = latitude
            it.longitude = longitude
            it.altitude = aboveSeaLevel + geoidHeight()
            it.speed = metersPerSecond(kmh).toFloat()
            it.bearing = course.toFloat()
            it.accuracy = 4f
            it.verticalAccuracyMeters = 6f
            it.speedAccuracyMetersPerSecond = 0.3f
            it.bearingAccuracyDegrees = 2f
            it.time = System.currentTimeMillis()
            it.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        lastFix = SystemClock.elapsedRealtime()
        gps.setTestProviderLocation(LocationManager.GPS_PROVIDER, location)
        path?.record(
            RouteTrack.Point(
                position = GeoPoint(latitude = latitude, longitude = longitude),
                speed = location.speed.toDouble(),
                altitude = aboveSeaLevel,
            ),
            accuracy = location.accuracy.toDouble(),
        )
        // Android drops a test fix without a word while mock locations are not allowed.
        if (first) {
            check(waitUntil(2.0) { gps.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.isMock == true }) {
                "the GPS took no test fix: the app-op mock_location is not allowed"
            }
        }
    }

    /** Moves the position [meters] on [course] degrees, on the sphere that RouteTrack measures on. */
    private fun move(meters: Double, course: Double) {
        latitude += meters * cos(course * PI / 180) / metersPerDegree
        longitude += meters * sin(course * PI / 180) / (metersPerDegree * cos(latitude * PI / 180))
    }

    /** Metres of the geoid above the WGS84 ellipsoid where the position is, from the system's model. */
    private fun geoidHeight(): Double {
        val probe = Location("geoid").also {
            it.latitude = latitude
            it.longitude = longitude
            it.altitude = 0.0
        }
        converter.addMslAltitudeToLocation(targetContext, probe)
        return -probe.mslAltitudeMeters
    }

    /** Metres per second at [kmh], which a fix carries. */
    private fun metersPerSecond(kmh: Double) = kmh / 3.6

    /** The speed on screen at [kmh], as SpeedUnit writes it. */
    private fun speed(kmh: Double): String = unit.label(metersPerSecond = metersPerSecond(kmh))

    /**
     * The line under the speed with precise access, as LocationAccess words it, [sinceFix] seconds
     * after the newest fix, or before any fix where that is null.
     */
    private fun status(sinceFix: Double?): String {
        val now = Date.now()
        val newest = sinceFix?.let { SpeedReading(rawSpeed = 0.0, measuredAt = now.addingTimeInterval(-it)) }
        return LocationAccess.precise.message(`for` = newest ?: SpeedReading.unknown, at = now)
    }

    /**
     * The line of the day's top speed, as Speedometer words it, once a fix had [kmh], or before any
     * fix where that is null.
     */
    private fun topSpeed(kmh: Double?): String {
        val now = Date.now()
        val speedometer = Speedometer()
        if (kmh != null) speedometer.record(SpeedReading(rawSpeed = metersPerSecond(kmh), measuredAt = now))
        return speedometer.topSpeedLine(`in` = unit, at = now)
    }

    /**
     * The row under the speed, as TravelInstruments fills it, after steady fixes at [kmh] on [course]
     * degrees and [altitude] metres above sea level that span as many seconds as a trend needs. The
     * direction and the altitude are the same from the first such fix on.
     */
    private fun steadyInstruments(kmh: Double, course: Double, altitude: Double): TravelInstruments.Shown {
        val instruments = TravelInstruments()
        val now = Date.now()
        for (second in TravelInstruments.minimumSpan.toInt() downTo 0) {
            val measuredAt = now.addingTimeInterval(-second.toDouble())
            val reading = SpeedReading(rawSpeed = metersPerSecond(kmh), measuredAt = measuredAt)
            instruments.record(
                TravelInstruments.Sample(
                    reading,
                    altitude = altitude,
                    verticalAccuracy = 6.0,
                    course = course,
                    courseAccuracy = 2.0,
                ),
            )
        }
        return instruments.shown(`in` = unit, at = now, locale = locale)
    }

    /**
     * Checks that the app's screen shows every one of [texts] within [seconds], as one line of the
     * summary for [moment]. A number must be a node's whole text, such as the speed; other texts may
     * stand inside a node's text, where Compose merges a column into one node.
     */
    private fun expect(moment: String, vararg texts: String, seconds: Double = 0.9) {
        checks++
        var shown = emptyList<String>()
        val found = waitUntil(seconds) {
            shown = screen().map { it.first }
            texts.all { text -> shown.any { it == text || text.any { c -> !c.isDigit() } && text in it } }
        }
        val expected = texts.joinToString { "\"$it\"" }
        if (found) {
            report("  ok    $moment: $expected")
        } else {
            failures++
            val showed = shown.distinct().joinToString(" | ").ifEmpty { "nothing" }
            report("  FAIL  $moment: $expected; the app showed $showed; ${appState()}")
            showSystem()
        }
    }

    /**
     * Taps what says [label], or the nearest node around it that takes a tap, once it is enabled:
     * the first such, so that a text that takes none, such as Settings' header "Speed" above the
     * tab of that name, does not stand in the way.
     */
    private fun tap(label: String) {
        var tappedNode: AccessibilityNodeInfo? = null
        val tapped = waitUntil(5.0) {
            val node = screen().filter { it.first == label }.firstNotNullOfOrNull { (_, found) ->
                generateSequence(found) { it.parent }.firstOrNull { it.isClickable }
            }
            tappedNode = node
            node != null && node.isEnabled && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        check(tapped) { "nothing that says \"$label\" could be tapped; ${appState()}" }
        // Which node took the tap, so that a tap that lands on the wrong one shows in the summary.
        val node = tappedNode
        report("  tap   \"$label\", on ${node?.className} \"${node?.contentDescription ?: node?.text}\"")
    }

    /**
     * Checks that the app's screen shows every one of [texts], each as a node's whole text, as one
     * line of the summary for [moment], scrolling forward as far as it must, and stays where the
     * last of them shows. Compose leaves what lies outside the screen out of the accessibility
     * tree, so the test scrolls as a screen reader does, and waits for each scroll to end.
     */
    private fun scrollTo(moment: String, vararg texts: String) {
        checks++
        val seen = mutableSetOf<String>()
        var scrolls = 0
        while (true) {
            SystemClock.sleep(700)
            seen += screen().map { it.first }
            if (texts.all { it in seen }) {
                report("  ok    $moment: ${texts.joinToString { "\"$it\"" }}")
                return
            }
            if (scrolls++ == 20) break
            if (scrollable()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) != true) break
        }
        failures++
        val missing = texts.filter { it !in seen }.joinToString { "\"$it\"" }
        report("  FAIL  $moment: $missing not found; the app showed ${seen.joinToString(" | ")}; ${appState()}")
        showSystem()
    }

    /** The first node of the app's windows that scrolls, such as Settings' column. */
    private fun scrollable(): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isScrollable) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let(::find)?.let { return it }
            return null
        }
        return uiAutomation.windows.firstNotNullOfOrNull { window ->
            window.root?.takeIf { it.packageName?.toString() == targetContext.packageName }?.let(::find)
        }
    }

    /**
     * What the app's own monitor holds, for a line that failed: the changes it counted, which a fix
     * adds to, its access to location and the path's state, read on the main thread, where the app
     * changes them. A main thread that does not answer within 2 seconds is itself what went wrong,
     * so then the line says where it stands.
     */
    private fun appState(): String {
        var state = ""
        val read = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            val monitor = SpeedMonitor.shared(targetContext)
            state = "the app counted ${monitor.fixes} changes, access ${monitor.access}, " +
                "tracking ${monitor.route.state}"
            read.countDown()
        }
        if (read.await(2, TimeUnit.SECONDS)) return state
        val frames = Looper.getMainLooper().thread.stackTrace.take(8).joinToString(" < ")
        return "the app's main thread did not answer within 2 seconds, at $frames"
    }

    /** Whether a failure of this scenario showed already what the system holds of the app. */
    private var systemShown = false

    /**
     * After the first failed line of a scenario, what the system holds of the app's location while
     * the app still runs: its request to the location service and the app-op of precise location.
     */
    private fun showSystem() {
        if (systemShown) return
        systemShown = true
        val app = targetContext.packageName
        try {
            val lines = shell("dumpsys location") { app in it } +
                shell("dumpsys appops --package $app") { "FINE_LOCATION" in it || "Reject" in it }
            for (line in lines) report("  |     ${line.trim()}")
        } catch (failure: Exception) {
            // The scenario failed already: its result line matters more than these.
            report("  |     the system's state could not be read: $failure")
        }
    }

    /** At most 20 lines of [command], which the shell runs, that [keep] keeps. */
    private fun shell(command: String, keep: (String) -> Boolean): List<String> =
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command)).bufferedReader()
            .useLines { lines -> lines.filter(keep).take(20).toList() }

    /** Every text, description and state that the app's windows show, a dialog's included, with its node. */
    private fun screen(): List<Pair<String, AccessibilityNodeInfo>> {
        // UiAutomation keeps the nodes it read and renews one only when an accessibility event says
        // that it changed, which Compose may not send while UiAutomation alone listens, so a kept
        // node could show the screen as it was. Each look reads it afresh.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) uiAutomation.clearCache()
        val found = mutableListOf<Pair<String, AccessibilityNodeInfo>>()
        fun collect(node: AccessibilityNodeInfo) {
            for (label in listOf(node.text, node.contentDescription, node.stateDescription)) {
                if (!label.isNullOrEmpty()) found += label.toString() to node
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let(::collect)
        }
        for (window in uiAutomation.windows) {
            window.root?.takeIf { it.packageName?.toString() == targetContext.packageName }?.let(::collect)
        }
        return found
    }

    /** Whether [condition] holds within [seconds], asked every 100 ms. */
    private fun waitUntil(seconds: Double, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + (seconds * 1_000).toLong()
        while (!condition()) {
            if (SystemClock.uptimeMillis() >= deadline) return false
            SystemClock.sleep(100)
        }
        return true
    }

    /** A line of the summary, which am instrument prints at once. */
    private fun report(line: String) {
        sendStatus(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, "$line\n") })
    }
}
