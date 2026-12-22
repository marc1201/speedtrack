package speedtrack.app

import java.io.File
import kotlin.test.Test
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
}
