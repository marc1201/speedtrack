package speedtrack.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import kotlin.math.ceil
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.MapZoom
import speedtrack.logic.OverviewMap
import speedtrack.logic.RouteTrack

/**
 * Google's map, as App/PositionMap.swift draws Apple's. It follows the position and zooms with the
 * speed, as MapZoom describes, with north up: it pans and zooms, and neither turns nor tilts.
 * Dragging or pinching it stops the following, and the button brings it back. Without internet
 * Google's map shows only what it kept, so it then zooms out to the overview's scale and the app
 * draws the built-in overview on top. Given an area, it shows that area instead. Its view sits in
 * an [UnsavedFrame].
 */
@Composable
fun PositionMap(fix: MapFix?, speed: Double?, route: RouteTrack, area: GeoBox?, modifier: Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val connectivity = remember { Connectivity(context) }
    DisposableEffect(connectivity) {
        connectivity.start()
        onDispose { connectivity.stop() }
    }
    val offline = connectivity.isOffline
    val zoom = remember { MapZoom() }
    var following by remember { mutableStateOf(area == null) }
    val overview = rememberOverview()
    var drawing by remember { mutableStateOf<MapDrawing?>(null) }
    val view = remember { googleMapView(context) }
    val frame = remember { UnsavedFrame(view) }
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
            if (live) drawing = MapDrawing(map, view, density, gesture = { following = false })
        }
        onDispose { live = false }
    }
    val map = drawing
    LaunchedEffect(map, offline, overview) { map?.showOverview(overview, offline) }
    LaunchedEffect(map, route) { map?.showRoute(route) }
    LaunchedEffect(map, fix) { map?.showPosition(if (area == null) fix else null) }
    LaunchedEffect(map, fix, offline, following) {
        if (map != null && fix != null && following && area == null) map.follow(fix, speed, offline, zoom)
    }
    LaunchedEffect(map, area) { if (area != null) map?.showArea(area) }
    Box(modifier) {
        AndroidView(factory = { frame }, Modifier.fillMaxSize())
        // Google's logo and its notices sit in the map's bottom corners, which must stay visible.
        MapOverlays(
            note = if (offline) MapCaption.offline else null,
            showsFollow = !following && area == null,
            follow = { following = true },
        )
    }
}

/**
 * Google's MapView with no compass, toolbar or zoom buttons, which neither turns nor tilts, so that
 * north stays up.
 */
private fun googleMapView(context: Context) = MapView(
    context,
    GoogleMapOptions()
        .compassEnabled(false)
        .mapToolbarEnabled(false)
        .zoomControlsEnabled(false)
        .rotateGesturesEnabled(false)
        .tiltGesturesEnabled(false),
)

/**
 * What the app draws on one of Google's maps, which it sets up as iOS's map is: the path, the
 * position, and without internet the overview. An overlay changes only when what it shows changes,
 * because each change costs the map a redraw. [gesture] hears of a move that the user made.
 */
