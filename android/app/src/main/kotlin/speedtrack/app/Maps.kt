package speedtrack.app

import com.google.android.gms.common.ConnectionResult
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.Json
import speedtrack.logic.LibreStyle
import speedtrack.logic.MapZoom
import speedtrack.logic.OverviewMap
import speedtrack.logic.RouteTrack
import speedtrack.logic.swiftMin

// What the maps show and how, as App/MapChoice.swift, App/PositionMap.swift, App/LibreMap.swift,
// App/MapParts.swift and App/Connectivity.swift decide it on iOS, in plain Kotlin, so that JVM
// tests reach it. MapParts.kt shows the chosen map, GoogleMap.kt and LibreMap.kt draw them, and
// Connectivity.kt watches the network.

/** The newest fix, for the map: where it was, and within how many metres. It stays in memory. */
class MapFix(val position: GeoPoint, val accuracy: Double)

/**
 * The maps that Settings offers, as App/MapChoice.swift, with Google's map where iOS has Apple's:
 * Google's, by Marc's word of 2026-12-09, "Google Maps for sure.", and the outlines and the
 * countries downloaded for OpenStreetMap, by his "Online + Outlines + OSM" of the same day. Their
 * explanations are iOS's, with Google's map for Apple's.
 */
enum class MapChoice(val rawValue: String, val title: String, val explanation: String) {
    Google(
        "google",
        "Google Maps",
        "Google's map, loaded over the internet. Without internet the app draws the outlines on it.",
    ),
    Outlines(
        "outlines",
        "Outlines",
        "Coastlines, borders, main roads, railways and towns, built into the app. Needs no internet.",
    ),
    OpenStreetMap(
        "openStreetMap",
        "OpenStreetMap",
        "Roads, towns and land of the countries downloaded below, over the outlines. Needs no internet once a " +
            "country is downloaded.",
    ),
    ;

    companion object {
        /** Google's map until another is chosen, as Apple's is on iOS. */
        val default = Google

        /** The choice stored as [rawValue], or the default for none or one this version lacks. */
        fun of(rawValue: String?): MapChoice = entries.firstOrNull { it.rawValue == rawValue } ?: default
    }
}

/**
 * The short notes at the top of the map. Where Google's map cannot show, the built-in outlines take
 * its place, and the note says why, as iOS's says why the map draws them. The emulator test reads
 * them too.
 */
object MapCaption {
    /** iOS's, at the top of Google's map while the phone has no internet. */
    const val offline = "No internet: built-in map"
    const val noKey = "No key for Google's map: built-in map"
    const val noPlayServices = "No Google Play services: built-in map"
    const val playServicesOff = "Google Play services is off: built-in map"
    const val playServicesOld = "Google Play services needs an update: built-in map"
    const val playServicesUpdating = "Google Play services is updating: built-in map"

    /** Where MapLibre could not set its cache to hold nothing, so the outlines do not load. */
    const val outlinesFailed = "The built-in map could not start"

    /** iOS's, on OpenStreetMap while no country is downloaded, which shows the outlines alone. */
    const val noCountry = "No country downloaded: see Settings"
}

/**
 * What the Outlines map tells the accessibility tree once MapLibre has drawn it with the outlines
 * in it, which the emulator test reads.
 */
const val outlinesDrawn = "Built-in map drawn"

/**
 * The map that shows, the note on it that says why it is not the one chosen, where it is not, or
 * that OpenStreetMap has no country yet, and the [countries] that OpenStreetMap draws, which are
 * null for every other map.
 */
data class ShownMap(val map: MapChoice, val note: String?, val countries: List<String>? = null)

/**
 * The map that shows for the [chosen] one. Google's needs the build's Maps key, and Google Play
 * services ready on the phone, which GoogleApiAvailability answers with [playServices], a code of
 * ConnectionResult; without either the outlines show, with a note that says why, never
 * OpenStreetMap. The app never offers to install, update or turn on Google Play services itself:
 * the note only says why. OpenStreetMap draws the [countries] downloaded, the URLs of their files,
 * over the outlines, which show alone while there is none, as on iOS.
 */
