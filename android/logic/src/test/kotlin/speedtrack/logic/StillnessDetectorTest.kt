package speedtrack.logic

import kotlin.test.Test

class StillnessDetectorTest {
    @Test
    fun vectors() = Spec.load("StillnessDetector").check { case ->
        when (case.call) {
            "constants" -> mapOf("threshold" to StillnessDetector.threshold, "holdTime" to StillnessDetector.holdTime)
            "steps" -> {
                val detector = StillnessDetector()
                val results = case.input.list("steps").map { element ->
                    val step = element.obj()
                    if ("record" in step) {
                        val (x, y, z) = step.doubles("record")
                        detector.record(x = x, y = y, z = z, at = Date(step.double("at")))
                        null
                    } else {
                        detector.isStill(at = Date(step.double("isStill")))
                    }
                }
                mapOf("steps" to results)
            }
            else -> error("no such call")
        }
    }
}
