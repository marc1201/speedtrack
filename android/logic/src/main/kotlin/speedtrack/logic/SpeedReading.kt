package speedtrack.logic

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * The units a speed can be shown in, which also choose those of the instruments under it. All
 * conversion and formatting lives here.
 *
 * The cases' names are Swift's raw values, which the iOS app keeps under the setting "speedUnit":
 * [rawValue] and `SpeedUnit(rawValue = …)` give the same strings here.
 */
enum class SpeedUnit {
    kilometersPerHour,
    metersPerSecond,
    milesPerHour,
    minutesPerKilometer,
    minutesPerMile,
    ;

    /** Swift's raw value: the case's name. */
    val rawValue: String
        get() = name

    /** Swift's Identifiable, which SwiftUI's lists need: the unit itself. */
    val id: SpeedUnit
        get() = this

    val title: String
        get() = when (this) {
            kilometersPerHour -> "km/h"
            metersPerSecond -> "m/s"
            milesPerHour -> "mph"
            minutesPerKilometer -> "min/km"
            minutesPerMile -> "min/mi"
        }

    fun label(metersPerSecond: Double): String {
        val speed = metersPerSecond
        return when (this) {
            kilometersPerHour -> swiftFormat("%.0f", speed * 3.6)
            // Qualified, because the parameter hides the case of the same name.
            SpeedUnit.metersPerSecond -> swiftFormat("%.1f", speed)
            milesPerHour -> swiftFormat("%.0f", speed * 3_600 / metersPerMile)
            minutesPerKilometer -> paceLabel(seconds = 1_000 / speed)
            minutesPerMile -> paceLabel(seconds = metersPerMile / speed)
        }
    }

    /**
     * The unit a change of speed is shown in. A pace has no useful difference, so it takes the
     * speed of its own system.
     */
    val rateUnit: SpeedUnit
        get() = when (this) {
            minutesPerKilometer -> kilometersPerHour
            minutesPerMile -> milesPerHour
            else -> this
        }

    /**
     * Altitude and distance follow the unit's system: feet and miles with miles, as in the air,
     * metres and kilometres otherwise.
     */
    private val usesMiles: Boolean
        get() = this == milesPerHour || this == minutesPerMile

    fun altitudeLabel(meters: Double, locale: Locale): String =
        if (usesMiles) "${whole(meters / metersPerFoot, locale)} ft" else "${whole(meters, locale)} m"

    /** A climb as it is read in the air: feet a minute in hundreds, or metres a second. */
    fun climbLabel(metersPerSecond: Double, locale: Locale): String {
        val climb = metersPerSecond
        return if (usesMiles) {
            "${whole((climb * 60 / metersPerFoot / 100).rounded() * 100, locale)} ft/min"
        } else {
            "${whole(climb, locale)} m/s"
        }
    }

    /**
     * A speed with its unit, such as "870 km/h", for a change of speed or a top speed. A pace
     * shows its system's speed.
     */
    fun rateLabel(metersPerSecond: Double): String = "${rateUnit.label(metersPerSecond)} ${rateUnit.title}"

    /** A distance with one decimal below 100, and whole beyond. */
    fun distanceLabel(meters: Double, locale: Locale): String {
        val distance = if (usesMiles) meters / metersPerMile else meters / 1_000
        val digits = if (distance < 100.0) 1 else 0
        val number = distance.formatted(digits, locale)
        return "$number ${if (usesMiles) "mi" else "km"}"
    }

    companion object {
        private const val metersPerMile = 1_609.344
        private const val metersPerFoot = 0.304_8

        /** A pace of 100 minutes or more means nothing and would not fit the screen. */
        private const val slowestPaceSeconds = 6_000.0

        /** Swift's allCases: every unit, in the order of the cases. */
        val allCases: List<SpeedUnit>
            get() = entries

        /** Swift's `SpeedUnit(rawValue:)`: the unit whose raw value is [rawValue], or null. */
        operator fun invoke(rawValue: String): SpeedUnit? = entries.firstOrNull { it.rawValue == rawValue }

        /**
         * The unit until one is chosen in Settings: miles per hour where the iPhone measures in miles,
         * as in the US and the UK, by Marc's word of 2026-12-01, and kilometres per hour elsewhere.
         *
         * Swift's `default(for: Locale)` reads the locale's measurement system, which the JVM does not
         * know, so here the system is the parameter: see [MeasurementSystem].
         */
        fun default(measurementSystem: MeasurementSystem): SpeedUnit = when (measurementSystem) {
            MeasurementSystem.us, MeasurementSystem.uk -> milesPerHour
            MeasurementSystem.metric -> kilometersPerHour
        }

        /**
         * Rounds before splitting, so 5:59.7 reads 6:00 and never 5:60. At a standstill the division
         * gives infinity, which fails the guard: standing still has no pace.
         */
        private fun paceLabel(seconds: Double): String {
            val rounded = seconds.rounded()
            // As Swift's guard: a pace that is not a number fails it too.
            if (!(rounded < slowestPaceSeconds)) return SpeedReading.unknownLabel
            return swiftFormat("%d:%02d", swiftInt(rounded) / 60, swiftInt(rounded) % 60)
        }

        /** A whole number with the grouping of the iPhone's region, such as 10,970 or 10.970. */
        private fun whole(value: Double, locale: Locale): String = swiftInt(value.rounded()).formatted(locale)
    }
}