fun shownMap(chosen: MapChoice, hasKey: Boolean, playServices: Int, countries: List<String>): ShownMap {
    if (chosen == MapChoice.OpenStreetMap) {
        return ShownMap(chosen, note = if (countries.isEmpty()) MapCaption.noCountry else null, countries = countries)
    }
    if (chosen != MapChoice.Google) return ShownMap(chosen, note = null)
    val why = when {
        !hasKey -> MapCaption.noKey
        playServices == ConnectionResult.SUCCESS -> return ShownMap(MapChoice.Google, note = null)
        playServices == ConnectionResult.SERVICE_DISABLED -> MapCaption.playServicesOff
        playServices == ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> MapCaption.playServicesOld
        playServices == ConnectionResult.SERVICE_UPDATING -> MapCaption.playServicesUpdating
        // Missing, not genuine, or any other answer.
        else -> MapCaption.noPlayServices
    }
    return ShownMap(MapChoice.Outlines, note = why)
}

/**
 * The note on the Outlines map: [note], which says why the built-in map shows where it does, or,
 * where MapLibre [failed] to start, that the built-in map could not start, so that no note claims
 * a map that is not there.
 */
fun outlinesNote(note: String?, failed: Boolean): String? = if (failed) MapCaption.outlinesFailed else note

/**
 * Google's zoom level that shows [span] metres across a view [side] dp wide, at a latitude.
 * Google's world is 256 dp wide at zoom 0, where MapLibre's, which MapZoom counts from, is 512, so
 * Google's level is one more.
 */
fun googleZoom(span: Double, latitude: Double, side: Double): Double =
    MapZoom.zoomLevel(span = span, latitude = latitude, points = side) + 1

/**
 * What a saved journey's map shows, as iOS's GeoBox.region: the journey's area with a margin, a
 * fifth more in all, a tenth each way, around its centre.
 */
fun journeyRegion(area: GeoBox): GeoBox = GeoBox.around(
    GeoPoint(latitude = (area.south + area.north) / 2, longitude = (area.west + area.east) / 2),
    latitudeSpan = swiftMin((area.north - area.south) * 1.2, 180.0),
    longitudeSpan = swiftMin((area.east - area.west) * 1.2, 360.0),
)

/**
 * When a map fits a saved journey's area: once the map has a size, and again for a new size, as
 * when the phone turns, which the upright iPhone app never meets, unless the user has moved the map
 * since.
 */
class AreaFit {
    private var shownArea: GeoBox? = null

    /** The size in pixels that [shownArea] was fitted to. */
    private var shownSize = 0 to 0

    /** Whether the user has moved the map since the area was fitted, which a new size then keeps. */
    var moved = false

    /** Whether to fit [area] to a map [width] by [height] pixels now, which then counts as done. */
    fun due(area: GeoBox, width: Int, height: Int): Boolean {
        val size = width to height
        if (width == 0 || height == 0) return false
        if (area == shownArea && (size == shownSize || moved)) return false
        shownArea = area
        shownSize = size
        moved = false
        return true
    }
}

/**
 * Where the overview takes its lines and places from: the view, from its corners and its [center],
 * with OverviewMap.margin around it, so that the lines are there before they scroll in. A view
 * across the 180° meridian has its [east] below its [west].
 */
fun overviewArea(south: Double, west: Double, north: Double, east: Double, center: GeoPoint): GeoBox {
    val longitudeSpan = east - west
    return GeoBox.around(
        center,
        latitudeSpan = (north - south) * OverviewMap.margin,
        longitudeSpan = (if (longitudeSpan < 0) longitudeSpan + 360 else longitudeSpan) * OverviewMap.margin,
    )
}

/**
 * How a kind of the overview's lines is drawn: [color] as ARGB, [width] in dp, and [dash], the
 * lengths in dp of dash and gap in turn, empty for a solid line.
 */
data class LineStroke(val color: Int, val width: Float, val dash: List<Float> = emptyList())

/** The colours and strokes of App/PositionMap.swift, in iOS's system colours of the light mode. */
val OverviewMap.Kind.stroke: LineStroke
    get() = when (this) {
        OverviewMap.Kind.coastline, OverviewMap.Kind.lake -> LineStroke(systemBlue, 1.5f)
        OverviewMap.Kind.border -> LineStroke(systemPurple, 1.5f, listOf(6f, 4f))
        OverviewMap.Kind.railway -> LineStroke(systemBrown, 2f, listOf(2f, 3f))
        OverviewMap.Kind.road -> LineStroke(systemOrange, 2f)
    }

