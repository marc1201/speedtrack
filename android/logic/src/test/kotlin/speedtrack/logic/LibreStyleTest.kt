package speedtrack.logic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibreStyleTest {
    @Test
    fun vectors() = Spec.load("LibreStyle").check(::output)

    /**
     * check() compares numbers by their value, so 8.0 would pass for Swift's Int 8. Json.write writes
     * a Long as 8 and a Double as 8.0, so here each number of the style must also be of Swift's kind:
     * a Long where the file has an Int, and a Double where it has a Double.
     */
    @Test
    fun numbersAreOfSwiftsKind() {
        val differences = mutableListOf<String>()
        for (case in Spec.load("LibreStyle").cases) {
            compareKinds(case.output, output(case), "\"${case.name}\": output", differences)
        }
        assertTrue(differences.isEmpty(), differences.joinToString("\n"))
    }

    /**
     * Names that no file of the app's list can have, since CountryMap.list takes only names such as
     * jp-z12-20261110.pmtiles, and so not in the vectors, where Apple's Foundation might decide
     * otherwise. Each key is a name as the text of a file's URL holds it, and each value the source
     * that Swift 6.4.2 on Linux made of that URL on 2026-12-09.
     */
    @Test
    fun aSourceIsNamedAsSwiftsFoundationNamesTheFile() {
        val files = mapOf(
            ".pmtiles" to ".pmtiles",
            "jp." to "jp.",
            "..pmtiles" to "..pmtiles",
            "a..pmtiles" to "a.",
            "jp.pm%20tiles" to "jp",
            "100%25.pmtiles" to "100%",
            "a%3Fb%23c.pmtiles" to "a?b#c",
            "%CE%95%CE%BB%CE%BB%CE%AC%CE%B4%CE%B1.pmtiles" to "Ελλάδα",
        )
        val builtIn = setOf(
            LibreStyle.outlineSource, LibreStyle.outlinePlaceSource, LibreStyle.outlineCountrySource,
            LibreStyle.positionSource, LibreStyle.routeSource,
        )
        for ((file, source) in files) {
            val url = "file:///data/Library/Maps/$file"
            val sources = Json.asObject(LibreStyle.json(glyphs = "", countries = listOf(url))["sources"])!!
            assertEquals(source, (sources.keys - builtIn).single(), file)
            assertEquals(mapOf("type" to "vector", "url" to "pmtiles://$url"), sources[source], file)
        }
    }

    /** The port's output for a case. */
    private fun output(case: Spec.Case): Map<String, Any?> = when (case.call) {
        "constants" -> mapOf(
            "outlineSource" to LibreStyle.outlineSource,
            "outlinePlaceSource" to LibreStyle.outlinePlaceSource,
            "outlineCountrySource" to LibreStyle.outlineCountrySource,
            "positionSource" to LibreStyle.positionSource,
            "routeSource" to LibreStyle.routeSource,
            "routeColor" to LibreStyle.routeColor,
        )
        "json" -> mapOf("style" to style(case.input))
        "sources" -> {
            val style = style(case.input)
            mapOf("sources" to style["sources"], "ids" to Json.asArray(style["layers"])!!.map { it.obj()["id"] })
        }
        else -> error("no such call")
    }

    /**
     * The style for a case's input, through Json.write and back, as the Android app gives it to
     * MapLibre as text: the comparison is of what that text holds, in any order of its keys.
     */
    private fun style(input: Map<String, Any?>): Map<String, Any?> {
        val countries = input.list("countries").map { it as String }
        val style = LibreStyle.json(glyphs = input.string("glyphs"), countries = countries)
        return Json.asObject(Json.parse(Json.write(style)))!!
    }

    /**
     * Adds a difference for each number of [actual] that is of the other kind than [expected]'s number
     * there. Any other difference is check()'s to report.
     */
    private fun compareKinds(expected: Any?, actual: Any?, path: String, differences: MutableList<String>) {
        when (expected) {
            is Map<*, *> -> if (actual is Map<*, *>) {
                for (key in expected.keys) compareKinds(expected[key], actual[key], "$path.$key", differences)
            }
            is List<*> -> if (actual is List<*>) {
                for (index in expected.indices) {
                    compareKinds(expected[index], actual.getOrNull(index), "$path[$index]", differences)
                }
            }
            is Long -> if (actual is Double) {
                differences += "$path is the Double $actual, where Swift has the Int $expected"
            }
            is Double -> if (actual is Long) {
                differences += "$path is the Long $actual, where Swift has the Double $expected"
            }
        }
    }
}