/**
 * Swift's `Locale.MeasurementSystem`, which [SpeedUnit.default] takes in place of the locale: the
 * JVM knows no measurement system for a locale. On Android the app reads it with ICU,
 * `android.icu.util.LocaleData.getMeasurementSystem` for the phone's locale, whose SI, US and UK
 * are [metric], [us] and [uk]; UK needs Android 9. [identifier] is Swift's.
 */
enum class MeasurementSystem(val identifier: String) {
    metric("metric"),
    us("ussystem"),
    uk("uksystem"),
}

/**
 * One speed sample. CoreLocation reports metres per second and a negative value when the speed
 * is unknown.
 *
 * Equality is Swift's: speeds and times compare as numbers, so -0.0 equals 0.0 and a time that is
 * not a number equals nothing.
 */
class SpeedReading(rawSpeed: Double, val measuredAt: Date, deviceIsStill: Boolean = false) {
    val metersPerSecond: Double? =
        if (rawSpeed.isFinite() && rawSpeed >= 0.0) {
            // Minus zero passes the check above, but would show "-0", and as a pace 1000 / -0.0
            // is minus infinity, which Swift's Int() stops on. As zero it has no pace.
            if (rawSpeed == 0.0 || deviceIsStill && rawSpeed < standstillSpeed) 0.0 else rawSpeed
        } else {
            null
        }

    fun currentSpeed(at: Date): Double? = if (at.timeIntervalSince(measuredAt) <= maximumAge) metersPerSecond else null

    fun hasLocation(at: Date): Boolean = at.timeIntervalSince(measuredAt) <= locationMaximumAge

    fun label(`in`: SpeedUnit, at: Date): String {
        val speed = currentSpeed(at) ?: return unknownLabel
        return `in`.label(metersPerSecond = speed)
    }

    override fun equals(other: Any?): Boolean =
        other is SpeedReading && metersPerSecond == other.metersPerSecond &&
            measuredAt.timeIntervalSinceReferenceDate == other.measuredAt.timeIntervalSinceReferenceDate

    /** Adding 0.0 turns -0.0 into 0.0, so readings that are equal hash alike. */
    override fun hashCode(): Int =
        31 * (metersPerSecond?.plus(0.0)).hashCode() + (measuredAt.timeIntervalSinceReferenceDate + 0.0).hashCode()

    override fun toString(): String =
        "SpeedReading(metersPerSecond: $metersPerSecond, measuredAt: ${measuredAt.timeIntervalSinceReferenceDate})"

    companion object {
        const val unknownLabel = "--"
        val unknown = SpeedReading(rawSpeed = -1.0, measuredAt = Date.distantPast)

        /** Seconds after which a sample no longer says how fast the device is moving. */
        const val maximumAge: TimeInterval = 5.0

        /**
         * Seconds after which a sample no longer says where the device is. This is a judgement, not
         * an Apple figure: Core Location promises no rate, and fixes can come far apart indoors.
         */
        const val locationMaximumAge: TimeInterval = 30.0

        /**
         * Metres per second below which a device lying still counts as stopped: GPS speed drifts at a
         * standstill. Anything faster is real, because a phone on a smooth train feels no more
         * acceleration than one on a table.
         */
        const val standstillSpeed = 1.0
    }
}

/**
 * What the screen knows of the speed: the newest fix, the last speed measured, which stays on
 * screen in grey while no current one comes in, and the top speed of the day. Only the top speed
 * outlasts the app, and only when there is a store for it.
 *
 * Swift's record and topSpeedLine take a Calendar, `.current` by default, and ask it whether two
 * moments fall on the same day. Here they take its time zone, the phone's by default: a calendar's
 * days run from midnight to midnight, so the zone alone decides.
 */
class Speedometer(private val store: TopSpeedStore? = null, now: Date = Date.now()) {
    /** The newest fix. It says whether the speed is current and whether there is a location. */
    var latest: SpeedReading = SpeedReading.unknown
        private set

    /** The newest fix that had a speed. */
    var lastSpeed: SpeedReading = SpeedReading.unknown
        private set

    /** The fastest fix of the newest day that had a speed. */
    var topSpeed: SpeedReading = store?.load(at = now) ?: SpeedReading.unknown
        private set

    fun record(reading: SpeedReading, timeZone: ZoneId = ZoneId.systemDefault()) {
        latest = reading
        val speed = reading.metersPerSecond ?: return
        lastSpeed = reading
        val top = topSpeed.metersPerSecond
        if (top != null && isSameDay(reading.measuredAt, topSpeed.measuredAt, timeZone)) {
            if (!(speed > top)) return
        } else {
            // A new day starts over. An older fix, such as a cached one from yesterday, does not.
            if (!(reading.measuredAt > topSpeed.measuredAt)) return
        }
        topSpeed = reading
        store?.save(reading)
    }

