package speedtrack.logic

import java.io.FileNotFoundException
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.fail

class OverviewMapTest {
    /** The map in the app, App/OverviewMap.dat beside spec/, read once for the cases that name it. */
    private val inApp = mutableMapOf<String, OverviewMap>()

    @Test
    fun vectors() = Spec.load("OverviewMap").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf(
                "detailLimit" to OverviewMap.detailLimit,
                "smallestShare" to OverviewMap.smallestShare,
                "lineLimit" to OverviewMap.lineLimit,
                "placeLimit" to OverviewMap.placeLimit,
                "margin" to OverviewMap.margin,
                "countryNameShift" to OverviewMap.countryNameShift,
                "countryNameMaxZoom" to OverviewMap.countryNameMaxZoom,
                "empty" to mapValue(OverviewMap.empty),
            )
            "kinds" -> mapOf(
                "kinds" to OverviewMap.Kind.allCases.map { kind ->
                    mapOf("name" to kind.name, "rawValue" to kind.rawValue, "isDetail" to kind.isDetail)
                },
            )
            "kindOf" -> mapOf(
                "kinds" to input.list("rawValues").map { OverviewMap.Kind.of(Math.toIntExact(it as Long))?.name },
            )
            "around" -> {
                val view = GeoBox.around(
                    center = point(input["center"]),
                    latitudeSpan = input.double("latitudeSpan"),
                    longitudeSpan = input.double("longitudeSpan"),
                )
                mapOf("box" to boxValue(view), "latitudeSpan" to view.latitudeSpan, "longitudeSpan" to view.longitudeSpan)
            }
            "enclosing" -> mapOf("box" to boxValue(GeoBox.enclosing(input.list("points").map { point(it) })))
            "box" -> {
                val view = box(input.obj("box"))
                mapOf(
                    "latitudeSpan" to view.latitudeSpan,
                    "longitudeSpan" to view.longitudeSpan,
                    "contains" to input.list("points").map { view.contains(point(it)) },
                    "intersects" to input.list("boxes").map { view.intersects(box(it.obj())) },
                )
            }
            "equals" -> mapOf(
                "points" to input.list("points").map { pair ->
                    val (first, second) = Json.asArray(pair)!!
                    point(first) == point(second)
                },
                "boxes" to input.list("boxes").map { pair ->
                    val (first, second) = Json.asArray(pair)!!
                    box(first.obj()) == box(second.obj())
                },
            )
            "read" -> try {
                mapValue(OverviewMap(data = bytes(input.string("file"))))
            } catch (_: OverviewMap.FormatError) {
                mapOf("error" to "FormatError")
            }
            "lines" -> {
                val map = source(input)
                val view = box(input.obj("box"))
                linesValue(if ("limit" in input) map.lines(view, limit = limit(input)) else map.lines(view))
            }
            "places" -> placesValue(source(input).places(box(input.obj("box")), limit = limit(input)))
            "countryNames" -> countryNamesValue(
                source(input).countryNames(box(input.obj("box")), zoom = input.double("zoom")),
            )
            "summary" -> summary(source(input))
            "following" -> {
                val map = source(input)
                val span = input.double("span")
                val countries = map.countryNames.filter { abs(it.point.latitude) < input.double("latitudeBelow") }
                val named = countries.flatMap { country ->
                    val zoom = MapZoom.zoomLevel(
                        span = MapZoom.offlineSpan,
                        latitude = country.point.latitude,
                        points = input.double("points"),
                    )
                    val view = GeoBox.around(country.point, latitudeSpan = span, longitudeSpan = span)
                    map.countryNames(view, zoom = zoom).map { it.name }
                }
                mapOf("checked" to countries.size, "named" to named)
            }
            else -> error("no such call")
        }
    }

    /**
     * Where Swift stops the app the port throws, so no vector can show it. A scratch run of the Swift
     * code on 2026-12-09 stopped on each of these.
     */
    @Test
    fun throwsWhereSwiftStopsTheApp() {
        val noLongitude = GeoBox(south = 0.0, north = 1.0, west = Double.NaN, east = 0.0)
        val ordinary = GeoBox(south = 0.0, north = 1.0, west = 0.0, east = 1.0)
        val inside = GeoPoint(latitude = 0.5, longitude = 0.0)
        assertFailsWith<IllegalArgumentException> { noLongitude.contains(inside) }
        val pastWest = GeoBox(south = 0.0, north = 1.0, west = 200.0, east = 100.0)
        val pastEast = GeoBox(south = 0.0, north = 1.0, west = 10.0, east = -190.0)
        assertFailsWith<IllegalArgumentException> { pastWest.contains(inside) }
        assertFailsWith<IllegalArgumentException> { pastEast.contains(inside) }
        assertFailsWith<IllegalArgumentException> { ordinary.intersects(noLongitude) }
        assertFailsWith<IllegalArgumentException> {
            GeoBox(south = 0.0, north = 1.0, west = Double.NaN, east = 1.0).intersects(ordinary)
        }
        val aroundNoLongitude =
            GeoBox.around(GeoPoint(latitude = 0.0, longitude = Double.NaN), latitudeSpan = 1.0, longitudeSpan = 1.0)
        assertFailsWith<IllegalArgumentException> { aroundNoLongitude.contains(GeoPoint(latitude = 0.0, longitude = 0.0)) }

        val points = listOf(GeoPoint(latitude = 0.0, longitude = 0.0), GeoPoint(latitude = 0.5, longitude = 0.5))
        val map = OverviewMap(
            lines = listOf(
                OverviewMap.Line(id = 0, kind = OverviewMap.Kind.coastline, points = points, bounds = GeoBox.enclosing(points)),
            ),
            places = listOf(OverviewMap.Place(id = 0, name = "A", rank = 0, point = inside)),
            countryNames = listOf(OverviewMap.CountryName(id = 0, name = "A", point = inside, zooms = 0.0..10.0)),
        )
        assertFailsWith<IllegalArgumentException> { map.lines(noLongitude) }
        // Swift looks for the first place in view even to take none.
        assertFailsWith<IllegalArgumentException> { map.places(noLongitude, limit = 0) }
        assertFailsWith<IllegalArgumentException> { map.places(ordinary, limit = -1) }
        assertFailsWith<IllegalArgumentException> { map.countryNames(noLongitude, zoom = 1.0) }
    }

    @Test
    fun theFileInTheAppIsReadOnceAndAMissingOneLeavesTheMapEmpty() {
        var reads = 0
        val first = OverviewMap.bundled {
            reads++
            throw FileNotFoundException("OverviewMap.dat")
        }
        assertSame(OverviewMap.empty, first)
        val again = OverviewMap.bundled {
            reads++
            repositoryFile("App/OverviewMap.dat").readBytes()
        }
        assertSame(first, again)
        assertEquals(1, reads)
    }

    /** Equal as IEEE 754 compares, so 0.0 and -0.0 must hash alike. */
    @Test
    fun equalPointsAndBoxesHashAlike() {
        assertEquals(GeoPoint(latitude = 0.0, longitude = 0.0), GeoPoint(latitude = -0.0, longitude = -0.0))
        assertEquals(
            GeoPoint(latitude = 0.0, longitude = 0.0).hashCode(),
            GeoPoint(latitude = -0.0, longitude = -0.0).hashCode(),
        )
        assertEquals(
            GeoBox(south = 0.0, north = 1.0, west = 0.0, east = 1.0).hashCode(),
            GeoBox(south = -0.0, north = 1.0, west = -0.0, east = 1.0).hashCode(),
        )
    }

    /** The map a case names: the bytes of a file, or the path of the map in the app. */
    private fun source(input: Map<String, Any?>): OverviewMap {
        if ("path" !in input) return OverviewMap(data = bytes(input.string("file")))
        val path = input.string("path")
        return inApp.getOrPut(path) { OverviewMap(data = repositoryFile(path).readBytes()) }
    }

    private fun bytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** A limit within Kotlin's Int, as the Swift test writes them. */
    private fun limit(input: Map<String, Any?>): Int = Math.toIntExact(input.long("limit"))

    private fun point(value: Any?): GeoPoint {
        val (latitude, longitude) = (Json.asArray(value) ?: fail("$value is not a point")).map { specDouble(it, "point") }
        return GeoPoint(latitude = latitude, longitude = longitude)
    }

    private fun box(value: Map<String, Any?>) = GeoBox(
        south = value.double("south"),
        north = value.double("north"),
        west = value.double("west"),
        east = value.double("east"),
    )

    private fun pointValue(point: GeoPoint) = listOf(point.latitude, point.longitude)

    private fun boxValue(box: GeoBox) =
        mapOf("south" to box.south, "north" to box.north, "west" to box.west, "east" to box.east)

    private fun zoomsValue(zooms: ClosedFloatingPointRange<Double>) = listOf(zooms.start, zooms.endInclusive)

    private fun mapValue(map: OverviewMap): Map<String, Any?> = mapOf(
        "lines" to map.lines.map { line ->
            mapOf(
                "id" to line.id,
                "kind" to line.kind.name,
                "points" to line.points.map { pointValue(it) },
                "bounds" to boxValue(line.bounds),
            )
        },
        "places" to map.places.map { placeSample(it) },
        "countryNames" to map.countryNames.map { countryNameSample(it) },
    )

    private fun lineSample(line: OverviewMap.Line) = mapOf(
        "id" to line.id,
        "kind" to line.kind.name,
        "points" to line.points.size,
        "first" to pointValue(line.points.first()),
        "last" to pointValue(line.points.last()),
        "bounds" to boxValue(line.bounds),
    )

    private fun placeSample(place: OverviewMap.Place) =
        mapOf("id" to place.id, "name" to place.name, "rank" to place.rank, "point" to pointValue(place.point))

    private fun countryNameSample(country: OverviewMap.CountryName) = mapOf(
        "id" to country.id,
        "name" to country.name,
        "point" to pointValue(country.point),
        "zooms" to zoomsValue(country.zooms),
    )

    private fun idDigest(ids: List<Int>): String = Digest().apply { ids.forEach { add(it.toLong()) } }.hex

    /** As linesValue of the Swift test: all ids when few, else the count, kinds, digest and ends. */
    private fun linesValue(lines: List<OverviewMap.Line>): Map<String, Any?> {
        if (lines.size <= listed) return mapOf("ids" to lines.map { it.id })
        return mapOf(
            "count" to lines.size,
            "kinds" to OverviewMap.Kind.allCases.map { kind -> lines.count { it.kind == kind } },
            "idDigest" to idDigest(lines.map { it.id }),
            "first" to lineSample(lines.first()),
            "last" to lineSample(lines.last()),
        )
    }

    private fun placesValue(places: List<OverviewMap.Place>): Map<String, Any?> {
        if (places.size <= listed) return mapOf("ids" to places.map { it.id }, "names" to places.map { it.name })
        return mapOf(
            "count" to places.size,
            "idDigest" to idDigest(places.map { it.id }),
            "first" to placeSample(places.first()),
            "last" to placeSample(places.last()),
        )
    }

    private fun countryNamesValue(countries: List<OverviewMap.CountryName>): Map<String, Any?> {
        if (countries.size <= listed) return mapOf("names" to countries.map { it.name })
        return mapOf(
            "count" to countries.size,
            "idDigest" to idDigest(countries.map { it.id }),
            "first" to countryNameSample(countries.first()),
            "last" to countryNameSample(countries.last()),
        )
    }

    /** All of a map in digests, in the order the Swift test adds it, with its counts and ends. */
    private fun summary(map: OverviewMap): Map<String, Any?> {
        val lineDigest = Digest()
        for (line in map.lines) {
            lineDigest.add(line.id.toLong())
            lineDigest.add(line.kind.rawValue.toLong())
            lineDigest.add(line.points.size.toLong())
            for (point in line.points) {
                lineDigest.add(point.latitude)
                lineDigest.add(point.longitude)
            }
            for (edge in listOf(line.bounds.south, line.bounds.north, line.bounds.west, line.bounds.east)) {
                lineDigest.add(edge)
            }
        }
        val placeDigest = Digest()
        for (place in map.places) {
            placeDigest.add(place.id.toLong())
            placeDigest.add(place.rank.toLong())
            placeDigest.add(place.name)
            placeDigest.add(place.point.latitude)
            placeDigest.add(place.point.longitude)
        }
        val countryNameDigest = Digest()
        for (country in map.countryNames) {
            countryNameDigest.add(country.id.toLong())
            countryNameDigest.add(country.name)
            countryNameDigest.add(country.point.latitude)
            countryNameDigest.add(country.point.longitude)
            countryNameDigest.add(country.zooms.start)
            countryNameDigest.add(country.zooms.endInclusive)
        }
        return mapOf(
            "lines" to map.lines.size,
            "kinds" to OverviewMap.Kind.allCases.map { kind -> map.lines.count { it.kind == kind } },
            "points" to map.lines.sumOf { it.points.size },
            "places" to map.places.size,
            "countryNames" to map.countryNames.size,
            "firstLine" to lineSample(map.lines.first()),
            "lastLine" to lineSample(map.lines.last()),
            "firstPlace" to placeSample(map.places.first()),
            "lastPlace" to placeSample(map.places.last()),
            "firstCountryName" to countryNameSample(map.countryNames.first()),
            "lastCountryName" to countryNameSample(map.countryNames.last()),
            "lineDigest" to lineDigest.hex,
            "placeDigest" to placeDigest.hex,
            "countryNameDigest" to countryNameDigest.hex,
        )
    }

    /** The Digest of Tests/OverviewMapVectorTests.swift: FNV-1a over 64-bit words. */
    private class Digest {
        private var value = 0xcbf29ce484222325uL.toLong()

        fun add(int: Long) = mix(int)

        fun add(double: Double) = mix(double.toRawBits())

        /** The count of the UTF-8 bytes, then each of them. */
        fun add(text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            add(bytes.size.toLong())
            for (byte in bytes) mix(byte.toLong() and 0xFF)
        }

        val hex: String get() = java.lang.Long.toUnsignedString(value, 16)

        private fun mix(word: Long) {
            value = (value xor word) * 0x100000001b3L
        }
    }

    private companion object {
        /** The most ids or names a result lists, as in the Swift test. */
        const val listed = 24
    }
}
