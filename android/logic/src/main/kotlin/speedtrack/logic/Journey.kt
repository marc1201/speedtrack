package speedtrack.logic

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID

/**
 * A tracked path that the user chose to keep when tracking stopped, by Marc's word of 2026-12-05:
 * "add the option to locally save your tracked journeys". It keeps what the path held, each point
 * with its speed and altitude, and when tracking started and stopped, but no time per point.
 *
 * Swift's `init?(route:endedAt:id:)` is `Journey(route, endedAt, id)`, which gives null where Swift
 * gives nil; [JourneyStore.load] makes the others. Equal as Swift's synthesized `==` is: the same
 * id, times equal as numbers, and points equal as [RouteTrack.Point] says.
 */
class Journey private constructor(
    val id: UUID,
    val startedAt: Date,
    val endedAt: Date,
    /** The stretches between pauses, as [RouteTrack] recorded them. */
    val segments: List<List<RouteTrack.Point>>,
) {
    /** Metres along the path. The gaps that pauses leave do not count. */
    val distance: Double
        get() = segments.fold(0.0) { total, stretch ->
            stretch.zipWithNext().fold(total) { sum, (first, second) ->
                sum + first.position.distance(to = second.position)
            }
        }

    /** The fastest point, in metres per second, null if no point had a speed. */
    val topSpeed: Double?
        get() = segments.flatten().mapNotNull { it.speed }.swiftMax()

    /** The area to show the whole path in. */
    val area: GeoBox
        get() {
            val box = GeoBox.enclosing(segments.flatten().map { it.position })
            val latitudeGrowth = swiftMax(0.0, minimumSpan - (box.north - box.south)) / 2
            val longitudeGrowth = swiftMax(0.0, minimumSpan - (box.east - box.west)) / 2
            return GeoBox(
                south = box.south - latitudeGrowth,
                north = box.north + latitudeGrowth,
                west = box.west - longitudeGrowth,
                east = box.east + longitudeGrowth,
            )
        }

    /** The path for a map to draw. */
    val route: RouteTrack
        get() = RouteTrack(finished = segments)

    /**
     * The distance and the top speed, for the list of journeys. A pace shows its system's speed,
     * as the trends do.
     */
    fun summary(`in`: SpeedUnit, locale: Locale): String {
        val distance = `in`.distanceLabel(meters = this.distance, locale = locale)
        val topSpeed = this.topSpeed ?: return distance
        return "$distance, top speed ${`in`.rateLabel(metersPerSecond = topSpeed)}"
    }

    override fun equals(other: Any?): Boolean =
        other is Journey && id == other.id &&
            startedAt.timeIntervalSinceReferenceDate == other.startedAt.timeIntervalSinceReferenceDate &&
            endedAt.timeIntervalSinceReferenceDate == other.endedAt.timeIntervalSinceReferenceDate &&
            segments == other.segments

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String =
        "Journey(id: ${id.uuidString}, startedAt: ${startedAt.timeIntervalSinceReferenceDate}, " +
            "endedAt: ${endedAt.timeIntervalSinceReferenceDate}, segments: $segments)"

    /**
     * The journey as Swift's synthesized Encodable gives it to JSONEncoder with the `.iso8601` date
     * strategy, for [Json.write]: the keys id, startedAt, endedAt and segments, the id in capitals,
     * the times in whole seconds of UTC, and each point as [encoded] writes it.
     */
    internal fun encode(): Map<String, Any?> = linkedMapOf(
        "id" to id.uuidString,
        "startedAt" to startedAt.iso8601(),
        "endedAt" to endedAt.iso8601(),
        "segments" to segments.map { stretch -> stretch.map { it.encoded() } },
    )

    companion object {
        /**
         * Degrees that the area shown spans at least each way, about a kilometre north to south, so
         * that a short path is not zoomed in to a single street.
         */
        const val minimumSpan = 0.01

        /** The path being tracked, ended at [endedAt], or null while it has no line to draw. */
        operator fun invoke(route: RouteTrack, endedAt: Date, id: UUID = UUID.randomUUID()): Journey? {
            if (!route.hasPath) return null
            val startedAt = route.startedAt ?: return null
            return Journey(
                id = id,
                startedAt = startedAt,
                endedAt = endedAt,
                segments = route.segments.filter { it.isNotEmpty() },
            )
        }

        /**
         * A journey from JSON as [Json.parse] gives it, read as Swift's synthesized Decodable reads it
         * with JSONDecoder and the `.iso8601` date strategy: every key but a point's speed and altitude
         * is required and may not be null, keys it does not know are passed over, and a value of the
         * wrong kind throws. The times must have the form that [Date.iso8601] writes. Swift's reader
         * also takes forms that no saved journey has, which this one refuses: fractions of a second,
         * offsets from UTC, dates past the end of their month, a lowercase z, trailing commas and keys
         * that come twice.
         *
         * @throws IllegalArgumentException where Swift throws a DecodingError.
         */
        internal fun decode(json: Any?): Journey {
            val fields = objectAt(json, "the journey")
            return Journey(
                id = uuid(required(fields, "id", ""), "id"),
                startedAt = date(required(fields, "startedAt", ""), "startedAt"),
                endedAt = date(required(fields, "endedAt", ""), "endedAt"),
                segments = arrayAt(required(fields, "segments", ""), "segments").mapIndexed { index, stretch ->
                    arrayAt(stretch, "segments[$index]").mapIndexed { place, value ->
                        point(value, "segments[$index][$place]")
                    }
                },
            )
        }
    }
}

