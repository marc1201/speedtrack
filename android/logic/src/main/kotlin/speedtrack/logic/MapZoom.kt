package speedtrack.logic

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2

/**
 * How much ground the map shows: about two minutes of travel. The map then stays readable at any
 * speed, and while there is signal the stretch ahead is loaded before it is reached. The span moves
 * in steps that double. It steps out as soon as the speed asks for it, and back in only when the
 * speed has clearly dropped, so small changes in speed do not zoom the map. Without internet the map
 * zooms out to the scale of the built-in overview.
 */
class MapZoom {
    companion object {
        /** Metres across, from walking to a plane. */
        val steps: List<Double> = listOf(1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0, 32_000.0, 64_000.0, 128_000.0)
        const val travelTime: TimeInterval = 120.0

        /** A step gives way to a smaller one only below this share of it, well inside the step below. */
        const val stepInBelow = 0.4

        /**
         * The span is at least this many times the fix's accuracy, so the circle of an approximate
         * location fits on the map.
         */
        const val accuracyFactor = 4.0

        /**
         * The built-in overview has no streets, and Natural Earth draws its lines for this scale and
         * wider.
         */
        const val offlineSpan = 64_000.0

        /**
         * MapLibre's zoom level that shows [span] metres across a view [points] wide, at a latitude.
         * At zoom 0 MapLibre draws the equator 512 points long, and each level doubles that.
         */
        fun zoomLevel(span: Double, latitude: Double, points: Double): Double {
            val equator = 40_075_016.686
            return log2(equator * cos(latitude * PI / 180) * points / (512 * span))
        }
    }

    private var step = 0

    /** The span for the newest fix, in metres. Without a speed the span stays as it was. */
    fun span(speed: Double?, accuracy: Double, offline: Boolean): Double {
        if (speed != null) {
            val wanted = speed * travelTime
            val fitting = steps.indexOfFirst { it >= wanted }.takeIf { it >= 0 } ?: (steps.size - 1)
            if (fitting > step || wanted <= steps[step] * stepInBelow) {
                step = fitting
            }
        }
        val span = swiftMax(steps[step], accuracy * accuracyFactor)
        return if (offline) swiftMax(span, offlineSpan) else span
    }
}
