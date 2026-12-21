package speedtrack.app

import android.content.SharedPreferences
import android.icu.util.LocaleData
import android.icu.util.ULocale
import speedtrack.logic.MeasurementSystem
import speedtrack.logic.SpeedUnit
import speedtrack.logic.UserDefaults

/**
 * The app's own settings on the phone, under the keys the iOS app uses: the unit, and the top speed
 * of the day with its time, which TopSpeedStore keeps. Nothing else from location is stored, by
 * Marc's decision of 2026-11-08. They are inside Android's backup of the phone, as the iOS app's
 * settings are inside the iPhone's.
 */
class Settings(private val preferences: SharedPreferences) {
    /** The unit until one is chosen: mph where the phone measures in miles, else km/h. */
    var unit: SpeedUnit
        get() = preferences.getString(unitKey, null)?.let { SpeedUnit(rawValue = it) }
            ?: SpeedUnit.default(measurementSystem = phoneMeasurementSystem())
        set(value) {
            preferences.edit().putString(unitKey, value.rawValue).apply()
        }

    /** TopSpeedStore's storage. */
    val defaults: UserDefaults = PreferencesDefaults(preferences)

    private companion object {
        const val unitKey = "speedUnit"

        fun phoneMeasurementSystem(): MeasurementSystem =
            when (LocaleData.getMeasurementSystem(ULocale.getDefault(ULocale.Category.FORMAT))) {
                LocaleData.MeasurementSystem.US -> MeasurementSystem.us
                LocaleData.MeasurementSystem.UK -> MeasurementSystem.uk
                else -> MeasurementSystem.metric
            }
    }
}

/**
 * UserDefaults on SharedPreferences, which keeps no double: a number is kept as the Long of its 64
 * bits, because a Float would move a time of 2026 by up to 32 seconds.
 */
class PreferencesDefaults(private val preferences: SharedPreferences) : UserDefaults {
    override fun contains(key: String): Boolean = preferences.contains(key)

    override fun double(forKey: String): Double = doubleFromStored(preferences.getLong(forKey, 0L))

    override fun set(value: Double, forKey: String) {
        preferences.edit().putLong(forKey, storedFromDouble(value)).apply()
    }
}

/** How [PreferencesDefaults] keeps a number: all 64 bits, so it comes back unchanged. */
fun storedFromDouble(value: Double): Long = value.toRawBits()

fun doubleFromStored(stored: Long): Double = Double.fromBits(stored)
