package speedtrack.logic

/**
 * What the user lets the app do. SpeedMonitor maps CoreLocation's values to this, because
 * CoreLocation does not exist where the tests of the pure logic run.
 *
 * On Android the app maps its own permission state to this, for which it asks for
 * ACCESS_FINE_LOCATION and ACCESS_COARSE_LOCATION together: FINE is [precise], and COARSE alone,
 * the approximate choice in the system's dialog, is [approximate], which gives no speed either. As
 * on iOS, [denied] also covers location being off for the whole phone, and [restricted] is a state
 * that this user cannot change.
 */
enum class LocationAccess {
    undecided,
    denied,
    restricted,
    approximate,
    precise,
    ;

    /**
     * The line that explains the speed. Permission comes first, because no reading can help then.
     * Core Location never says whether a fix came from GPS, so this says location, not GPS. .denied
     * also covers Location Services being off for the whole iPhone, and .restricted cannot be
     * changed by this user, so it gives no instruction.
     *
     * The lines are the same on Android, as spec/LocationAccess.json requires, though [restricted]'s
     * names the iPhone and [approximate]'s names iOS's Precise Location switch.
     */
    fun message(`for`: SpeedReading, at: Date): String {
        val reading = `for`
        val now = at
        return when (this) {
            undecided -> "Waiting for location permission"
            denied -> "Location is off. Turn it on in Settings."
            restricted -> "Location is restricted on this iPhone"
            approximate -> "Turn on Precise Location in Settings."
            precise ->
                if (reading.currentSpeed(at = now) != null) {
                    "Location and speed available"
                } else if (reading.hasLocation(at = now)) {
                    "Location found, no speed yet"
                } else {
                    "Looking for your location"
                }
        }
    }
}
