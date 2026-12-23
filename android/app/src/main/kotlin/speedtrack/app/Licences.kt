package speedtrack.app

/**
 * A section of the Licences page: what it covers, a line that names the parts where the licence's
 * text does not, and that text, a file in the app's assets, or none where the line says it all.
 * tools/fetch-android-licences.sh fetches the files in src/main/assets; the build takes the others
 * from the libraries that carry them, as build.gradle.kts's SharedAssets says.
 */
class Licence(val title: String, val note: String?, val asset: String?)

/**
 * What the app ships besides its own code, in the order of the Licences page: the map data's credit
 * first, as App/SettingsView.swift shows it. MapLibre Native and its label font join it with
 * work packages 3 and 4 of ANDROID.md, after that credit.
 */
val licences = listOf(
    Licence(
        title = "Map data",
        note = "Outlines: Natural Earth, which is in the public domain.",
        asset = null,
    ),
    Licence(
        title = "Kotlin, AndroidX and Jetpack Compose",
        note = "Kotlin's standard library, AndroidX and Jetpack Compose, with the libraries they depend " +
            "on, are under the Apache License 2.0.",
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
