package speedtrack.app

import com.google.android.gms.common.ConnectionResult
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import speedtrack.logic.GeoBox
import speedtrack.logic.GeoPoint
import speedtrack.logic.Json
import speedtrack.logic.LibreStyle
import speedtrack.logic.MapZoom
import speedtrack.logic.OverviewMap
import speedtrack.logic.RouteTrack

/** What the maps show and how, in Maps.kt. The tests run in android/app. */
class MapsTest {
    private val shared = File(checkNotNull(System.getProperty("speedtrack.sharedAssets")) { "build.gradle.kts names no folder" })

    /**
     * The outlines show as chosen, whatever the phone, and OpenStreetMap too, with the countries
     * downloaded, or with iOS's note while there is none. Google's map shows only with the build's
     * key and Google Play services ready, and otherwise the outlines show in its place, never
     * OpenStreetMap, with a note that says why: without the key nothing else counts.
     */
    @Test
    fun theChosenMapShowsWhereItCanAndTheOutlinesWhereGooglesCannot() {
        val downloaded = listOf("file:///data/user/0/vc.einszweinulleins.speedtrack/no_backup/Maps/pt-20261110.pmtiles")
        val answers = mapOf(
            ConnectionResult.SUCCESS to null,
            ConnectionResult.SERVICE_MISSING to MapCaption.noPlayServices,
            ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED to MapCaption.playServicesOld,
            ConnectionResult.SERVICE_DISABLED to MapCaption.playServicesOff,
            ConnectionResult.SERVICE_INVALID to MapCaption.noPlayServices,
            ConnectionResult.SERVICE_UPDATING to MapCaption.playServicesUpdating,
            ConnectionResult.API_UNAVAILABLE to MapCaption.noPlayServices,
        )
        for ((answer, why) in answers) {
            for (hasKey in listOf(true, false)) {
                for (countries in listOf(emptyList(), downloaded)) {
                    val outlines = ShownMap(MapChoice.Outlines, note = null)
                    assertEquals(outlines, shownMap(MapChoice.Outlines, hasKey, playServices = answer, countries))
                    val openStreetMap = ShownMap(
                        MapChoice.OpenStreetMap,
                        note = if (countries.isEmpty()) MapCaption.noCountry else null,
                        countries = countries,
                    )
                    assertEquals(openStreetMap, shownMap(MapChoice.OpenStreetMap, hasKey, playServices = answer, countries))
                    val google = shownMap(MapChoice.Google, hasKey = hasKey, playServices = answer, countries = countries)
                    val expected = when {
                        !hasKey -> ShownMap(MapChoice.Outlines, note = MapCaption.noKey)
                        why == null -> ShownMap(MapChoice.Google, note = null)
                        else -> ShownMap(MapChoice.Outlines, note = why)
                    }
                    assertEquals(expected, google, "Google's map, key $hasKey, Google Play services $answer, $countries")
                }
            }
        }
    }

    /**
     * Each note says that the built-in map shows, and no two notes are alike, nor like the state of
     * the drawn map, nor like OpenStreetMap's while it has no country, as the emulator test needs.
     */
    @Test
    fun eachNoteSaysWhyTheBuiltInMapShows() {
        val notes = listOf(
            MapCaption.offline,
            MapCaption.noKey,
            MapCaption.noPlayServices,
            MapCaption.playServicesOff,
            MapCaption.playServicesOld,
            MapCaption.playServicesUpdating,
        )
        for (note in notes) assertTrue(note.endsWith(": built-in map"), note)
        assertEquals(notes.size + 1, (notes + MapCaption.noCountry).toSet().size)
        val all = notes + MapCaption.outlinesFailed + MapCaption.noCountry
        assertTrue(all.none { outlinesDrawn in it || it in outlinesDrawn })
    }

    /**
     * Where MapLibre could not start, the Outlines map says so, also in place of a note that says
     * why the built-in map shows, which would claim a map that is not there.
     */
    @Test
    fun theOutlinesSayWhenTheyCouldNotStart() {
        assertNull(outlinesNote(null, failed = false))
        assertEquals(MapCaption.noKey, outlinesNote(MapCaption.noKey, failed = false))
        assertEquals(MapCaption.outlinesFailed, outlinesNote(null, failed = true))
        assertEquals(MapCaption.outlinesFailed, outlinesNote(MapCaption.noKey, failed = true))
    }