/**
 * The saved journeys, one JSON file each, named by its id, in a folder of the app's own. Nothing
 * else reads or sends them. The folder is part of the iPhone's backup, like the app's settings,
 * and on the iPhone each file stays locked while the phone is.
 *
 * On Android there is no complete file protection: a file in the app's own storage, which Android
 * encrypts with the screen lock, can be read from the first unlock after the phone starts, also
 * while it is locked again. By Marc's "B-d Ok" of 2026-12-10 the folder goes into Google's backup
 * of the phone and onto a new phone, on the terms of the app's backup rules.
 */
class JourneyStore(val directory: File) {
    /**
     * Writes [journey] to its file, atomically, as Swift's `.atomic` does: into a temporary file in
     * the folder, which is then renamed over the old one, so a reader finds the old file or the new
     * one and never a part. The temporary file's name ends in .tmp, so [load] passes over one that a
     * crash leaves behind. It is made readable and writable by its owner only, as the file stays.
     *
     * @throws java.io.IOException when the folder or the file cannot be written.
     * @throws IllegalArgumentException when a number is not finite, which JSON cannot hold, where
     *   Swift's JSONEncoder throws an EncodingError. The old file then stays as it was.
     */
    fun save(journey: Journey) {
        Files.createDirectories(directory.toPath())
        val data = Json.write(journey.encode()).toByteArray(Charsets.UTF_8)
        val file = file(journey)
        val temporary = Files.createTempFile(directory.toPath(), ".${file.name}.", ".tmp").toFile()
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(data)
                stream.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
    }

