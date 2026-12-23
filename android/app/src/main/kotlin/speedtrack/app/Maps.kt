package speedtrack.app

import com.google.android.gms.common.ConnectionResult
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.MapZoom
import speedtrack.logic.OverviewMap
import speedtrack.logic.swiftMin

// What Google's map shows and how, as App/PositionMap.swift, App/MapParts.swift and
// App/Connectivity.swift decide it on iOS, in plain Kotlin, so that JVM tests reach it.
// GoogleMap.kt draws it, and Connectivity.kt watches the network.

/** The newest fix, for the map: where it was, and within how many metres. It stays in memory. */
class MapFix(val position: GeoPoint, val accuracy: Double)

/** The short notes on the map. The emulator test reads them too. */
object MapCaption {
    /** iOS's, at the top of the map while the phone has no internet. */
    const val offline = "No internet: built-in map"
    const val noKey = "No map: this build has no key for Google's map"
    const val noPlayServices = "No map: Google's map needs Google Play services"
    const val playServicesOff = "No map: Google Play services is turned off"
    const val playServicesOld = "No map: Google Play services needs an update"
    const val playServicesUpdating = "No map while Google Play services updates"
}

/**
 * Why Google's map cannot show, as the caption that takes its place, or null where it can. It needs
 * the build's Maps key, and Google Play services ready on the phone, which GoogleApiAvailability
 * answers with [playServices], a code of ConnectionResult. The app never offers to install, update
 * or turn on Google Play services itself: the caption only says why.
 */
fun noMapCaption(hasKey: Boolean, playServices: Int): String? = when {
    !hasKey -> MapCaption.noKey
    playServices == ConnectionResult.SUCCESS -> null
    playServices == ConnectionResult.SERVICE_DISABLED -> MapCaption.playServicesOff
    playServices == ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> MapCaption.playServicesOld
    playServices == ConnectionResult.SERVICE_UPDATING -> MapCaption.playServicesUpdating
    // Missing, not genuine, or any other answer.
    else -> MapCaption.noPlayServices
}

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
