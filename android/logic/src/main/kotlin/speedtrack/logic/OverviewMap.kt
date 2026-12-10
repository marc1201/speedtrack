package speedtrack.logic

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.abs

/**
 * A point on the Earth in degrees. The map logic uses it instead of CoreLocation's type, so it
 * builds and is tested where CoreLocation does not exist.
 *
 * Equal as Swift's synthesized `==` is: field by field as IEEE 754 compares, so 0.0 equals -0.0 and
 * a point with a NaN equals no point, itself included. Swift's GeoPoint is also Codable, for the
 * journeys that are saved, as an object with the keys `latitude` and `longitude`; Kotlin derives no
 * coding, so the code that saves a journey writes and reads that object itself.
 */
class GeoPoint(val latitude: Double, val longitude: Double) {
    override fun equals(other: Any?): Boolean =
        other is GeoPoint && latitude == other.latitude && longitude == other.longitude

    override fun hashCode(): Int = 31 * ieeeHash(latitude) + ieeeHash(longitude)

    override fun toString(): String = "GeoPoint(latitude: $latitude, longitude: $longitude)"
}

/**
 * A range of latitude and longitude. It crosses the 180° meridian when [west] is greater than
 * [east]. The lines of the overview map never do, because Natural Earth splits them there.
 *
 * Equal as Swift's synthesized `==` is, as [GeoPoint] is. Where Swift stops the app, this throws
 * IllegalArgumentException: [contains] and [intersects] on a box that crosses the meridian from a
 * [west] past 180 or to an [east] before -180, or that has a NaN longitude, once the latitudes do
 * not already rule the answer out.
 */
class GeoBox(val south: Double, val north: Double, val west: Double, val east: Double) {
    val latitudeSpan: Double get() = north - south
    val longitudeSpan: Double get() = if (west <= east) east - west else 360.0 - west + east

    fun contains(point: GeoPoint): Boolean =
        south <= point.latitude && point.latitude <= north &&
            longitudes.any { it.contains(point.longitude) }

    fun intersects(other: GeoBox): Boolean =
        south <= other.north && other.south <= north &&
            longitudes.any { mine -> other.longitudes.any { mine.overlaps(it) } }

    private val longitudes: List<LongitudeRange>
        get() = if (west <= east) {
            listOf(LongitudeRange(west, east))
        } else {
            listOf(LongitudeRange(west, 180.0), LongitudeRange(-180.0, east))
        }

    override fun equals(other: Any?): Boolean =
        other is GeoBox && south == other.south && north == other.north && west == other.west && east == other.east

    override fun hashCode(): Int =
        31 * (31 * (31 * ieeeHash(south) + ieeeHash(north)) + ieeeHash(west)) + ieeeHash(east)

    override fun toString(): String = "GeoBox(south: $south, north: $north, west: $west, east: $east)"

    /**
     * Swift's `ClosedRange<Double>`, made by `lowerBound...upperBound`, which stops the app unless
     * lowerBound <= upperBound, so also on a NaN, where Kotlin's `..` makes an empty range. Its
     * bounds are plain doubles, so every comparison is IEEE 754's, as Swift's, where 0.0 equals -0.0.
     */
    private class LongitudeRange(val lowerBound: Double, val upperBound: Double) {
        init {
            require(lowerBound <= upperBound) { "Range requires lowerBound <= upperBound" }
        }

        fun contains(element: Double): Boolean = element >= lowerBound && element <= upperBound

        fun overlaps(other: LongitudeRange): Boolean =
            !(other.upperBound < lowerBound || upperBound < other.lowerBound)
    }

    companion object {
        /** The box around a center. A box as wide as the world covers every longitude. */
        fun around(center: GeoPoint, latitudeSpan: Double, longitudeSpan: Double): GeoBox {
            val south = swiftMax(center.latitude - latitudeSpan / 2, -90.0)
            val north = swiftMin(center.latitude + latitudeSpan / 2, 90.0)
            if (!(longitudeSpan < 360.0)) return GeoBox(south = south, north = north, west = -180.0, east = 180.0)
            return GeoBox(
                south = south,
                north = north,
                west = normalized(center.longitude - longitudeSpan / 2),
                east = normalized(center.longitude + longitudeSpan / 2),
            )
        }

        /** The smallest box around points that do not cross the 180° meridian. */
        fun enclosing(points: List<GeoPoint>): GeoBox = GeoBox(
            south = points.map { it.latitude }.swiftMin() ?: 0.0,
            north = points.map { it.latitude }.swiftMax() ?: 0.0,
            west = points.map { it.longitude }.swiftMin() ?: 0.0,
            east = points.map { it.longitude }.swiftMax() ?: 0.0,
        )

        private fun normalized(longitude: Double): Double {
            val turned = (longitude + 180.0) % 360.0
            return (if (turned < 0.0) turned + 360.0 else turned) - 180.0
        }
    }
}

/** A hash that agrees with IEEE 754 equality, where 0.0 and -0.0 are equal. */
private fun ieeeHash(value: Double): Int = if (value == 0.0) 0 else value.hashCode()

