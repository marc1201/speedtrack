package speedtrack.logic

import kotlin.test.Test

class MapZoomTest {
    @Test
    fun vectors() = Spec.load("MapZoom").check { case ->
        val input = case.input
        when (case.call) {
            "constants" -> mapOf(
                "steps" to MapZoom.steps,
                "travelTime" to MapZoom.travelTime,
                "stepInBelow" to MapZoom.stepInBelow,
                "accuracyFactor" to MapZoom.accuracyFactor,
                "offlineSpan" to MapZoom.offlineSpan,
            )
            "span" -> {
                val zoom = MapZoom()
                val spans = input.list("fixes").map { element ->
                    val fix = element.obj()
                    zoom.span(speed = fix.doubleOrNull("speed"), accuracy = fix.double("accuracy"), offline = fix.bool("offline"))
                }
                mapOf("spans" to spans)
            }
            "zoomLevel" -> mapOf(
                "zoomLevel" to MapZoom.zoomLevel(
                    span = input.double("span"),
                    latitude = input.double("latitude"),
                    points = input.double("points"),
                ),
            )
            else -> error("no such call")
        }
    }
}
