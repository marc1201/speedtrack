package speedtrack.app

import speedtrack.logic.LocationAccess

/**
 * What the user lets the app do, from what Android says. iOS answers this in one value; Android
 * gives the two permissions, whether location is on for the whole phone, and, for a permission not
 * granted, nothing that tells a question not yet asked from one answered no. So the app keeps
 * [answered] itself: false until the system's dialog has come back with neither permission during
 * this run. A dialog that the user turned off for good comes back at once.
 *
 * As on iOS, location off for the whole phone counts as [LocationAccess.denied]. Android has no
 * state that this user cannot change, so [LocationAccess.restricted] never comes from here.
 */
fun locationAccess(fine: Boolean, coarse: Boolean, answered: Boolean, locationOn: Boolean): LocationAccess = when {
    !fine && !coarse -> if (answered) LocationAccess.denied else LocationAccess.undecided
    !locationOn -> LocationAccess.denied
    fine -> LocationAccess.precise
    else -> LocationAccess.approximate
}