    /** Without permission no fix counts, but the last speed stays on screen. */
    fun forgetLocation() {
        latest = SpeedReading.unknown
    }

    /** What [shown] gives: Swift's tuple `(label: String, isCurrent: Bool)`. */
    data class Shown(val label: String, val isCurrent: Boolean)

    /** The number on screen: the current speed, or else the last one, which is not current. */
    fun shown(`in`: SpeedUnit, at: Date): Shown {
        latest.currentSpeed(at)?.let { return Shown(`in`.label(metersPerSecond = it), true) }
        val speed = lastSpeed.metersPerSecond ?: return Shown(SpeedReading.unknownLabel, false)
        return Shown(`in`.label(metersPerSecond = speed), false)
    }

    /** The smaller line under the speed. Only a speed measured on the day of `now` counts. */
    fun topSpeedLine(`in`: SpeedUnit, at: Date, timeZone: ZoneId = ZoneId.systemDefault()): String {
        var label = SpeedReading.unknownLabel
        val speed = topSpeed.metersPerSecond
        if (speed != null && isSameDay(topSpeed.measuredAt, at, timeZone)) {
            label = `in`.label(metersPerSecond = speed)
        }
        // "--" takes no unit. A pace gives it at a standstill too.
        val unitTitle = if (label == SpeedReading.unknownLabel) "" else " ${`in`.title}"
        return "Top speed today: $label$unitTitle"
    }
}

/**
 * Keeps the top speed of the day in the app's own settings on the phone, so it outlasts the app.
 * By Marc's decision of 2026-11-08 it is the only thing from location the app stores: one speed
 * and its time, which the app sends nowhere.
 */
class TopSpeedStore(val defaults: UserDefaults) {
    /**
     * A top speed from the future means the clock was wrong. It would keep out every newer top
     * speed until then, so it is dropped.
     */
    fun load(at: Date): SpeedReading {
        if (!defaults.contains(speedKey) || !defaults.contains(timeKey)) return SpeedReading.unknown
        val measuredAt = Date(defaults.double(forKey = timeKey))
        // Swift's Date compares as its seconds do, so a time that is not a number is not <= now;
        // Date.compareTo here would let it through.
        if (!(measuredAt.timeIntervalSinceReferenceDate <= at.timeIntervalSinceReferenceDate)) return SpeedReading.unknown
        val topSpeed = SpeedReading(rawSpeed = defaults.double(forKey = speedKey), measuredAt = measuredAt)
        return if (topSpeed.metersPerSecond == null) SpeedReading.unknown else topSpeed
    }

    fun save(topSpeed: SpeedReading) {
        val speed = topSpeed.metersPerSecond ?: return
        defaults.set(speed, forKey = speedKey)
        defaults.set(topSpeed.measuredAt.timeIntervalSinceReferenceDate, forKey = timeKey)
    }

    companion object {
        const val speedKey = "topSpeedMetersPerSecond"
        const val timeKey = "topSpeedMeasuredAt"
    }
}

/**
 * The part of Foundation's UserDefaults that [TopSpeedStore] uses: settings on the phone that
 * outlast the app. On Android the app backs it with SharedPreferences under the same keys, which
 * keeps no double: an implementation has to keep all 64 bits, such as a Long of `toRawBits()`,
 * because a Float would move a time of 2026 by up to 32 seconds.
 */
interface UserDefaults {
    /** Whether anything is stored under [key]: Swift's `object(forKey:) != nil`. */
    fun contains(key: String): Boolean

    /** The number stored under [forKey], or 0 when there is none: Swift's `double(forKey:)`. */
    fun double(forKey: String): Double

    /** Stores [value] under [forKey]: Swift's `set(_:forKey:)`. */
    fun set(value: Double, forKey: String)
}

/**
 * Swift's `calendar.isDate(date1, inSameDayAs: date2)` for a calendar in [timeZone]: whether both
 * fall between the same two midnights there.
 */
private fun isSameDay(date1: Date, date2: Date, timeZone: ZoneId): Boolean = day(date1, timeZone) == day(date2, timeZone)

/**
 * The number of the day that [date] falls on in [timeZone], counted from 1 January 2001. A time
 * that is not a number falls on no day, so it shares none, as in Swift. Instant ends a billion years
 * away, so times beyond 3e16 seconds keep an offset of 0 instead of throwing.
 */
private fun day(date: Date, timeZone: ZoneId): Double {
    val seconds = date.timeIntervalSince1970
    val offset = if (abs(seconds) < 3e16) {
        timeZone.rules.getOffset(Instant.ofEpochSecond(floor(seconds).toLong())).totalSeconds
    } else {
        0
    }
    return floor((date.timeIntervalSinceReferenceDate + offset) / 86_400)
}
