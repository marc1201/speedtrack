package speedtrack.logic

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class JourneyTest {
    @Test
    fun vectors() = inTemporaryDirectory { root ->
        Spec.load("Journey").check { case ->
            val input = case.input
            when (case.call) {
                "constants" -> mapOf("minimumSpan" to Journey.minimumSpan)
                "journey" -> mapOf("journey" to described(made(input)))
                "distance" -> mapOf("distances" to journeys(input).map { it.distance })
                "summary" -> {
                    val locale = input.locale("locale")
                    mapOf(
                        "summaries" to journeys(input).map { journey ->
                            SpeedUnit.allCases.associate { unit ->
                                unit.rawValue to normalizedSpaces(journey.summary(`in` = unit, locale = locale))
                            }
                        },
                    )
                }
                "equality" -> {
                    val journeys = journeys(input)
                    mapOf(
                        "equal" to input.list("pairs").map { pair ->
                            val (first, second) = Json.asArray(pair) ?: error("a pair is not an array")
                            journeys[(first as Long).toInt()] == journeys[(second as Long).toInt()]
                        },
                    )
                }
                "store" -> store(input, Files.createTempDirectory(root.toPath(), "case").toFile())
                "decode" -> {
                    val directory = File(Files.createTempDirectory(root.toPath(), "case").toFile(), "Journeys")
                    directory.mkdirs()
                    for (element in input.list("files")) {
                        val file = element.obj()
                        File(directory, file.string("name")).writeText(file.string("text"))
                    }
                    mapOf("journeys" to JourneyStore(directory).load().map { described(it) })
                }
                else -> error("no such call")
            }
        }
    }

    private fun store(input: Map<String, Any?>, root: File): Map<String, Any?> {
        val directory = input.list("directory").fold(root) { folder, name -> File(folder, name as String) }
        val store = JourneyStore(directory)
        val journeys = journeys(input)
        val steps = input.list("steps").map { element ->
            val step = element.obj()
            when {
                "save" in step -> threw { store.save(journeys[step.long("save").toInt()]) }
                "delete" in step -> threw { store.delete(journeys[step.long("delete").toInt()]) }
                "load" in step -> store.load().map { described(it) }
                "files" in step -> files(directory)
                "write" in step -> {
                    val file = step.obj("write")
                    directory.mkdirs()
                    File(directory, file.string("name")).writeText(file.string("text"))
                    null
                }
                "createDirectory" in step -> {
                    File(directory, step.string("createDirectory")).mkdirs()
                    null
                }
                "blockFolder" in step -> {
                    directory.parentFile.mkdirs()
                    directory.writeText("not a folder")
                    null
                }
                else -> error("no such step: $step")
            }
        }
        return mapOf("steps" to steps)
    }

    /**
     * A journey made as the Swift vectors make one: a route given steps, ended at a time, with an id.
     * The route is new, or made from a finished path.
     */
    private fun made(input: Map<String, Any?>): Journey? = Journey(
        route = RouteVectors.route(
            input.list("steps"),
            from = input["finished"]?.let { RouteTrack(finished = RouteVectors.segments(it)) } ?: RouteTrack(),
        ),
        endedAt = Date(input.double("endedAt")),
        id = UUID.fromString(input.string("id")),
    )

    private fun journeys(input: Map<String, Any?>): List<Journey> =
        input.list("journeys").map { made(it.obj()) ?: error("no journey from $it") }

    private fun described(journey: Journey?): Map<String, Any?>? {
        if (journey == null) return null
        val area = journey.area
        return mapOf(
            "id" to journey.id.toString().uppercase(),
            "startedAt" to journey.startedAt.timeIntervalSinceReferenceDate,
            "endedAt" to journey.endedAt.timeIntervalSinceReferenceDate,
            "segments" to RouteVectors.value(journey.segments),
            "topSpeed" to journey.topSpeed,
            "area" to mapOf("south" to area.south, "north" to area.north, "west" to area.west, "east" to area.east),
            "route" to RouteVectors.state(journey.route),
        )
    }

    /** The names in a folder, in order, and what each file that holds JSON holds. */
    private fun files(directory: File): Map<String, Any?> {
        val names = directory.list()?.sorted() ?: emptyList()
        val json = linkedMapOf<String, Any?>()
        for (name in names) {
            val file = File(directory, name)
            if (!file.isFile) continue
            json[name] = try {
                Json.parse(file.readText())
            } catch (_: JsonException) {
                continue
            }
        }
        return mapOf("names" to names, "json" to json)
    }

    private fun threw(action: () -> Unit): String? = try {
        action()
        null
    } catch (_: Exception) {
        "threw"
    }

    private fun <T> inTemporaryDirectory(body: (File) -> T): T {
        val directory = Files.createTempDirectory("journey-test").toFile()
        try {
            return body(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private val start = 817_692_800.0

    private fun pausedRoute(): RouteTrack {
        val route = RouteTrack()
        route.start(at = Date(start))
        route.record(point = point(0, speed = 10.0), accuracy = 5.0)
        route.record(point = point(1, speed = 30.0), accuracy = 5.0)
        route.pause()
        route.resume()
        route.record(point = point(5, speed = 20.0), accuracy = 5.0)
        route.record(point = point(6, speed = null), accuracy = 5.0)
        return route
    }

    private fun point(step: Int, speed: Double?) = RouteTrack.Point(
        position = GeoPoint(latitude = step / 1_000.0, longitude = 0.0),
        speed = speed,
        altitude = step * 10.0,
    )

    /** A Swift Journey is a value: what the route records after it was made does not change it. */
    @Test
    fun aJourneyKeepsThePathAsItWas() {
        val route = pausedRoute()
        val journey = assertNotNull(Journey(route = route, endedAt = Date(start + 600)))
        route.record(point = point(7, speed = 99.0), accuracy = 5.0)
        route.stop()
        assertEquals(
            listOf(listOf(point(0, 10.0), point(1, 30.0)), listOf(point(5, 20.0), point(6, null))),
            journey.segments,
        )
        assertEquals(30.0, journey.topSpeed)
    }

    /** Without an id, each journey gets a new one, as Swift's `UUID()` gives. */
    @Test
    fun eachJourneyGetsItsOwnId() {
        val route = pausedRoute()
        val first = assertNotNull(Journey(route = route, endedAt = Date(start + 600)))
        val second = assertNotNull(Journey(route = route, endedAt = Date(start + 600)))
        assertNotEquals(first.id, second.id)
        assertNotEquals(first, second)
    }

    /**
     * One file named by the id in capitals, readable by its owner only, and nothing else left in the
     * folder: no temporary file.
     */
    @Test
    fun aSaveLeavesOneFile() = inTemporaryDirectory { root ->
        val id = UUID.fromString("e621e1f8-c36c-495a-93fc-0c247a3e6e5f")
        val journey = assertNotNull(Journey(route = pausedRoute(), endedAt = Date(start + 600), id = id))
        val store = JourneyStore(File(root, "Journeys"))
        store.save(journey)
        store.save(journey)
        assertEquals(listOf("E621E1F8-C36C-495A-93FC-0C247A3E6E5F.json"), store.directory.list()?.toList())
        assertEquals(
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            Files.getPosixFilePermissions(File(store.directory, "E621E1F8-C36C-495A-93FC-0C247A3E6E5F.json").toPath()),
        )
        assertEquals(listOf(journey), store.load())
    }

    /**
     * Names as Foundation's `pathExtension` on the box reads them: a hidden file named .json has no
     * extension, and a temporary file that a crash left behind ends in .tmp.
     */
    @Test
    fun onlyNamesWithTheExtensionJsonAreRead() = inTemporaryDirectory { root ->
        val names = listOf(
            ".json", "..json", ".a.json", "a..json", ".json.json", "a.JSON", "a.json.", ".a.json.123.tmp", "a.json",
        )
        names.forEachIndexed { index, name ->
            File(root, name).writeText(
                """{"id":"E621E1F8-C36C-495A-93FC-0C247A3E6E5F","startedAt":"2026-11-${10 + index}T00:00:00Z",""" +
                    """"endedAt":"2026-11-30T00:00:00Z","segments":[]}""",
            )
        }
        val read = JourneyStore(root).load().map { it.startedAt.iso8601() }
        assertEquals(
            listOf("2026-11-18T00:00:00Z", "2026-11-14T00:00:00Z", "2026-11-13T00:00:00Z", "2026-11-12T00:00:00Z"),
            read,
        )
    }

    /**
     * As Swift's JSONDecoder, a byte order mark is passed over, and so are bytes that are not UTF-8 in
     * a value that is never read.
     */
    @Test
    fun aByteOrderMarkAndBytesThatAreNotUtf8AreReadAsSwiftReadsThem() = inTemporaryDirectory { root ->
        val journey = """{"id":"E621E1F8-C36C-495A-93FC-0C247A3E6E5F","startedAt":"2026-11-30T00:53:20Z",""" +
            """"endedAt":"2026-11-30T01:03:20Z","segments":[[{"position":{"latitude":1,"longitude":2}}]]"""
        val byteOrderMark = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        File(root, "1.json").writeBytes(byteOrderMark + "$journey}".toByteArray())
        File(root, "2.json").writeBytes(
            journey.replace("E621E1F8", "6F9619FF").replace("00:53:20", "00:53:21").toByteArray() +
                ""","note":"""".toByteArray() + byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "\"}".toByteArray(),
        )
        val loaded = JourneyStore(root).load()
        assertEquals(listOf("6F9619FF", "E621E1F8"), loaded.map { it.id.toString().uppercase().take(8) })
        assertEquals(listOf(817_692_801.0, 817_692_800.0), loaded.map { it.startedAt.timeIntervalSinceReferenceDate })
    }
}
