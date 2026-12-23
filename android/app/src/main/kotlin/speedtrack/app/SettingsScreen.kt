package speedtrack.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.IOException
import speedtrack.logic.CountryMap
import speedtrack.logic.SpeedUnit

/**
 * The third tab, as App/SettingsView.swift: what the app is, the unit, the map, the countries
 * downloaded for OpenStreetMap, and the links that App Review asks of the iOS app too, with the
 * Licences page.
 */
@Composable
fun SettingsTab(
    unit: SpeedUnit,
    chooseUnit: (SpeedUnit) -> Unit,
    map: MapChoice,
    chooseMap: (MapChoice) -> Unit,
    countryMaps: CountryMapStore,
) {
    var showsLicences by rememberSaveable { mutableStateOf(false) }
    // Kept here, so that Settings is where it was when the page closes, as on iOS.
    val scroll = rememberScrollState()
    if (showsLicences) {
        LicencesPage(back = { showsLicences = false })
    } else {
        SettingsScreen(unit, chooseUnit, map, chooseMap, countryMaps, scroll, openLicences = { showsLicences = true })
    }
}

@Composable
private fun SettingsScreen(
    unit: SpeedUnit,
    chooseUnit: (SpeedUnit) -> Unit,
    map: MapChoice,
    chooseMap: (MapChoice) -> Unit,
    countryMaps: CountryMapStore,
    scroll: ScrollState,
    openLicences: () -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        TabTitle("Settings")
        SettingsSection(
            footer = "Made for train and plane travel, and also for walking, running and cycling. Do not use it " +
                "while driving.",
        ) {
            Text(
                "Speedtrack is an open source project. Its code is public on GitHub under the MIT License, so " +
                    "anyone can read how it works, report a problem or suggest a change.",
                Modifier.padding(horizontal = 16.dp),
            )
            LinkRow("Speedtrack on GitHub") { context.openInBrowser(ProjectPage.repository) }
        }
        // iOS's text but for "on most phones": a phone's maker may have airplane mode turn GPS off
        // too, as ANDROID.md says.
        SettingsSection(
            header = "Speed",
            footer = "Under the speed, a compass shows your direction of travel, with your altitude and whether " +
                "altitude and speed are rising or falling. All of it comes from GPS, which on most phones keeps " +
                "working in airplane mode. With mph or min/mi the altitude is in feet.",
        ) {
            Choice(SpeedUnit.allCases, unit, { it.title }, chooseUnit)
        }
        // iOS's choice of map, with Google's where iOS has Apple's, and under it the chosen map's
        // explanation.
        SettingsSection(header = "Map", footer = map.explanation) {
            Choice(MapChoice.entries, map, { it.title }, chooseMap)
        }
        // iOS's countries for OpenStreetMap, under the choice of map.
        SettingsSection(
            header = "OpenStreetMap countries",
            footer = "Each country downloads once from maps.1201.de, then works without internet. The map server " +
                "sees your IP address and which country you download, never your position. Map data © " +
                "OpenStreetMap contributors, prepared by Protomaps.",
        ) {
            for (country in countryMaps.maps) CountryRow(country, countryMaps)
        }
        // The notice that 3.2.2 of the Google Maps Platform EEA Terms of Service, which a billing
        // address in Portugal makes the ones that apply, asks of an app with Google's map, as the
        // global terms do: that it has Google Maps features and content, and that Google's two
        // pages, linked here, govern their use. The app has no terms of service of its own, so the
        // notice stands here, whichever map is chosen, and in PRIVACY.md.
        SettingsSection(
            footer = "This app includes Google Maps features and content, whose use is subject to the Google Maps " +
                "End User Additional Terms of Service and the Google Privacy Policy.",
        ) {
            LinkRow("Google Maps End User Additional Terms of Service") { context.openInBrowser(GooglePage.mapsTerms) }
            LinkRow("Google Privacy Policy") { context.openInBrowser(GooglePage.privacyPolicy) }
        }
        SettingsSection {
            LinkRow("Privacy policy") { context.openInBrowser(ProjectPage.privacyPolicy) }
            LinkRow("Help and contact") { context.openInBrowser(ProjectPage.support) }
            LinkRow("Licences", openLicences)
        }
    }
}

/**
 * A group of Settings, as a section of iOS's form: a header above its rows, and a footer that
 * explains them.
 */
@Composable
private fun SettingsSection(header: String? = null, footer: String? = null, rows: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        if (header != null) SectionHeader(header)
        rows()
        if (footer != null) {
            Text(
                footer,
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.titleSmall,
    )
}

/** A row in the colour of a link that opens a page, in the browser or in the app. */
@Composable
private fun LinkRow(text: String, open: () -> Unit) {
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = open)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyLarge,
    )
}

