package speedtrack.app

/**
 * A section of the Licences page: what it covers, a line that names the parts where the licence's
 * text does not, and that text, a file in the app's assets that tools/fetch-android-licences.sh
 * fetches.
 */
class Licence(val title: String, val note: String?, val asset: String)

/**
 * What the app ships besides its own code, in the order of the Licences page. MapLibre Native and
 * its label font join it with the maps, after the map data's credit, as App/SettingsView.swift
 * shows them.
 */
val licences = listOf(
    Licence(
        title = "Kotlin, AndroidX and Jetpack Compose",
        note = "Kotlin's standard library, AndroidX and Jetpack Compose, with the libraries they depend " +
            "on, are under the Apache License 2.0.",
        asset = "licences/Apache-2.0.txt",
    ),
)

/**
 * A licence as paragraphs, one row each, as on iOS: MapLibre's runs to 100 KB, far more than one
 * text should draw at once. A paragraph keeps its line breaks and its indent.
 */
fun paragraphs(text: String): List<String> = text.split("\n\n").map { it.trim('\n') }.filter { it.isNotEmpty() }