    /**
     * The maps under iOS's raw values where they share one, and Google's map where none is stored.
     */
    @Test
    fun aStoredChoiceComesBackAndGooglesMapIsTheDefault() {
        assertEquals(listOf("google", "outlines", "openStreetMap"), MapChoice.entries.map { it.rawValue })
        assertEquals(MapChoice.Google, MapChoice.default)
        for (choice in MapChoice.entries) assertEquals(choice, MapChoice.of(choice.rawValue))
        assertEquals(MapChoice.Google, MapChoice.of(null))
        // iOS's Apple Maps.
        assertEquals(MapChoice.Google, MapChoice.of("apple"))
        assertEquals(
            "Coastlines, borders, main roads, railways and towns, built into the app. Needs no internet.",
            MapChoice.Outlines.explanation,
        )
        assertEquals(
            "Roads, towns and land of the countries downloaded below, over the outlines. Needs no internet once a " +
                "country is downloaded.",
            MapChoice.OpenStreetMap.explanation,
        )
    }

    /**
     * The style that MapLibre gets for Outlines is LibreStyle's with no country, whose font is the
     * app's glyph files inside the APK, and it names no address on the internet, anywhere.
     */
    @Test
    fun theOutlinesStyleNamesNothingOnTheInternet() {
        val text = libreStyle(emptyList())
        assertFalse(Regex("(?i)https?:").containsMatchIn(text), text)
        val style = checkNotNull(Json.asObject(Json.parse(text)))
        assertEquals("asset://MapGlyphs/NotoSans-{range}.pbf", style["glyphs"])
        val sources = checkNotNull(Json.asObject(style["sources"]))
        assertEquals(
            listOf(
                LibreStyle.outlineSource,
                LibreStyle.outlinePlaceSource,
                LibreStyle.outlineCountrySource,
                LibreStyle.positionSource,
                LibreStyle.routeSource,
            ),
            sources.keys.toList(),
        )
        for (source in sources.values) assertEquals("geojson", checkNotNull(Json.asObject(source))["type"])
        assertEquals(setOf("version", "glyphs", "sources", "layers"), style.keys)
    }

    /**
     * With countries, the style draws each from its file on the phone, as pmtiles:// of its file://
     * URL, and still names no address on the internet: each URL in it is a country's or the font's
     * in the APK.
     */
    @Test
    fun theStyleWithCountriesNamesTheirFilesAlone() {
        val folder = "file:///data/user/0/vc.einszweinulleins.speedtrack/no_backup/Maps"
        val countries = listOf("$folder/pt-20261110.pmtiles", "$folder/nl-z12-20261222.pmtiles")
        val text = libreStyle(countries)
        assertFalse(Regex("(?i)https?:").containsMatchIn(text), text)
        val urls = mutableListOf<String>()
        fun collect(value: Any?) {
            when (value) {
                is String -> if ("://" in value) urls += value
                is Map<*, *> -> value.values.forEach(::collect)
                is List<*> -> value.forEach(::collect)
            }
        }
        collect(Json.parse(text))
        assertEquals(
            setOf("asset://MapGlyphs/NotoSans-{range}.pbf") + countries.map { "pmtiles://$it" },
            urls.toSet(),
        )
        assertTrue(urls.all { it.startsWith("pmtiles://file:///") || it.startsWith("asset://") }, "$urls")
    }

    /**
     * The glyphs in the app are App/MapGlyphs itself, all 256 ranges with their licence, which the
     * build copies under the name of the style's glyph URL: no copy is committed.
     */
    @Test
    fun theGlyphsAreTheFilesOfTheIosApp() {
        val ios = File("../../App/MapGlyphs").listFiles().orEmpty().sortedBy { it.name }
        val copied = File(shared, "MapGlyphs").listFiles().orEmpty().sortedBy { it.name }
        assertEquals(257, ios.size)
        assertEquals(ios.map { it.name }, copied.map { it.name })
        for ((original, copy) in ios.zip(copied)) assertContentEquals(original.readBytes(), copy.readBytes(), copy.name)
        for (range in 0 until 256) assertTrue(File(shared, "MapGlyphs/NotoSans-${range * 256}-${range * 256 + 255}.pbf").isFile)
        assertFalse(File("src/main/assets/MapGlyphs").exists())
    }

