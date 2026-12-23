package speedtrack.app

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The tests run in android/app, so the app's assets lie in src/main/assets, and those that the build
 * takes from elsewhere in the folder that build.gradle.kts names.
 */
class LicencesTest {
    private val assets = File("src/main/assets")
    private val shared = File(checkNotNull(System.getProperty("speedtrack.sharedAssets")) { "build.gradle.kts names no folder" })

    /** The Apache License as tools/fetch-android-licences.sh fetched it, under the tool's pin. */
    @Test
    fun theApacheLicenceIsThePinnedText() {
        val text = File(assets, "licences/Apache-2.0.txt").readBytes()
        val sha256 = MessageDigest.getInstance("SHA-256").digest(text).joinToString("") { "%02x".format(it) }
        assertEquals("cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30", sha256)
    }

    @Test
    fun everyListedLicenceShipsWithTheApp() {
        assertTrue(licences.isNotEmpty())
        for (licence in licences) {
            val asset = licence.asset
            if (asset == null) {
                assertTrue(!licence.note.isNullOrBlank(), "${licence.title} has neither a text nor a note")
                continue
            }
            val file = listOf(assets, shared).map { File(it, asset) }.firstOrNull { it.isFile }
            assertNotNull(file, "$asset is not among the app's assets")
            assertTrue(paragraphs(file.readText()).size > 1, "$asset does not part into paragraphs")
        }
    }

    /**
     * The notices of Google Play services come from the four libraries that the build resolves and
     * from no other, so a new library of Google Play services shows here first.
     */
    @Test
    fun theNoticesOfGooglePlayServicesComeFromItsFourLibraries() {
        val text = File(shared, "licences/play-services.txt").readText()
        val from = "From play-services-base-18.5.0, play-services-basement-18.9.0, play-services-maps-20.1.0, " +
            "play-services-tasks-18.2.0.\n\n"
        assertTrue(text.startsWith(from), "the notices name other libraries: ${text.lineSequence().first()}")
        assertTrue("Apache License" in text)
    }

    /** As on iOS: blank lines part the paragraphs, and each keeps its line breaks and its indent. */
    @Test
    fun aLicencePartsAtBlankLines() {
        assertEquals(listOf("   Title", "a\n  b", "c"), paragraphs("\n   Title\n\na\n  b\n\n\n\nc\n"))
        assertEquals(emptyList<String>(), paragraphs("\n\n"))
    }
}
