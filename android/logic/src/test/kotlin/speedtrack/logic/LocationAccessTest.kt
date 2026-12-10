package speedtrack.logic

import kotlin.test.Test

class LocationAccessTest {
    /** SpeedReading.unknown for "unknown", and otherwise a reading from rawSpeed, measuredAt and deviceIsStill. */
    private fun reading(value: Any?): SpeedReading {
        if (value == "unknown") return SpeedReading.unknown
        val input = value.obj()
        return SpeedReading(
            rawSpeed = input.double("rawSpeed"),
            measuredAt = Date(input.double("measuredAt")),
            deviceIsStill = input.bool("deviceIsStill"),
        )
    }

    @Test
    fun vectors() = Spec.load("LocationAccess").check { case ->
        val input = case.input
        when (case.call) {
            "cases" -> mapOf("cases" to LocationAccess.entries.map { it.name })
            "message" -> {
                val access = LocationAccess.valueOf(input.string("access"))
                mapOf(
                    "messages" to input.list("queries").map { element ->
                        val query = element.obj()
                        access.message(`for` = reading(query["reading"]), at = Date(query.double("at")))
                    },
                )
            }
            else -> error("no such call")
        }
    }
}