/**
 * The map the app draws when Apple's map has no internet: coastlines, borders, lakes, the larger
 * railways and roads, places, and the names of countries, from Natural Earth, which is in the
 * public domain. `tools/build-overview-map.py` makes the file and describes its format.
 */
class OverviewMap(
    val lines: List<Line>,
    /** The most important first. */
    val places: List<Place>,
    /** The most important first. */
    val countryNames: List<CountryName>,
) {
    /**
     * Reads the file format of `tools/build-overview-map.py`.
     *
     * @throws FormatError when the file is damaged.
     */
    constructor(data: ByteArray) : this(read(data))

    private constructor(parts: Triple<List<Line>, List<Place>, List<CountryName>>) :
        this(parts.first, parts.second, parts.third)

    /** In the order the file sorts lines, the most important first. */
    enum class Kind(val rawValue: Int) {
        coastline(1),
        border(2),
        lake(3),
        railway(4),
        road(5);

        /** Too small to read and too many to draw in a wide view. */
        val isDetail: Boolean get() = this == railway || this == road

        companion object {
            /** Every kind, in the order of their raw values. */
            val allCases: List<Kind> get() = entries

            /** Swift's `Kind(rawValue:)`: the kind with this raw value, a byte of the file, or null. */
            fun of(rawValue: Int): Kind? = entries.firstOrNull { it.rawValue == rawValue }
        }
    }

    class Line(val id: Int, val kind: Kind, val points: List<GeoPoint>, val bounds: GeoBox)

    class Place(
        val id: Int,
        val name: String,
        /** 0 for the most important. */
        val rank: Int,
        val point: GeoPoint,
    )

    class CountryName(
        val id: Int,
        val name: String,
        val point: GeoPoint,
        /** The zoom levels at which Natural Earth shows the name. */
        val zooms: ClosedFloatingPointRange<Double>,
    )

    class FormatError : Exception()

    companion object {
        /** Degrees of latitude above which a view leaves out railways and roads. */
        const val detailLimit = 3.0

        /**
         * A line both shorter and narrower than this share of a view is under about a point on a
         * phone's map, so it is left out. A wide view would otherwise hold thousands of islands too
         * small to see, and those would crowd out the coastlines that can be seen.
         */
        const val smallestShare = 1.0 / 400

        /**
         * The most lines Apple's map draws at once: each is an overlay of its own, and many slow it
         * down. MapLibre cuts the lines into tiles itself, and takes every line in view.
         */
        const val lineLimit = 1_000

        /** A map has room for a few names only, so only the most important places get one. */
        const val placeLimit = 12

        /** How much more than the screen a map asks for, so its lines are there before they scroll in. */
        const val margin = 1.5

        /**
         * A country's name shows this many zoom levels further out than Natural Earth's levels say: a
         * phone's map is small, and the name helps most when much of the world is in view.
         */
        const val countryNameShift = 2.0

        /**
         * No country is named closer in than this zoom level, where a phone's map is still several
         * hundred kilometres across. Natural Earth names small countries far closer in, and while the
         * map follows, such a name would cover the towns: VATICAN over Rome.
         */
        const val countryNameMaxZoom = 5.0

        val empty = OverviewMap(emptyList(), emptyList(), emptyList())

        private val bundledLock = Any()
        private var bundledMap: OverviewMap? = null

        /**
         * The file in the app, read once. A missing or damaged file leaves the overview empty rather
         * than stopping the app.
         *
         * On Android the file is one of the app's assets, which only a Context opens, so the app
         * passes [read], which gives the file's bytes or throws. Only the first call reads, and
         * every call gets the map it made, as Swift's `static let` is made once.
         */
        fun bundled(read: () -> ByteArray): OverviewMap = synchronized(bundledLock) {
            bundledMap ?: readOrEmpty(read).also { bundledMap = it }
        }

        private fun readOrEmpty(read: () -> ByteArray): OverviewMap = try {
            OverviewMap(read())
        } catch (_: Exception) {
            empty
        }

        private fun read(data: ByteArray): Triple<List<Line>, List<Place>, List<CountryName>> {
            val reader = ByteReader(data)
            val magic = reader.take(4)
            val version = reader.uint8()
            if (!(magic.contentEquals("SPOM".toByteArray(Charsets.US_ASCII)) && version == 2)) throw FormatError()
            // Every line, place and name takes at least 10 bytes, so an id fits an Int long before
            // the file ends, while the counts, which the file gives as UInt32, need a Long.
            val lines = mutableListOf<Line>()
            val lineCount = reader.uint32()
            for (id in 0 until lineCount) {
                val kind = Kind.of(reader.uint8()) ?: throw FormatError()
                val count = reader.uint16()
                if (!(count >= 2)) throw FormatError()
                var latitude = reader.int32().toLong()
                var longitude = reader.int32().toLong()
                val points = ArrayList<GeoPoint>(count)
                points += point(latitude, longitude)
                repeat(count - 1) {
                    latitude += reader.int16()
                    longitude += reader.int16()
                    points += point(latitude, longitude)
                }
                lines += Line(id = id.toInt(), kind = kind, points = points, bounds = GeoBox.enclosing(points))
            }
            val places = mutableListOf<Place>()
            val placeCount = reader.uint32()
            for (id in 0 until placeCount) {
                val rank = reader.uint8()
                val latitude = reader.int32().toLong()
                val longitude = reader.int32().toLong()
                val length = reader.uint8()
                val name = utf8(reader.take(length)) ?: throw FormatError()
                places += Place(id = id.toInt(), name = name, rank = rank, point = point(latitude, longitude))
            }
            val countryNames = mutableListOf<CountryName>()
            val countryCount = reader.uint32()
            for (id in 0 until countryCount) {
                val first = reader.uint8().toDouble() / 10
                val last = reader.uint8().toDouble() / 10
                if (!(first <= last)) throw FormatError()
                val latitude = reader.int32().toLong()
                val longitude = reader.int32().toLong()
                val length = reader.uint8()
                val name = utf8(reader.take(length)) ?: throw FormatError()
                countryNames += CountryName(
                    id = id.toInt(), name = name, point = point(latitude, longitude), zooms = first..last,
                )
            }
            if (!reader.isAtEnd) throw FormatError()
            return Triple(lines, places, countryNames)
        }

        /** The file counts in units of 1/10,000 degree. */
        private fun point(latitude: Long, longitude: Long): GeoPoint {
            if (!(abs(latitude) <= 900_000L && abs(longitude) <= 1_800_000L)) throw FormatError()
            return GeoPoint(latitude = latitude.toDouble() / 10_000, longitude = longitude.toDouble() / 10_000)
        }

        /**
         * Swift's `String(bytes:encoding: .utf8)`: null unless the bytes are UTF-8, and one byte
         * order mark at the start left out. Kotlin's `String(bytes, UTF_8)` puts U+FFFD where the
         * bytes are not UTF-8.
         */
        private fun utf8(bytes: ByteArray): String? {
            val byteOrderMark = bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
            val start = if (byteOrderMark) 3 else 0
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                decoder.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
            } catch (_: CharacterCodingException) {
                null
            }
        }
    }

    /**
     * The lines in a view that can be seen, whole kinds in order of importance. A kind that does not
     * fit under the limit is left out, and so is every kind after it: a border drawn partway looks
     * broken, and a lake without the coastline looks lost.
     */
    fun lines(`in`: GeoBox, limit: Int = lineLimit): List<Line> {
        val box = `in`
        val detailed = box.latitudeSpan <= detailLimit
        val minimumHeight = box.latitudeSpan * smallestShare
        val minimumWidth = box.longitudeSpan * smallestShare
        val inView = lines.filter { line ->
            (detailed || !line.kind.isDetail) &&
                (line.bounds.latitudeSpan >= minimumHeight || line.bounds.longitudeSpan >= minimumWidth) &&
                line.bounds.intersects(box)
        }
        val shown = mutableListOf<Line>()
        for (kind in Kind.allCases) {
            val ofKind = inView.filter { it.kind == kind }
            if (!(shown.size + ofKind.size <= limit)) break
            shown += ofKind
        }
        return shown
    }

    /**
     * Like Swift's lazy `prefix`, this throws on a negative [limit], and looks at the places up to
     * the one after the last it takes, which matters only to a box that throws.
     */
    fun places(`in`: GeoBox, limit: Int): List<Place> {
        val box = `in`
        require(limit >= 0) { "Can't take a prefix of negative length from a collection" }
        val shown = mutableListOf<Place>()
        for (place in places) {
            if (!box.contains(place.point)) continue
            if (shown.size == limit) break
            shown += place
        }
        return shown
    }

    /** The countries to name in a view at MapLibre's zoom level [zoom], the most important first. */
    fun countryNames(`in`: GeoBox, zoom: Double): List<CountryName> {
        val box = `in`
        if (!(zoom <= countryNameMaxZoom)) return emptyList()
        return countryNames.filter { it.zooms.contains(zoom + countryNameShift) && box.contains(it.point) }
    }
}

/**
 * Reads little-endian integers, and throws rather than read past the end. Swift's UInt8 and UInt16
 * come as an Int, its UInt32 as a Long, and its Int16 and Int32 as an Int with the same value.
 */
private class ByteReader(val bytes: ByteArray) {
    private var offset = 0

    val isAtEnd: Boolean get() = offset == bytes.size

    fun take(count: Int): ByteArray {
        if (!(count <= bytes.size - offset)) throw OverviewMap.FormatError()
        val taken = bytes.copyOfRange(offset, offset + count)
        offset += count
        return taken
    }

    fun uint8(): Int = unsigned(1).toInt()

    fun uint16(): Int = unsigned(2).toInt()

    fun uint32(): Long = unsigned(4)

    fun int16(): Int = uint16().toShort().toInt()

    fun int32(): Int = uint32().toInt()

    private fun unsigned(size: Int): Long =
        take(size).reversed().fold(0L) { value, byte -> value shl 8 or (byte.toLong() and 0xFF) }
}
