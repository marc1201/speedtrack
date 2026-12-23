package speedtrack.app

/**
 * A section of the Licences page: what it covers, a line that names the parts where the licence's
 * text does not, and that text, a file in the app's assets, or none where the line says it all.
 * tools/fetch-android-licences.sh fetches the files in src/main/assets; the build takes the others
 * from the libraries that carry them, as build.gradle.kts's SharedAssets says. A [link] under the
 * line opens a fixed address in the browser.
 */
class Licence(val title: String, val note: String?, val asset: String?, val link: String? = null)

/**
 * What the app ships besides its own code, in the order of the Licences page: the map data's credit
 * first, then MapLibre Native and its label font, as App/SettingsView.swift shows them, with the
 * libraries that MapLibre brings in on Android. The map data's credit is iOS's, with OpenStreetMap's
 * after the outlines', so that its link stands under it.
 */
val licences = listOf(
    Licence(
        title = "Map data",
        note = "Outlines: Natural Earth, which is in the public domain.\n\n" +
            "OpenStreetMap: © OpenStreetMap contributors, under the Open Database License. The country maps are " +
            "prepared by Protomaps.",
        asset = null,
        link = openStreetMapCopyright,
    ),
    Licence(
        title = "MapLibre Native",
        note = "The Outlines and OpenStreetMap maps are drawn by MapLibre Native for Android, under this licence, " +
            "which also holds the notices of the code it is built from.",
        asset = "licences/MapLibre-Android.txt",
    ),
    Licence(
        title = "MapLibre Android Gestures",
        note = "MapLibre Native reads touches on the map with MapLibre Android Gestures, under this licence.",
        asset = "licences/MapLibre-Gestures.txt",
    ),
    Licence(
        title = "MapLibre GeoJSON and Turf",
        note = "MapLibre Native brings in MapLibre's GeoJSON and Turf libraries for Java, whose code is under this " +
            "licence. Their packages name the Apache License 2.0, under Kotlin's below.",
        asset = "licences/MapLibre-Java.txt",
    ),
    Licence(
        title = "ICU",
        note = "MapLibre Native holds parts of ICU 61, for text that runs from right to left and for Arabic " +
            "letters, under this licence.",
        asset = "licences/ICU.txt",
    ),
    Licence(
        title = "Public Suffix List",
        note = "OkHttp, which MapLibre Native brings in, holds the Public Suffix List under this licence, the " +
            "Mozilla Public License 2.0, compiled from the list's source at publicsuffix.org.",
        asset = "licences/MPL-2.0.txt",
    ),
    Licence(
        title = "Noto Sans",
        note = "The Outlines and OpenStreetMap maps write their names in Noto Sans, under the SIL Open Font License.",
        asset = "MapGlyphs/OFL.txt",
    ),
    Licence(
        title = "Kotlin, AndroidX and Jetpack Compose",
        note = "Kotlin's standard library and coroutines, AndroidX and Jetpack Compose, and OkHttp, Okio, Gson and " +
            "Timber, which MapLibre Native brings in, with the libraries they depend on, are under the Apache " +
            "License 2.0, all but the Public Suffix List that OkHttp holds.",
        asset = "licences/Apache-2.0.txt",
    ),
    Licence(
        title = "Google Play services",
        note = "Google's map comes from the Maps SDK for Android, under the Android Software Development Kit " +
            "License. It and the libraries of Google Play services that it brings in hold open source code " +
            "under these notices, which the build takes from them.",
        asset = "licences/play-services.txt",
    ),
)

/**
 * A licence as paragraphs, one row each, as on iOS: MapLibre's runs to 100 KB, far more than one
 * text should draw at once. A paragraph keeps its line breaks and its indent.
 */
fun paragraphs(text: String): List<String> = text.split("\n\n").map { it.trim('\n') }.filter { it.isNotEmpty() }
