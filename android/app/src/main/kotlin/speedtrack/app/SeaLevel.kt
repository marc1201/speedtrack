package speedtrack.app

import android.content.Context
import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * A fix's altitude above sea level, as iOS shows it. GPS measures the height above the WGS84
 * ellipsoid, which differs from sea level by the geoid's height there, from about -106 to +85
 * metres. Android 14 converts it with a model of the geoid that comes with the system and stays on
 * the phone. The model is read from storage, which must not hold up the main thread, so the
 * conversions run in order on a thread of their own, which ends when it has nothing to do, and each
 * answers on the main thread. The pinned AndroidX core has no converter for older versions: there
 * the altitude stays the GPS's own, tens of metres off (ANDROID.md).
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class SeaLevel(private val context: Context) {
    private val converter = AltitudeConverter()
    private val thread = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()).apply {
        allowCoreThreadTimeOut(true)
    }

    /**
     * Calls [done] on the main thread with [fix]'s altitude above sea level and its accuracy, each
     * null where the fix lacks it or it cannot be had. [fix] itself stays as it is.
     */
    fun altitude(fix: Location, done: (altitude: Double?, accuracy: Float?) -> Unit) {
        val copy = Location(fix)
        thread.execute {
            // A phone's GPS may give it already. The converter adds an accuracy only where the
            // fix has a vertical one.
            if (!copy.hasMslAltitude() && copy.hasAltitude()) {
                try {
                    converter.addMslAltitudeToLocation(context, copy)
                } catch (_: IOException) {
                    // The model could not be read, so this fix has no altitude.
                } catch (_: IllegalArgumentException) {
                    // Nor has one whose position or altitude is not a number.
                } catch (_: RuntimeException) {
                    // Nor one that the converter fails on otherwise: on this thread a failure would
                    // end the app, and an altitude is not worth that.
                }
            }
            val altitude = if (copy.hasMslAltitude()) copy.mslAltitudeMeters else null
            val accuracy = if (copy.hasMslAltitudeAccuracy()) copy.mslAltitudeAccuracyMeters else null
            context.mainExecutor.execute { done(altitude, accuracy) }
        }
    }
}