private class MapDrawing(
    private val map: GoogleMap,
    private val view: MapView,
    private val density: Float,
    gesture: () -> Unit,
) {
    /** Each stretch of the path that has a line, with that line. */
    private val stretches = mutableListOf<Pair<List<RouteTrack.Point>, Polyline>>()
    private val lines = mutableMapOf<Int, Polyline>()
    private val places = mutableMapOf<Int, Marker>()
    private var accuracy: Circle? = null
    private var position: Marker? = null
    private var overview: OverviewMap? = null
    private var offline = false
    private var area: GeoBox? = null
    private val fit = AreaFit()
    private val positionIcon by lazy { BitmapDescriptorFactory.fromBitmap(positionDot()) }

    init {
        // The rest of the controls are off from the start, by googleMapView's options.
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isIndoorLevelPickerEnabled = false
        map.isBuildingsEnabled = false
        map.isTrafficEnabled = false
        map.setIndoorEnabled(false)
        // Points of interest left out, stations included, as iOS leaves out all of them: a JSON
        // style, which a map without a map ID takes.
        map.setMapStyle(MapStyleOptions(withoutPointsOfInterest))
        // The dots of the places and of the position take no tap, which would open a window.
        map.setOnMarkerClickListener { true }
        map.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                fit.moved = true
                gesture()
            }
        }
        map.setOnCameraIdleListener { drawOverview() }
        // A map that is not laid out yet has no size to fit an area to, and a new size, as when the
        // phone turns, fits it again.
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> area?.let(::showArea) }
    }

    /** Centres the map on [fix], at the span that [zoom] gives, once the map has a size. */
    fun follow(fix: MapFix, speed: Double?, offline: Boolean, zoom: MapZoom) {
        val side = minOf(view.width, view.height) / density
        if (side <= 0) return
        val span = zoom.span(speed = speed, accuracy = fix.accuracy, offline = offline)
        val level = googleZoom(span, fix.position.latitude, side.toDouble())
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(fix.position.latLng, level.toFloat()), 500, null)
    }

    /** Shows [area] with a margin, as iOS shows a saved journey, when [AreaFit] says it is due. */
    fun showArea(area: GeoBox) {
        this.area = area
        if (!fit.due(area, view.width, view.height)) return
        val region = journeyRegion(area)
        // Google's LatLng turns 180° into -180°, which would leave a region as wide as the world no
        // width at all.
        val east = if (region.east < 180.0) region.east else 179.999999
        val bounds = LatLngBounds(LatLng(region.south, region.west), LatLng(region.north, east))
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, view.width, view.height, 0))
    }

    /** The newest fix as a dot in the middle of its accuracy, from the app's own fixes. */
    fun showPosition(fix: MapFix?) {
        if (fix == null) {
            accuracy?.remove()
            accuracy = null
            position?.remove()
            position = null
            return
        }
        val at = fix.position.latLng
        val circle = accuracy
        if (circle != null) {
            circle.center = at
            circle.radius = fix.accuracy
        } else {
            accuracy = map.addCircle(
                CircleOptions().center(at).radius(fix.accuracy).zIndex(2f)
                    .fillColor(accuracyFill).strokeColor(accuracyStroke).strokeWidth(density),
            )
        }
        val dot = position
        if (dot != null) {
            dot.position = at
        } else {
            position = map.addMarker(MarkerOptions().position(at).icon(positionIcon).anchor(0.5f, 0.5f).zIndex(3f))
        }
    }

    /**
     * Draws the path's stretches in red, as iOS's route. A stretch that is still the same list
     * keeps its line: only the newest grows, and thinning makes them all new.
     */
    fun showRoute(route: RouteTrack) {
        val segments = route.segments
        for ((index, stretch) in segments.withIndex()) {
            val drawn = stretches.getOrNull(index)
            if (drawn?.first === stretch) continue
            val points = stretch.map { it.position.latLng }
            if (drawn != null) {
                drawn.second.points = points
                stretches[index] = stretch to drawn.second
            } else {
                stretches += stretch to map.addPolyline(
                    PolylineOptions().addAll(points).color(routeStroke.color).width(routeStroke.width * density)
                        .startCap(RoundCap()).endCap(RoundCap()).jointType(JointType.ROUND).zIndex(1f),
                )
            }
        }
        while (stretches.size > segments.size) stretches.removeAt(stretches.lastIndex).second.remove()
    }

    fun showOverview(overview: OverviewMap?, offline: Boolean) {
        this.overview = overview
        this.offline = offline
        drawOverview()
    }

    /**
     * Online, Google's map is better than the overview, whose lines would sit beside Google's. The
     * lines and places in and around the view, as App/PositionMap.swift takes them.
     */
    private fun drawOverview() {
        val overview = overview
        val box = if (offline && overview != null) visibleArea() else null
        val shownLines = if (overview != null && box != null) overview.lines(`in` = box) else emptyList()
        val shownPlaces = if (overview != null && box != null) {
            overview.places(`in` = box, limit = OverviewMap.placeLimit)
        } else {
            emptyList()
        }
        val lineIds = shownLines.mapTo(HashSet()) { it.id }
        lines.keys.filter { it !in lineIds }.forEach { lines.remove(it)?.remove() }
        for (line in shownLines) {
            if (line.id in lines) continue
            val stroke = line.kind.stroke
            val options = PolylineOptions().addAll(line.points.map { it.latLng }).color(stroke.color)
                .width(stroke.width * density).zIndex(0f)
            if (stroke.dash.isNotEmpty()) {
                options.pattern(
                    stroke.dash.mapIndexed { index, length ->
                        if (index % 2 == 0) Dash(length * density) else Gap(length * density)
                    },
                )
            }
            lines[line.id] = map.addPolyline(options)
        }
        val placeIds = shownPlaces.mapTo(HashSet()) { it.id }
        places.keys.filter { it !in placeIds }.forEach { places.remove(it)?.remove() }
        for (place in shownPlaces) {
            if (place.id in places) continue
            val (icon, anchor) = placeLabel(place.name)
            val marker = MarkerOptions().position(place.point.latLng).icon(icon).anchor(0.5f, anchor).zIndex(1f)
            map.addMarker(marker)?.let { places[place.id] = it }
        }
    }

    /** The view with the overview's margin around it. */
    private fun visibleArea(): GeoBox {
        val bounds = map.projection.visibleRegion.latLngBounds
        val center = map.cameraPosition.target
        return overviewArea(
            south = bounds.southwest.latitude,
            west = bounds.southwest.longitude,
            north = bounds.northeast.latitude,
            east = bounds.northeast.longitude,
            center = GeoPoint(latitude = center.latitude, longitude = center.longitude),
        )
    }

    /** The position's dot, 16 dp across, blue in a white ring, as iOS marks the user. */
    private fun positionDot(): Bitmap {
        val size = ceil(16 * density).toInt()
        val bitmap = createBitmap(size, size)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(bitmap).apply {
            paint.color = Color.WHITE
            drawCircle(size / 2f, size / 2f, size / 2f, paint)
            paint.color = systemBlue
            drawCircle(size / 2f, size / 2f, size / 2f - 3 * density, paint)
        }
        return bitmap
    }

    /**
     * A place's dot, 6 dp across in iOS's grey, with its name under it on a white halo, as Apple's
     * map labels one, and where in its height the dot's centre lies, where the marker is anchored.
     */
    private fun placeLabel(name: String): Pair<BitmapDescriptor, Float> {
        val dot = 6 * density
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12 * density
            color = placeText
            textAlign = Paint.Align.CENTER
        }
        val halo = Paint(text).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3 * density
            strokeJoin = Paint.Join.ROUND
            color = Color.WHITE
        }
        val metrics = text.fontMetrics
        val width = ceil(maxOf(dot, text.measureText(name) + halo.strokeWidth)).toInt()
        val baseline = dot + 2 * density + halo.strokeWidth / 2 - metrics.ascent
        val height = ceil(baseline + metrics.descent + halo.strokeWidth / 2).toInt()
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).apply {
            drawCircle(width / 2f, dot / 2, dot / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = placeDot })
            drawText(name, width / 2f, baseline, halo)
            drawText(name, width / 2f, baseline, text)
        }
        return BitmapDescriptorFactory.fromBitmap(bitmap) to dot / 2 / height
    }
}

/** The labels of points of interest and of stations hidden, in the JSON of Google's styles. */
private const val withoutPointsOfInterest =
    """[{"featureType":"poi","elementType":"labels","stylers":[{"visibility":"off"}]},""" +
        """{"featureType":"transit.station","elementType":"labels","stylers":[{"visibility":"off"}]}]"""

private val GeoPoint.latLng: LatLng
    get() = LatLng(latitude, longitude)