/**
 * A country for OpenStreetMap, as iOS's CountryRow: its name, under it its size, as the phone
 * writes a file's, and its state, and what can be done with it. Download, also after a failure, and
 * once a pause of the map server is over; Cancel while it downloads; and Delete, which asks first,
 * since a map takes long to download again, by Marc's word of 2026-12-05. The buttons tell a screen
 * reader which country they act on.
 */
@Composable
private fun CountryRow(country: CountryMap, store: CountryMapStore) {
    val context = LocalContext.current
    val state = store.state(country)
    val size = Formatter.formatFileSize(context, country.bytes)
    val dates = remember(context) { PhoneDates(context) }
    var confirmsDelete by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(country.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                countryDetail(state, size, dates),
                color = if (state is CountryMapStore.State.Failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        when (state) {
            CountryMapStore.State.Absent, is CountryMapStore.State.Failed, is CountryMapStore.State.Paused ->
                TextButton(
                    onClick = { store.download(country) },
                    modifier = Modifier.semantics { contentDescription = "Download ${country.title}" },
                    enabled = state !is CountryMapStore.State.Paused,
                ) { Text("Download") }
            is CountryMapStore.State.Downloading -> {
                LinearProgressIndicator(progress = { state.fraction.toFloat() }, Modifier.width(80.dp))
                TextButton(
                    onClick = { store.cancel(country) },
                    modifier = Modifier.semantics { contentDescription = "Cancel the download of ${country.title}" },
                ) { Text("Cancel") }
            }
            CountryMapStore.State.Ready -> TextButton(
                onClick = { confirmsDelete = true },
                modifier = Modifier.semantics { contentDescription = "Delete the map of ${country.title}" },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete") }
        }
    }
    if (confirmsDelete) {
        DeletionQuestion(
            title = "Delete the map of ${country.title}?",
            text = "This frees $size. Showing it again takes a new download.",
            cancel = { confirmsDelete = false },
            delete = {
                confirmsDelete = false
                store.delete(country)
            },
        )
    }
}

/**
 * The [options], of which one is [chosen], as iOS's inline picker offers the units and the maps.
 */
@Composable
private fun <T> Choice(options: List<T>, chosen: T, title: (T) -> String, choose: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = option == chosen, role = Role.RadioButton) { choose(option) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                RadioButton(selected = option == chosen, onClick = null)
                Text(title(option), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/**
 * The app's pages in its public repository, the same as the iOS app's. The browser opens them on a
 * tap, and the app itself requests nothing there. LinksTest checks that each file named here exists.
 */
private object ProjectPage {
    const val repository = "https://github.com/marc1201/speedtrack"
    const val privacyPolicy = "$repository/blob/main/PRIVACY.md"
    const val support = "$repository/blob/main/SUPPORT.md"
}

/**
 * Google's two pages that 3.2.2 of the Google Maps Platform EEA Terms of Service asks an app with
 * Google's map to name to its users, as the global terms do, at the addresses that they give.
 * LinksTest checks that the app names no other address.
 */
private object GooglePage {
    const val mapsTerms = "https://maps.google.com/help/terms_maps/"
    const val privacyPolicy = "https://policies.google.com/privacy"
}

/**
 * OpenStreetMap's copyright page, which its credit on the map and on the Licences page hands to the
 * browser, as on iOS. LinksTest checks that the app names no other address.
 */
const val openStreetMapCopyright = "https://www.openstreetmap.org/copyright"

/**
 * Hands a fixed address to the browser, as a link on iOS hands it to Safari. The app itself loads
 * nothing from these pages: only the browser does.
 */
fun Context.openInBrowser(address: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (_: ActivityNotFoundException) {
        // A phone without a browser opens nothing.
    }
}

/**
 * The licences of what the app ships besides its own code, as App/SettingsView.swift's
 * LicencesView shows them: each under a header, in paragraphs, the map data's credit first.
 */
@Composable
private fun LicencesPage(back: () -> Unit) {
    val context = LocalContext.current
    val assets = context.assets
    val texts = remember { licences.map { licence -> licence.asset?.let { paragraphs(read(assets, it)) }.orEmpty() } }
    Page("Licences", back) {
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            licences.forEachIndexed { index, licence ->
                item { SectionHeader(licence.title, Modifier.padding(top = 8.dp)) }
                licence.note?.let { note ->
                    item { Text(note, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                }
                // Named as iOS names it, by the address without its scheme.
                licence.link?.let { address ->
                    item {
                        LinkRow(address.substringAfter("://").removePrefix("www.")) { context.openInBrowser(address) }
                    }
                }
                items(texts[index]) { paragraph ->
                    Text(
                        paragraph,
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}

/** A text from the app's assets. */
private fun read(assets: AssetManager, name: String): String = try {
    assets.open(name).bufferedReader().use { it.readText() }
} catch (_: IOException) {
    "Missing from the app."
}
