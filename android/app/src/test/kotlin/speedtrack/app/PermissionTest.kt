package speedtrack.app

import kotlin.test.Test
import kotlin.test.assertEquals
import speedtrack.logic.LocationAccess

class PermissionTest {
    @Test
    fun noPermissionIsUndecidedUntilTheDialogComesBack() {
        for (locationOn in listOf(true, false)) {
            assertEquals(LocationAccess.undecided, locationAccess(fine = false, coarse = false, answered = false, locationOn = locationOn))
            assertEquals(LocationAccess.denied, locationAccess(fine = false, coarse = false, answered = true, locationOn = locationOn))
        }
    }

    @Test
    fun locationOffForThePhoneIsDenied() {
        for (answered in listOf(true, false)) {
            assertEquals(LocationAccess.denied, locationAccess(fine = true, coarse = true, answered = answered, locationOn = false))
            assertEquals(LocationAccess.denied, locationAccess(fine = false, coarse = true, answered = answered, locationOn = false))
        }
    }

    @Test
    fun fineIsPreciseAndCoarseAloneIsApproximate() {
        assertEquals(LocationAccess.precise, locationAccess(fine = true, coarse = true, answered = true, locationOn = true))
        assertEquals(LocationAccess.precise, locationAccess(fine = true, coarse = false, answered = false, locationOn = true))
        assertEquals(LocationAccess.approximate, locationAccess(fine = false, coarse = true, answered = true, locationOn = true))
    }
}
