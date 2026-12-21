package speedtrack.app

import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsTest {
    /** A time of 2026 and a top speed come back bit for bit, minus zero and not-a-number too. */
    @Test
    fun aStoredNumberComesBackUnchanged() {
        for (value in listOf(788_000_000.123_456, 245.7, 0.0, -0.0, Double.NaN, Double.MAX_VALUE, Double.MIN_VALUE)) {
            assertEquals(value.toRawBits(), doubleFromStored(storedFromDouble(value)).toRawBits())
        }
    }
}
