package speedtrack.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.sources.GeoJsonSource
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.LibreStyle
import speedtrack.logic.MapZoom
import speedtrack.logic.RouteTrack

/**
 * The Outlines and OpenStreetMap maps, as App/LibreMap.swift draws them with MapLibre: the built-in
 * overview, and for OpenStreetMap the [countries] downloaded over it, from the app's own files
 * alone, so they need no internet and load nothing. [countries] is null for Outlines. Like Google's
 * map it follows the position and zooms with the speed, as MapZoom describes, with north up: it
 * pans and zooms, and neither turns nor tilts. Dragging or pinching it stops the following, and the
 * button brings it back. Given an area, as for a saved journey, it shows that area instead. [note]
 * says why it shows in place of Google's map, where it does, or that OpenStreetMap has no country
 * yet, unless MapLibre could not start, which its note says.
 *
 * The map is light in dark mode too, as on iOS, so what lies on it stays light to be read.
 */
@Composable
fun LibreMap(
    fix: MapFix?,
    speed: Double?,
    route: RouteTrack,
    area: GeoBox?,
    note: String?,
    countries: List<String>?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { LibreSetup.start(context) }
    // Other countries build the map anew, as a switch of tabs does, where iOS loads a new style into
    // its map: the style is read again, and the following and a pan start over.
    var following by remember(countries) { mutableStateOf(area == null) }
    var drawn by remember(countries) { mutableStateOf(false) }
    val state = if (drawn) outlinesDrawn else null
    MaterialTheme(colorScheme = lightColorScheme()) {
        Box(modifier.semantics { state?.let { stateDescription = it } }) {
            if (LibreSetup.ready) {
                key(countries) {
                    OutlinesView(
                        fix,
                        speed,
                        route,
                        area,
                        countries,
                        following,
                        gesture = { following = false },
                        drawn = { drawn = true },
                    )
                }
            }
            MapOverlays(
                note = outlinesNote(note, failed = LibreSetup.failed),
                showsFollow = !following && area == null,
                follow = { following = true },
            )
            if (!countries.isNullOrEmpty()) OpenStreetMapCredit(Modifier.align(Alignment.BottomStart))
        }
    }
}

/**
 * The credit that OpenStreetMap's licence asks for on the map itself, as on iOS, which hands the
 * address of OpenStreetMap's copyright page to the browser on a tap, and does nothing else.
 */
@Composable
private fun OpenStreetMapCredit(modifier: Modifier) {
    val context = LocalContext.current
    Text(
        "© OpenStreetMap",
        modifier
            .padding(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
            .clickable(role = Role.Button) { context.openInBrowser(openStreetMapCopyright) }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelSmall,
    )
}

/**
 * MapLibre, set up once in the process before its first map, as ANDROID.md's Maps says. Its
 * ambient cache, which would keep what it loaded, holds nothing, so that nothing of a map stays on
 * the phone, and it counts the phone as offline, so that it would load nothing even if a style
 * named an address. [ready] turns true once the cache is set, and only then does a map load.
 */
private object LibreSetup {
    var ready by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        MapLibre.getInstance(context.applicationContext)
        MapLibre.setConnected(false)
        OfflineManager.getInstance(context).setMaximumAmbientCacheSize(
            0,
            object : OfflineManager.FileSourceCallback {
                override fun onSuccess() {
                    ready = true
                }

                override fun onError(message: String) {
                    failed = true
                }
            },
        )
    }
}

/**
 * MapLibre's view of the outlines and the [countries], in an [UnsavedFrame], with the app's data in
 * its style's sources. Its options leave out the compass and the logo, and the button of the
 * credits, which would list the credits that the country files name, with links that the app does
 * not choose: the outlines' credit stands in Licences, and OpenStreetMap's on the map and in
 * Licences.
 */
@Composable
private fun OutlinesView(
    fix: MapFix?,
    speed: Double?,
    route: RouteTrack,
    area: GeoBox?,
    countries: List<String>?,
    following: Boolean,
    gesture: () -> Unit,
    drawn: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val overview = rememberOverview()
    val zoom = remember { MapZoom() }
    val view = remember {
        MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context)
                // A TextureView, which the map's rounded corners clip, as they would not clip a
                // SurfaceView.
                .textureMode(true)
                .rotateGesturesEnabled(false)
                .tiltGesturesEnabled(false)
                .compassEnabled(false)
                .logoEnabled(false)
                .attributionEnabled(false)
                .actionJournalEnabled(false),
        )
    }
    val frame = remember { UnsavedFrame(view) }
    var drawing by remember { mutableStateOf<OutlinesDrawing?>(null) }
    var resting by remember { mutableStateOf<CameraRest?>(null) }
    MapViewLifecycle(
        view,
        create = { view.onCreate(null) },
        start = view::onStart,
        resume = view::onResume,
        pause = view::onPause,
        stop = view::onStop,
        destroy = view::onDestroy,
    )
    DisposableEffect(view) {
        // A map that comes after the view was taken down is not set up.
        var live = true
        view.getMapAsync { map ->
            // The style as JSON, never as an address, with its sources empty until the app fills
            // them.
            if (live) {
                map.setStyle(Style.Builder().fromJson(libreStyle(countries.orEmpty()))) { style ->
                    if (live) drawing = OutlinesDrawing(map, style, view, density, gesture, rest = { resting = it }, drawn)
                }
            }
        }
        onDispose { live = false }
    }
    val map = drawing
    LaunchedEffect(map, overview, resting) {
        val at = resting
        if (map != null && overview != null && at != null) {
            map.showOutlines(withContext(Dispatchers.Default) { outlineFeatures(overview, at.area, at.zoom) })
        }
    }
    LaunchedEffect(map, route) { map?.showRoute(withContext(Dispatchers.Default) { routeFeatures(route) }) }
    LaunchedEffect(map, fix) { map?.showPosition(if (area == null) fix else null) }
    LaunchedEffect(map, fix, following) {
        if (map != null && fix != null && following && area == null) {
            map.follow(fix, speed, zoom, outlinesOnly = countries == null)
        }
    }
    LaunchedEffect(map, area) { if (area != null) map?.showArea(area) }
    AndroidView(factory = { frame }, Modifier.fillMaxSize())
}