    /**
     * Every journey that can be read, newest first. A file that cannot be read is left alone.
     *
     * As Swift's JSONDecoder, it passes over a byte order mark, and bytes that are not UTF-8 matter
     * only where a value is read; unlike it, it reads UTF-8 only, which is what [save] writes.
     */
    fun load(): List<Journey> {
        val files = directory.listFiles() ?: return emptyList()
        return files
            .filter { hasJsonExtension(it.name) }
            .mapNotNull { file ->
                try {
                    Journey.decode(Json.parse(file.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")))
                } catch (_: Exception) {
                    null
                }
            }
            .sortedWith { first, second -> second.startedAt.compareTo(first.startedAt) }
    }

    /**
     * Removes a journey's file. One that is already gone counts as removed.
     *
     * A folder of that name goes only while it is empty, where FileManager's `removeItem` also removes
     * what it holds. The store never makes one.
     *
     * @throws java.io.IOException when the file cannot be removed.
     */
    fun delete(journey: Journey) {
        val file = file(journey)
        if (!file.exists()) return
        Files.delete(file.toPath())
    }

    private fun file(`for`: Journey): File = File(directory, "${`for`.id.uuidString}.json")
}

/**
 * Whether Foundation's `pathExtension` of a file's name is json: the name ends in .json and has
 * something other than dots before it, so a hidden file named .json, or ..json, has no extension.
 */
private fun hasJsonExtension(name: String): Boolean = name.endsWith(".json") && name.dropLast(5).any { it != '.' }

/** Foundation's `uuidString`: the UUID in capitals, as Swift writes it into the file and its name. */
private val UUID.uuidString: String
    get() = toString().uppercase()

/**
 * The point as Swift's synthesized Encodable writes it: its position as an object with the keys
 * latitude and longitude, and a speed and an altitude only when there is one.
 */
private fun RouteTrack.Point.encoded(): Map<String, Any?> {
    val fields = linkedMapOf<String, Any?>(
        "position" to linkedMapOf("latitude" to position.latitude, "longitude" to position.longitude),
    )
    speed?.let { fields["speed"] = it }
    altitude?.let { fields["altitude"] = it }
    return fields
}

/** A point as Swift's synthesized Decodable reads it: a missing or null speed or altitude is none. */
private fun point(json: Any?, path: String): RouteTrack.Point {
    val fields = objectAt(json, path)
    val position = objectAt(required(fields, "position", path), "$path.position")
    return RouteTrack.Point(
        position = GeoPoint(
            latitude = number(required(position, "latitude", "$path.position"), "$path.position.latitude"),
            longitude = number(required(position, "longitude", "$path.position"), "$path.position.longitude"),
        ),
        speed = fields["speed"]?.let { number(it, "$path.speed") },
        altitude = fields["altitude"]?.let { number(it, "$path.altitude") },
    )
}

/** The value of a key that Swift's `decode(_:forKey:)` reads, which may be neither missing nor null. */
private fun required(fields: Map<String, Any?>, key: String, path: String): Any =
    fields[key] ?: decodingFailure(if (path.isEmpty()) key else "$path.$key", "is missing or null")

private fun objectAt(json: Any?, path: String): Map<String, Any?> =
    Json.asObject(json) ?: decodingFailure(path, "is not an object")

private fun arrayAt(json: Any?, path: String): List<Any?> =
    Json.asArray(json) ?: decodingFailure(path, "is not an array")

/** A number of either kind, as JSONDecoder reads a Double. A whole number reads as the nearest Double. */
private fun number(json: Any, path: String): Double = Json.asDouble(json) ?: decodingFailure(path, "is not a number")

private val uuidPattern = Regex("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")

/**
 * Swift's `UUID(uuidString:)`: 36 characters, hex digits of either case in groups of 8, 4, 4, 4 and
 * 12 between dashes. UUID.fromString alone would also take shorter groups, such as 1-1-1-1-1.
 */
private fun uuid(json: Any, path: String): UUID {
    val text = json as? String ?: decodingFailure(path, "is not text")
    if (!uuidPattern.matches(text)) decodingFailure(path, "is not a UUID")
    return UUID.fromString(text)
}

private fun date(json: Any, path: String): Date {
    val text = json as? String ?: decodingFailure(path, "is not text")
    return Date.fromIso8601(text) ?: decodingFailure(path, "is not a date in the form of ISO 8601")
}

private fun decodingFailure(path: String, problem: String): Nothing =
    throw IllegalArgumentException("a journey cannot be read: $path $problem")
