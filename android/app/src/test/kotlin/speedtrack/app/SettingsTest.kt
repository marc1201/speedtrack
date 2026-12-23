package speedtrack.app

import android.content.SharedPreferences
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

    /** Google's map until another is chosen, which stays chosen under iOS's key and raw value. */
    @Test
    fun theChosenMapIsStoredUnderIosKey() {
        val preferences = MemoryPreferences()
        val settings = Settings(preferences)
        assertEquals(MapChoice.Google, settings.map)
        settings.map = MapChoice.Outlines
        assertEquals("outlines", preferences.getString("map", null))
        assertEquals(MapChoice.Outlines, Settings(preferences).map)
        settings.map = MapChoice.OpenStreetMap
        assertEquals("openStreetMap", preferences.getString("map", null))
        assertEquals(MapChoice.OpenStreetMap, Settings(preferences).map)
        settings.map = MapChoice.Google
        assertEquals("google", preferences.getString("map", null))
        // A map that this one lacks, such as iOS's Apple Maps.
        preferences.edit().putString("map", "apple").apply()
        assertEquals(MapChoice.Google, settings.map)
    }
}

/** SharedPreferences in memory, for the tests: the strings and numbers that the settings keep. */
private class MemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue

    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues

    override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue

    override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue

    override fun contains(key: String?): Boolean = key in values

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class Editor : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private var clears = false

        override fun putString(key: String, value: String?) = apply { changes[key] = value }

        override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values }

        override fun putInt(key: String, value: Int) = apply { changes[key] = value }

        override fun putLong(key: String, value: Long) = apply { changes[key] = value }

        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }

        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }

        override fun remove(key: String) = apply { changes[key] = null }

        override fun clear() = apply { clears = true }

        override fun commit(): Boolean {
            if (clears) values.clear()
            for ((key, value) in changes) if (value == null) values.remove(key) else values[key] = value
            return true
        }

        override fun apply() {
            commit()
        }
    }
}
