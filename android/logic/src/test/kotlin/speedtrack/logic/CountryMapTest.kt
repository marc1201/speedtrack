package speedtrack.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CountryMapTest {
    @Test
    fun vectors() = Spec.load("CountryMap").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf("server" to CountryMap.server)
            "list" -> mapOf("lists" to input.list("texts").map { listed((it as String).encodeToByteArray()) })
            "bundled" -> mapOf("accepted" to accepted(repositoryFile(input.string("file")).readBytes()))
            "answer" -> {
                val map = CountryMap(
                    name = "pt-z12-20261110.pmtiles",
                    bytes = input.long("bytes"),
                    sha256 = "ab".repeat(32),
                    title = "Portugal",
                )
                val now = Date(input.double("now"))
                val answers = input.list("requests").map { element ->
                    val request = element.obj()
                    value(
                        map.answer(
                            status = Math.toIntExact(request.long("status")),
                            contentRange = request["contentRange"] as String?,
                            retryAfter = request["retryAfter"] as String?,
                            offset = request.long("offset"),
                            now = now,
                        ),
                    )
                }
                mapOf("answers" to answers)
            }
            "resumption" -> {
                val now = Date(input.double("now"))
                mapOf(
                    "dates" to input.list("retryAfters").map {
                        CountryMap.resumption(retryAfter = it as String?, now = now)?.timeIntervalSinceReferenceDate
                    },
                )
            }
            else -> error("no such call")
        }
    }

    @Test
    fun aMissingOrDamagedListOffersNoDownloads() {
        assertEquals(emptyList(), CountryMap.all(null))
        assertEquals(emptyList(), CountryMap.all(ByteArray(0)))
        assertEquals(emptyList(), CountryMap.all("""{"files": [{"name": "x.zip"}]}""".encodeToByteArray()))
        val one = """{"files": [{"name": "pt.pmtiles", "bytes": 3, "sha256": "${"ab".repeat(32)}", "title": "Portugal"}]}"""
        assertEquals(
            listOf(CountryMap(name = "pt.pmtiles", bytes = 3, sha256 = "ab".repeat(32), title = "Portugal")),
            CountryMap.all(one.encodeToByteArray()),
        )
        assertEquals(emptyList(), CountryMap.all(one.replace("\"bytes\": 3", "\"bytes\": 0").encodeToByteArray()))
    }

    /** The list the Android app offers is App/CountryMaps.json, read in place, as the vectors read it too. */
    @Test
    fun theListInAppIsReadAsItIsWritten() {
        val data = repositoryFile("App/CountryMaps.json").readBytes()
        val maps = CountryMap.all(data)
        val files = Json.asArray(Json.asObject(Json.parse(data.decodeToString()))!!["files"])!!.map { Json.asObject(it)!! }
        assertTrue(maps.isNotEmpty())
        assertEquals(files.size, maps.size)
        for ((map, file) in maps.zip(files)) {
            assertEquals(file["name"], map.name)
            assertEquals(file["bytes"], map.bytes)
            assertEquals(file["sha256"], map.sha256)
            assertEquals(file["title"], map.title)
            assertEquals(map.name, map.id)
            assertEquals(CountryMap.server + map.name, map.url)
        }
        assertEquals(maps, CountryMap.list(from = data))
    }

    /** What list(from) makes of [data]: the maps, or the kind of error that Swift's throws. */
    private fun listed(data: ByteArray): Map<String, Any?> = try {
        val maps = CountryMap.list(from = data).map { map ->
            mapOf(
                "name" to map.name,
                "bytes" to map.bytes,
                "sha256" to map.sha256,
                "title" to map.title,
                "id" to map.id,
                "url" to map.url,
            )
        }
        mapOf("maps" to maps)
    } catch (_: CountryMap.FormatError) {
        mapOf("error" to "FormatError")
    } catch (_: JsonException) {
        mapOf("error" to "DecodingError")
    }

    /** Whether Swift's `try? list(from:)` would give a list. */
    private fun accepted(data: ByteArray): Boolean = try {
        CountryMap.list(from = data)
        true
    } catch (_: CountryMap.FormatError) {
        false
    } catch (_: JsonException) {
        false
    }

    private fun value(answer: CountryMap.Answer): Map<String, Any?> = when (answer) {
        CountryMap.Answer.Append -> mapOf("case" to "append")
        CountryMap.Answer.Restart -> mapOf("case" to "restart")
        CountryMap.Answer.Complete -> mapOf("case" to "complete")
        is CountryMap.Answer.Paused -> mapOf("case" to "paused", "until" to answer.until.timeIntervalSinceReferenceDate)
        is CountryMap.Answer.Refused -> mapOf(
            "case" to "refused",
            "message" to answer.message,
            "discardPart" to answer.discardPart,
        )
    }
}