/** The path while tracking and of a saved journey, in iOS's red, with round caps and joins. */
val routeStroke = LineStroke(systemRed, 4f)

const val systemBlue = 0xFF007AFF.toInt()
const val systemPurple = 0xFFAF52DE.toInt()
const val systemBrown = 0xFFA2845E.toInt()
const val systemOrange = 0xFFFF9500.toInt()
const val systemRed = 0xFFFF3B30.toInt()

/** The circle of the position's accuracy, in iOS's blue, light inside and stronger at its edge. */
const val accuracyFill = 0x26007AFF
const val accuracyStroke = 0x66007AFF

/** A place's dot, in iOS's secondary grey, and its name in iOS's secondary label colour. */
const val placeDot = 0x993C3C43.toInt()
const val placeText = 0xFF3C3C43.toInt()

/**
 * When a change of the network counts for the map, as App/Connectivity.swift settles it: the
 * first state at once, and a later change only once it lasts, so that a short tunnel does not zoom
 * the map out and back. A lost network counts after [offlineAfter] seconds, and one that is back
 * only after it has held for [onlineAfter].
 */
object Settling {
    const val offlineAfter = 5.0
    const val onlineAfter = 30.0

    /**
     * Seconds after which [offline], the state just seen, counts, where [counted] counts now and is
     * null before the first: 0 for at once, and null where it changes nothing. A state seen later
     * replaces one that waits.
     */
    fun delay(counted: Boolean?, offline: Boolean): Double? = when {
        counted == null -> 0.0
        offline == counted -> null
        offline -> offlineAfter
        else -> onlineAfter
    }
}

/**
 * The style of the Outlines and OpenStreetMap maps: LibreStyle's with the [countries] downloaded,
 * none for Outlines, each the file:// URL of its file, which LibreStyle names as pmtiles://. Its
 * label font is App/MapGlyphs, which the build copies into the APK's assets, where MapLibre reads it
 * through asset:// URLs. So the style names nothing on the internet, and the app hands it to
 * MapLibre as JSON, never as an address.
 */
fun libreStyle(countries: List<String>): String =
    Json.write(LibreStyle.json(glyphs = "asset://MapGlyphs/NotoSans-{range}.pbf", countries = countries))

/** The newest fix as LibreStyle's position, from the app's own fixes, or no position. */
fun positionFeatures(fix: MapFix?): String = features(listOfNotNull(fix?.let { point(it.position) }))

/** The stretches of the path that have a line, as LibreStyle's route. */
fun routeFeatures(route: RouteTrack): String =
    features(route.segments.filter { it.size > 1 }.map { stretch -> line(stretch.map { it.position }) })

/** What LibreStyle's three outline sources hold, each as GeoJSON. */
class OutlineFeatures(val lines: String, val places: String, val countries: String)

/**
 * The outlines in [box] at MapLibre's [zoom], as App/LibreMap.swift takes them: every line, as many
 * places as Google's map shows without internet, and once the map is zoomed out far enough, the
 * names of countries, in their order of importance.
 */
fun outlineFeatures(overview: OverviewMap, box: GeoBox, zoom: Double) = OutlineFeatures(
    lines = features(
        overview.lines(`in` = box, limit = Int.MAX_VALUE).map { line(it.points, mapOf("kind" to it.kind.rawValue)) },
    ),
    places = features(
        overview.places(`in` = box, limit = OverviewMap.placeLimit).map { point(it.point, mapOf("name" to it.name)) },
    ),
    countries = features(
        overview.countryNames(`in` = box, zoom = zoom).mapIndexed { order, country ->
            point(country.point, mapOf("name" to country.name, "order" to order))
        },
    ),
)

private fun features(features: List<Map<String, Any?>>): String =
    Json.write(mapOf("type" to "FeatureCollection", "features" to features))

private fun point(at: GeoPoint, properties: Map<String, Any?> = emptyMap()) =
    feature("Point", listOf(at.longitude, at.latitude), properties)

private fun line(points: List<GeoPoint>, properties: Map<String, Any?> = emptyMap()) =
    feature("LineString", points.map { listOf(it.longitude, it.latitude) }, properties)

private fun feature(type: String, coordinates: List<Any>, properties: Map<String, Any?>) = mapOf(
    "type" to "Feature",
    "geometry" to mapOf("type" to type, "coordinates" to coordinates),
    "properties" to properties,
)
