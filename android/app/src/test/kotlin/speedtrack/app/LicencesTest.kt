package speedtrack.app

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The tests run in android/app, so the app's assets lie in src/main/assets. */
class LicencesTest {
    private val assets = File("src/main/assets")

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
            val file = File(assets, licence.asset)
            assertTrue(file.isFile, "${licence.asset} is not among the app's assets")
            assertTrue(paragraphs(file.readText()).size > 1, "${licence.asset} does not part into paragraphs")
        }
    }

    /** As on iOS: blank lines part the paragraphs, and each keeps its line breaks and its indent. */
    @Test
    fun aLicencePartsAtBlankLines() {
        assertEquals(listOf("   Title", "a\n  b", "c"), paragraphs("\n   Title\n\na\n  b\n\n\n\nc\n"))
        assertEquals(emptyList<String>(), paragraphs("\n\n"))
    }
}
