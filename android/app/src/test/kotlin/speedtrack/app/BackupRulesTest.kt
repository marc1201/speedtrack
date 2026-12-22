package speedtrack.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import org.w3c.dom.Element

/**
 * The backup rules let the settings and the saved journeys into Google's backup of the phone and
 * onto a new phone, by Marc's "B-d Ok" of 2026-12-10, and nothing else; into Google's backup only
 * where the phone's screen lock encrypts it end to end. The tests run in android/app, so the rules
 * lie in src/main/res/xml.
 */
class BackupRulesTest {
    /** The settings' file and the journeys' folder, under the names the app writes them by. */
    private val included = listOf("include domain=sharedpref path=$settingsFile.xml", "include domain=file path=$journeysFolder")

    private fun parse(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.elements(): List<Element> =
        (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()

    /** The element's attributes, sorted, each as name=value. */
    private fun Element.attributeList(): List<String> =
        (0 until attributes.length).map { attributes.item(it) }.sortedBy { it.nodeName }
            .map { "${it.nodeName}=${it.nodeValue}" }

    /** Each rule with all its attributes, so that an exclude, a flag or another domain shows. */
    private fun Element.rules(): List<String> = elements().map { rule ->
        listOf(rule.tagName).plus(rule.attributeList()).joinToString(" ")
    }

    @Test
    fun androidTwelveAndLaterBackUpAndMoveTheSettingsAndJourneysAlone() {
        val rules = parse("src/main/res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", rules.tagName)
        assertEquals(listOf("cloud-backup", "device-transfer"), rules.elements().map { it.tagName })
        val (cloud, transfer) = rules.elements()
        // Google's backup only where a screen lock encrypts it end to end. A device transfer does
        // not pass Google's servers.
        assertEquals(
            listOf("disableIfNoEncryptionCapabilities=true"),
            cloud.attributeList(),
            "cloud-backup",
        )
        assertEquals(emptyList<String>(), transfer.attributeList(), "device-transfer")
        for (section in rules.elements()) {
            assertEquals(included, section.rules(), section.tagName)
        }
    }

    @Test
    fun androidNineToElevenBackUpTheSettingsAndJourneysAlone() {
        val rules = parse("src/main/res/xml/backup_rules.xml")
        assertEquals("full-backup-content", rules.tagName)
        // Each rule requires all of its flags, so one pair needs the end-to-end encryption of
        // Google's backup, and the other a device transfer.
        val flagged = listOf("clientSideEncryption", "deviceToDeviceTransfer").flatMap { flag ->
            included.map { "$it requireFlags=$flag" }
        }
        assertEquals(flagged, rules.rules())
    }

    @Test
    fun theManifestNamesBothRules() {
        val android = "http://schemas.android.com/apk/res/android"
        val application = parse("src/main/AndroidManifest.xml").elements().single { it.tagName == "application" }
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
    }
}