    /**
     * The position, the path and the outlines as GeoJSON, longitude first, with what the style
     * reads.
     */
    @Test
    fun theMapsSourcesHoldTheAppsOwnData() {
        val fix = MapFix(GeoPoint(latitude = 50.5, longitude = 7.25), accuracy = 5.0)
        assertEquals(
            """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point",""" +
                """"coordinates":[7.25,50.5]},"properties":{}}]}""",
            positionFeatures(fix),
        )
        assertEquals("""{"type":"FeatureCollection","features":[]}""", positionFeatures(null))
        // Of a stretch of one point there is no line to draw.
        val route = recordedRoute()
        val lone = RouteTrack(finished = route.segments + listOf(listOf(stepPoint(9))))
        val lines = checkNotNull(Json.asArray(checkNotNull(Json.asObject(Json.parse(routeFeatures(lone))))["features"]))
        assertEquals(2, lines.size)
        val first = checkNotNull(Json.asObject(checkNotNull(Json.asObject(lines[0]))["geometry"]))
        assertEquals("LineString", first["type"])
        assertEquals(listOf(listOf(0.0, 0.0), listOf(0.0, 0.001)), first["coordinates"])
        val overview = OverviewMap.bundled { File("../../App/OverviewMap.dat").readBytes() }
        val box = GeoBox(south = 49.0, north = 52.0, west = 5.0, east = 10.0)
        val shown = outlineFeatures(overview, box, zoom = 6.0)
        // Every line, as iOS takes them, with no limit to their number.
        val kinds = featureProperties(shown.lines).map { it["kind"] }
        assertEquals(overview.lines(`in` = box, limit = Int.MAX_VALUE).map { it.kind.rawValue.toLong() }, kinds)
        val places = featureProperties(shown.places).map { it["name"] }
        assertEquals(overview.places(`in` = box, limit = OverviewMap.placeLimit).map { it.name }, places)
        val world = GeoBox(south = -80.0, north = 80.0, west = -180.0, east = 180.0)
        val countries = featureProperties(outlineFeatures(overview, world, zoom = 2.0).countries)
        assertEquals(overview.countryNames(`in` = world, zoom = 2.0).map { it.name }, countries.map { it["name"] })
        assertEquals(countries.indices.map { it.toLong() }, countries.map { it["order"] })
        assertTrue(countries.isNotEmpty())
    }

    private fun featureProperties(collection: String): List<Map<String, Any?>> =
        checkNotNull(Json.asArray(checkNotNull(Json.asObject(Json.parse(collection)))["features"])).map {
            checkNotNull(Json.asObject(checkNotNull(Json.asObject(it))["properties"]))
        }

    /**
     * A saved journey's area is fitted once the map has a size, and again for a new size, unless
     * the user has moved the map since; a new area is always fitted.
     */
    @Test
    fun aJourneysAreaIsFittedAgainForANewSizeUnlessTheMapWasMoved() {
        val fit = AreaFit()
        val area = GeoBox(south = 50.0, north = 51.0, west = 7.0, east = 9.0)
        assertFalse(fit.due(area, width = 0, height = 600))
        assertTrue(fit.due(area, width = 400, height = 600))
        assertFalse(fit.due(area, width = 400, height = 600))
        assertTrue(fit.due(area, width = 600, height = 400))
        fit.moved = true
        assertFalse(fit.due(area, width = 400, height = 600))
        assertTrue(fit.due(GeoBox(south = 40.0, north = 41.0, west = 7.0, east = 9.0), width = 400, height = 600))
        assertFalse(fit.moved)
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
        assertContentEquals(File("../../App/OverviewMap.dat").readBytes(), File(shared, "OverviewMap.dat").readBytes())
        assertFalse(File("src/main/assets/OverviewMap.dat").exists())
    }
}
