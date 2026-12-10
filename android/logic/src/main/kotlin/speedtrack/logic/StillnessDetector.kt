package speedtrack.logic

import kotlin.math.sqrt

/**
 * Tells from the accelerometer whether the device is lying still. Acceleration says nothing about
 * a steady speed, so this may only correct a low GPS speed, never replace one.
 */
class StillnessDetector {
    companion object {
        /** Acceleration in g, with gravity removed, at which the device counts as moved. */
        const val threshold = 0.03

        /** Seconds without movement before the device counts as still. */
        const val holdTime: TimeInterval = 2.0
    }

    private var quietSince: Date? = null

    fun record(x: Double, y: Double, z: Double, at: Date) {
        if (sqrt(x * x + y * y + z * z) >= threshold) {
            quietSince = null
        } else if (quietSince == null) {
            quietSince = at
        }
    }

    fun isStill(at: Date): Boolean {
        val quietSince = quietSince ?: return false
        return at.timeIntervalSince(quietSince) >= holdTime
    }
}
