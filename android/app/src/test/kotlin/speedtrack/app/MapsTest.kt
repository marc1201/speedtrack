package speedtrack.app

import com.google.android.gms.common.ConnectionResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.MapZoom
import speedtrack.logic.OverviewMap

/** What Google's map shows and how, in Maps.kt. The tests run in android/app. */
class MapsTest {
    /** Without the build's key nothing else counts; with it, Google Play services must be ready. */
    @Test
    fun theMapShowsOnlyWithTheKeyAndGooglePlayServicesReady() {
        val answers = listOf(
            ConnectionResult.SUCCESS,
            ConnectionResult.SERVICE_MISSING,
            ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED,
            ConnectionResult.SERVICE_DISABLED,
            ConnectionResult.SERVICE_INVALID,
            ConnectionResult.SERVICE_UPDATING,
        )
        for (answer in answers) assertEquals(MapCaption.noKey, noMapCaption(hasKey = false, playServices = answer))
        assertNull(noMapCaption(hasKey = true, playServices = ConnectionResult.SUCCESS))
        assertEquals(MapCaption.noPlayServices, noMapCaption(hasKey = true, playServices = ConnectionResult.SERVICE_MISSING))
        assertEquals(MapCaption.noPlayServices, noMapCaption(hasKey = true, playServices = ConnectionResult.SERVICE_INVALID))
        assertEquals(
            MapCaption.playServicesOld,
            noMapCaption(hasKey = true, playServices = ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED),
        )
        assertEquals(MapCaption.playServicesOff, noMapCaption(hasKey = true, playServices = ConnectionResult.SERVICE_DISABLED))
        assertEquals(
            MapCaption.playServicesUpdating,
            noMapCaption(hasKey = true, playServices = ConnectionResult.SERVICE_UPDATING),
        )
    }

    /** Google's world is 256 dp wide at zoom 0, half of MapLibre's, so the equator fills a view as wide. */
    @Test
    fun googlesZoomCountsFromAWorldOf256Dp() {
        val equator = 40_075_016.686
        assertEquals(0.0, googleZoom(span = equator, latitude = 0.0, side = 256.0), 1e-9)
        assertEquals(1.0, googleZoom(span = equator, latitude = 0.0, side = 512.0), 1e-9)
        assertEquals(0.0, googleZoom(span = equator / 2, latitude = 60.0, side = 256.0), 1e-9)
        assertEquals(
            MapZoom.zoomLevel(span = MapZoom.offlineSpan, latitude = 50.8, points = 360.0) + 1,
            googleZoom(span = MapZoom.offlineSpan, latitude = 50.8, side = 360.0),
        )
    }

    /**
     * As iOS's GeoBox.region: the journey's centre, and a fifth more in all, a tenth each way, up to
     * the whole world.
     */
    @Test
    fun aJourneysMapShowsItsAreaWithAMargin() {
        val region = journeyRegion(GeoBox(south = 50.0, north = 51.0, west = 7.0, east = 9.0))
        assertEquals(49.9, region.south, 1e-9)
        assertEquals(51.1, region.north, 1e-9)
        assertEquals(6.8, region.west, 1e-9)
        assertEquals(9.2, region.east, 1e-9)
        // A flight across the 180° meridian leaves points on both sides, so its area spans the world.
        val world = journeyRegion(GeoBox(south = 30.0, north = 50.0, west = -180.0, east = 180.0))
        assertEquals(-180.0, world.west)
        assertEquals(180.0, world.east)
        assertEquals(28.0, world.south, 1e-9)
        assertEquals(52.0, world.north, 1e-9)
        val polar = journeyRegion(GeoBox(south = 85.0, north = 90.0, west = 0.0, east = 10.0))
        assertEquals(90.0, polar.north)
    }

    /** The overview takes its lines from the view with half again around it, also across 180°. */
    @Test
    fun theOverviewCoversTheViewWithItsMargin() {
        val area = overviewArea(south = 50.0, west = 7.0, north = 51.0, east = 9.0, center = GeoPoint(50.5, 8.0))
        assertEquals(49.75, area.south, 1e-9)
        assertEquals(51.25, area.north, 1e-9)
        assertEquals(6.5, area.west, 1e-9)
        assertEquals(9.5, area.east, 1e-9)
        val across = overviewArea(south = -20.0, west = 178.0, north = -16.0, east = -178.0, center = GeoPoint(-18.0, -180.0))
        assertEquals(177.0, across.west, 1e-9)
        assertEquals(-177.0, across.east, 1e-9)
        assertEquals(6.0, across.longitudeSpan, 1e-9)
    }

    /** iOS's strokes and system colours of the light mode, kind by kind. */
    @Test
    fun eachKindOfLineIsDrawnAsOnIos() {
        val blue = 0xFF007AFF.toInt()
        assertEquals(LineStroke(blue, 1.5f), OverviewMap.Kind.coastline.stroke)
        assertEquals(LineStroke(blue, 1.5f), OverviewMap.Kind.lake.stroke)
        assertEquals(LineStroke(0xFFAF52DE.toInt(), 1.5f, listOf(6f, 4f)), OverviewMap.Kind.border.stroke)
        assertEquals(LineStroke(0xFFA2845E.toInt(), 2f, listOf(2f, 3f)), OverviewMap.Kind.railway.stroke)
        assertEquals(LineStroke(0xFFFF9500.toInt(), 2f), OverviewMap.Kind.road.stroke)
        assertEquals(LineStroke(0xFFFF3B30.toInt(), 4f), routeStroke)
        assertEquals(5, OverviewMap.Kind.allCases.size)
    }

    /** As App/Connectivity.swift: the first state at once, a loss after 5 s, a return after 30 s. */
    @Test
    fun aChangeOfTheNetworkCountsOnceItLasts() {
        assertEquals(0.0, Settling.delay(counted = null, offline = true))
        assertEquals(0.0, Settling.delay(counted = null, offline = false))
        assertEquals(5.0, Settling.delay(counted = false, offline = true))
        assertEquals(30.0, Settling.delay(counted = true, offline = false))
        assertNull(Settling.delay(counted = true, offline = true))
        assertNull(Settling.delay(counted = false, offline = false))
    }

    /** The overview in the app is App/OverviewMap.dat itself, which the build copies: no copy is committed. */
    @Test
    fun theOverviewIsTheFileOfTheIosApp() {
        val shared = File(checkNotNull(System.getProperty("speedtrack.sharedAssets")) { "build.gradle.kts names no folder" })
        assertContentEquals(File("../../App/OverviewMap.dat").readBytes(), File(shared, "OverviewMap.dat").readBytes())
        assertFalse(File("src/main/assets/OverviewMap.dat").exists())
    }
}
