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

    /** The licences as tools/fetch-android-licences.sh fetched them, under the tool's pins. */
    @Test
    fun theFetchedLicencesAreThePinnedTexts() {
        val pins = mapOf(
            "Apache-2.0.txt" to "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30",
            "MapLibre-Android.txt" to "db3cc41e2c79f394a1dddd890c55c263426175029a898d5167820498ddebf152",
            "MapLibre-Gestures.txt" to "e82169bcba4d61ddb2d838aa154d153517e227efb07a60668efbcc472b18773f",
            "MapLibre-Java.txt" to "16a8402927b346cd8718517374aacf5ab9ac7e9ef02ffe8c41f2bef697e013a3",
            "ICU.txt" to "4eac19453ddf356478db3be6b101a6d872d0046cdc8222df1ff5c997dd4b9fbe",
            "MPL-2.0.txt" to "66a3107d5ad6a058aab753eaac2047ccb2ed0e39465dd0fe5844da3e300d5172",
        )
        assertEquals(pins.keys, File(assets, "licences").list().orEmpty().toSet())
        for ((name, pin) in pins) assertEquals(pin, sha256(File(assets, "licences/$name")), name)
        assertTrue(File(assets, "licences/MapLibre-Android.txt").readText().startsWith("MapLibre Native Android\n"))
        assertTrue(File(assets, "licences/MPL-2.0.txt").readText().startsWith("Mozilla Public License Version 2.0\n"))
        assertTrue(File(assets, "licences/ICU.txt").readText().startsWith("COPYRIGHT AND PERMISSION NOTICE (ICU 58 and later)\n"))
    }

    /**
     * OkHttp's Public Suffix List is under the Mozilla Public License 2.0, as the NOTICE beside it
     * says, so the page shows that licence for it and says where the list's source is.
     */
    @Test
    fun thePublicSuffixListOfOkHttpShowsItsLicenceAndSource() {
        val list = licences.single { it.asset == "licences/MPL-2.0.txt" }
        assertEquals("Public Suffix List", list.title)
        assertTrue("publicsuffix.org" in list.note.orEmpty(), list.note)
    }

    /** Noto Sans's licence is the one of App/MapGlyphs, which the build copies with the glyphs. */
    @Test
    fun theFontsLicenceIsTheOneOfItsGlyphs() {
        assertEquals("7713cfc8e3c36d5ec4aa3d6cffe7500a1b3310f8a86d914b8ea09c2a9dee7c2d", sha256(File(shared, "MapGlyphs/OFL.txt")))
        assertTrue(licences.any { it.asset == "MapGlyphs/OFL.txt" })
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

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

    /** The map data's credit is iOS's, and OpenStreetMap's links its copyright page. */
    @Test
    fun theMapDataCreditsTheOutlinesAndOpenStreetMapAsOnIos() {
        val data = licences.first()
        assertEquals("Map data", data.title)
        assertEquals(
            "Outlines: Natural Earth, which is in the public domain.\n\nOpenStreetMap: © OpenStreetMap contributors, " +
                "under the Open Database License. The country maps are prepared by Protomaps.",
            data.note,
        )
        assertEquals("https://www.openstreetmap.org/copyright", data.link)
        assertTrue(licences.drop(1).all { it.link == null })
    }

    /** As on iOS: blank lines part the paragraphs, and each keeps its line breaks and its indent. */
    @Test
    fun aLicencePartsAtBlankLines() {
        assertEquals(listOf("   Title", "a\n  b", "c"), paragraphs("\n   Title\n\na\n  b\n\n\n\nc\n"))
        assertEquals(emptyList<String>(), paragraphs("\n\n"))
    }
}
