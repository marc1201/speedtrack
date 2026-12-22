package speedtrack.app

import speedtrack.logic.SpeedReading
import speedtrack.logic.TravelInstruments

/**
 * The instruments' sample of a fix, from what its Location holds: the altitude and the bearing,
 * each with its accuracy, and each null where the fix lacks it. Core Location gives -1 for a value
 * it lacks, which TravelInstruments leaves out, so a null here becomes -1, and a missing altitude
 * one that is not a number. A value without its accuracy counts for nothing, as the port of the
 * logic says.
 *
 * The bearing is the course over the ground, from GPS, never the compass's heading, which would
 * follow a plane's metal. [altitude] is above sea level where [SeaLevel] has it, from Android 14
 * on, and the GPS's own height above the WGS84 ellipsoid below that.
 */
fun instrumentSample(
    reading: SpeedReading,
    altitude: Double?,
    altitudeAccuracy: Float?,
    bearing: Float?,
    bearingAccuracy: Float?,
): TravelInstruments.Sample = TravelInstruments.Sample(
    reading,
    altitude = altitude ?: Double.NaN,
    verticalAccuracy = altitudeAccuracy?.toDouble() ?: -1.0,
    course = bearing?.toDouble() ?: -1.0,
    courseAccuracy = bearingAccuracy?.toDouble() ?: -1.0,
)

/** A column of the row under the speed: a caption, a value in grey unless current, and a line under it. */
data class InstrumentColumn(val caption: String, val value: String, val isCurrent: Boolean, val detail: String)

/**
 * The two columns beside the compass, as App/InstrumentPanel.swift fills them: the altitude with
 * its climb, and the change of speed in a minute. That change comes from current fixes only, so it
 * is current whenever it says anything.
 */
fun instrumentColumns(shown: TravelInstruments.Shown): List<InstrumentColumn> = listOf(
    InstrumentColumn("Altitude", shown.altitude, shown.altitudeIsCurrent, shown.climb),
    InstrumentColumn("Speed", shown.speedChange, shown.speedChange != SpeedReading.unknownLabel, shown.speedChangePeriod),
)
