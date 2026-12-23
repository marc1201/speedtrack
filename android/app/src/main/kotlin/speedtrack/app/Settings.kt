package speedtrack.app

import android.content.Context
import android.content.SharedPreferences
import android.icu.util.LocaleData
import android.icu.util.ULocale
import speedtrack.logic.MeasurementSystem
import speedtrack.logic.SpeedUnit
import speedtrack.logic.UserDefaults

/** The settings' file in the app's own storage, settings.xml, which the backup rules name. */
const val settingsFile = "settings"

/**
 * The app's own settings on the phone, under the keys the iOS app uses: the unit, the map, and the
 * top speed of the day with its time, which TopSpeedStore keeps. Of location they hold nothing
 * else, by Marc's decision of 2026-11-08; the journeys the user saves have files of their own. They
 * are inside Android's backup of the phone, as the iOS app's settings are inside the iPhone's,
 * where a screen lock encrypts it end to end, as the backup rules say.
 */
class Settings(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(settingsFile, Context.MODE_PRIVATE))

    /** The unit until one is chosen: mph where the phone measures in miles, else km/h. */
    var unit: SpeedUnit
        get() = preferences.getString(unitKey, null)?.let { SpeedUnit(rawValue = it) }
            ?: SpeedUnit.default(measurementSystem = phoneMeasurementSystem())
        set(value) {
            preferences.edit().putString(unitKey, value.rawValue).apply()
        }

    /** The map chosen in Settings, under iOS's key "map": Google's until another is chosen. */
    var map: MapChoice
        get() = MapChoice.of(preferences.getString(mapKey, null))
        set(value) {
            preferences.edit().putString(mapKey, value.rawValue).apply()
        }

    /** TopSpeedStore's storage. */
    val defaults: UserDefaults = PreferencesDefaults(preferences)

    private companion object {
        const val unitKey = "speedUnit"
        const val mapKey = "map"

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
