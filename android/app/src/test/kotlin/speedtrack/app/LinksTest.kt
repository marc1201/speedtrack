package speedtrack.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinksTest {
    /**
     * Settings links files of this repository on main, such as the privacy policy, as on iOS, where
     * ci/build-test.sh makes the same check. A renamed file would leave its link dead. The tests run
     * in android/app, two levels below the repository's root.
     */
    @Test
    fun everyLinkedFileIsInTheRepository() {
        val link = Regex("""blob/main/([A-Za-z0-9._/-]+)""")
        val pages = File("src/main/kotlin").walk()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> link.findAll(file.readText()).map { it.groupValues[1] } }
            .toSortedSet()
        assertTrue(pages.isNotEmpty(), "no link names a file of the repository")
        for (page in pages) {
            assertTrue(File("../..", page).isFile, "A link names $page, which is not in the repository")
        }
    }

    /**
     * The app's code names the repository, Google's two pages that Settings links, as the Google
     * Maps Platform Terms of Service ask, and OpenStreetMap's copyright page, which its credit
     * links, and no other address, so that none comes in unread. The map server's is
     * CountryMap.server, in android/logic.
     */
    @Test
    fun theAppNamesNoAddressButItsOwnGooglesTermsAndOpenStreetMapsCredit() {
        val address = Regex("""https?://[^\s"$]+""")
        val named = File("src/main/kotlin").walk()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> address.findAll(file.readText()).map { it.value } }
            .toSortedSet()
        val known = sortedSetOf(
            "https://github.com/marc1201/speedtrack",
            "https://maps.google.com/help/terms_maps/",
            "https://policies.google.com/privacy",
            "https://www.openstreetmap.org/copyright",
        )
        assertEquals(known, named)
    }
}