/**
 * Where the camera came to rest: the view with the overview's margin around it, and MapLibre's
 * zoom.
 */
private data class CameraRest(val area: GeoBox, val zoom: Double)

/**
 * What the app draws on the Outlines and OpenStreetMap maps, into the sources of its style, from
 * its own data alone: the outlines in and around the view, the path and the position. [gesture]
 * hears of a move that the user made, [rest] where the camera came to rest, and [drawn] that
 * MapLibre drew the map in full with the outlines in it.
 */
private class OutlinesDrawing(
    private val map: MapLibreMap,
    private val style: Style,
    private val view: MapView,
    private val density: Float,
    gesture: () -> Unit,
    private val rest: (CameraRest) -> Unit,
    drawn: () -> Unit,
) {
    private var area: GeoBox? = null
    private val fit = AreaFit()

    /**
     * Whether outlines went to the map, and whether MapLibre took them in, which it does a moment
     * later, once it has read their GeoJSON on a thread of its own, and says as a change of their
     * source. Only a map that MapLibre has drawn in full after that shows them.
     */
    private var outlinesHanded = false
    private var outlinesTaken = false

    init {
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                fit.moved = true
                gesture()
            }
        }
        map.addOnCameraIdleListener(::cameraRested)
        view.addOnSourceChangedListener { id ->
            if (id == LibreStyle.outlineSource && outlinesHanded) outlinesTaken = true
        }
        // MapLibre says that it finished rendering the map once per style only, as its first load
        // ends, which comes before the outlines. Idle it says it is each time it has drawn the map
        // in full with nothing left to load.
        view.addOnDidBecomeIdleListener { if (outlinesTaken) drawn() }
        // A map that is not laid out yet has no size to fit an area to, and a new size, as when the
        // phone turns, fits it again and shows more or less of the outlines.
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            area?.let(::showArea)
            cameraRested()
        }
        cameraRested()
    }

    /**
     * Centres the map on [fix], at the span that [zoom] gives, once the map has a size: for
     * Outlines, which are [outlinesOnly], the wider span, as on iOS.
     */
    fun follow(fix: MapFix, speed: Double?, zoom: MapZoom, outlinesOnly: Boolean) {
        val side = minOf(view.width, view.height) / density
        if (side <= 0) return
        // The outlines are drawn for wide views, as on Google's map without internet.
        val span = zoom.span(speed = speed, accuracy = fix.accuracy, offline = outlinesOnly)
        val level = MapZoom.zoomLevel(span = span, latitude = fix.position.latitude, points = side.toDouble())
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(fix.position.latLng, level), 500)
    }

    /**
     * Shows [area] with 24 dp around it, as iOS shows a saved journey, when [AreaFit] says it is
     * due.
     */
    fun showArea(area: GeoBox) {
        this.area = area
        if (!fit.due(area, view.width, view.height)) return
        val bounds = LatLngBounds.from(minOf(area.north, 90.0), area.east, maxOf(area.south, -90.0), area.west)
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, (24 * density).roundToInt()))
    }

    fun showPosition(fix: MapFix?) {
        source(LibreStyle.positionSource)?.setGeoJson(positionFeatures(fix))
    }

    fun showRoute(features: String) {
        source(LibreStyle.routeSource)?.setGeoJson(features)
    }

    fun showOutlines(features: OutlineFeatures) {
        // Before the hand-over, so that a change of the source still counts if MapLibre were to
        // say so at once.
        outlinesHanded = true
        source(LibreStyle.outlineSource)?.setGeoJson(features.lines)
        source(LibreStyle.outlinePlaceSource)?.setGeoJson(features.places)
        source(LibreStyle.outlineCountrySource)?.setGeoJson(features.countries)
    }

    private fun cameraRested() {
        val camera = map.cameraPosition
        val center = camera.target ?: return
        val bounds = map.projection.visibleRegion.latLngBounds
        val shown = overviewArea(
            south = bounds.latitudeSouth,
            west = bounds.longitudeWest,
            north = bounds.latitudeNorth,
            east = bounds.longitudeEast,
            center = GeoPoint(latitude = center.latitude, longitude = center.longitude),
        )
        rest(CameraRest(shown, camera.zoom))
    }

    private fun source(id: String): GeoJsonSource? = style.getSourceAs(id)
}

private val GeoPoint.latLng: LatLng
    get() = LatLng(latitude, longitude)
