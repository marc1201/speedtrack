package speedtrack.logic

import java.io.ByteArrayOutputStream

/**
 * The MapLibre style of the outlines and OpenStreetMap maps, as JSON. Everything it names is on the
 * phone: the outlines come from the app, the countries from their downloaded files, and the label
 * font from the app's glyph files. So MapLibre never goes online. The countries use the layers of
 * Protomaps' basemap, version 4: https://docs.protomaps.com/basemaps/layers
 *
 * The style is a tree as [Json.parse] gives one, a Long where Swift's has an Int and a Double where
 * it has a Double, and [Json.write] makes it the text MapLibre reads.
 */
object LibreStyle {
    /**
     * Sources the map fills in itself: the outlines in view, their places and country names, the
     * path while tracking, and the position.
     */
    const val outlineSource = "outlines"
    const val outlinePlaceSource = "outline-places"
    const val outlineCountrySource = "outline-countries"
    const val positionSource = "position"
    const val routeSource = "route"

    /** The path's colour, iOS's red, as Apple's map draws it. */
    const val routeColor = "#ff3b30"

    private val font = listOf("Noto Sans Regular")
    private const val land = "#f4f1ea"
    private const val water = "#a7cdf2"
    private const val green = "#d6ebc8"

    /**
     * Swift's countries are URLs, these their text, as Swift's `absoluteString` and Android's
     * `Uri.fromFile(file).toString()` write a file's URL: `file://` and the absolute path,
     * percent-encoded. On Android [glyphs] is an `asset://` URL, because the font ships inside the
     * APK, and the countries are files in the no-backup files directory.
     *
     * @param glyphs where the label font is, with `{range}` in place of each file's range.
     * @param countries the downloaded files, drawn over the outlines, which they cover.
     */
    fun json(glyphs: String, countries: List<String>): Map<String, Any?> {
        val sources = linkedMapOf<String, Any?>(
            outlineSource to emptySource,
            outlinePlaceSource to emptySource,
            outlineCountrySource to emptySource,
            positionSource to emptySource,
            routeSource to emptySource,
        )
        val layers = mutableListOf<Map<String, Any?>>(
            mapOf("id" to "background", "type" to "background", "paint" to mapOf("background-color" to land)),
        )
        layers += outlineLayers()
        val places = mutableListOf<Map<String, Any?>>()
        for (file in countries) {
            val source = sourceName(file)
            // MapLibre takes the credit from the file, which says "© OpenStreetMap".
            sources[source] = mapOf("type" to "vector", "url" to "pmtiles://$file")
            layers += countryLayers(source)
            places.add(countryPlaces(source))
        }
        // The path lies over the land and roads, and under the names and the position.
        layers.add(
            mapOf(
                "id" to "route", "type" to "line", "source" to routeSource,
                "layout" to mapOf("line-cap" to "round", "line-join" to "round"),
                "paint" to mapOf("line-color" to routeColor, "line-width" to 4L),
            ),
        )
        // Names come last, so no country's land covers another's names.
        layers += places
        layers.add(
            mapOf(
                "id" to "position", "type" to "circle", "source" to positionSource,
                "paint" to mapOf(
                    "circle-radius" to 7L, "circle-color" to "#0a84ff",
                    "circle-stroke-width" to 2.5, "circle-stroke-color" to "#ffffff",
                ),
            ),
        )
        return mapOf("version" to 8L, "glyphs" to glyphs, "sources" to sources, "layers" to layers)
    }

    private val emptySource: Map<String, Any?> = mapOf(
        "type" to "geojson", "data" to mapOf("type" to "FeatureCollection", "features" to emptyList<Any?>()),
    )

    /**
     * Swift's `deletingPathExtension().lastPathComponent` of a country's URL: the last component of
     * the URL's text loses the part from its last dot, and then its escapes are undone. As in
     * swift-foundation, a dot that ends or starts the component, or a component that starts with "..",
     * leaves it whole, and the extension is cut from the escaped text, so "jp.pm%20tiles" gives "jp".
     * For the text of a file's URL, which has no query, no fragment and no slash at its end.
     */
    private fun sourceName(file: String): String {
        val component = file.substringAfterLast('/')
        val dot = component.lastIndexOf('.')
        val hasExtension = dot > 0 && dot < component.length - 1 && !component.startsWith("..")
        return percentDecoded(if (hasExtension) component.substring(0, dot) else component)
    }

    /**
     * The built-in outlines. Under a country's land they are covered, so they show only where no
     * country is downloaded. Their `kind` is [OverviewMap.Kind]'s raw value.
     */
    private fun outlineLayers(): List<Map<String, Any?>> {
        fun line(
            id: String, kinds: List<Long>, color: String, width: Double, dash: List<Double>? = null,
        ): Map<String, Any?> {
            val paint = linkedMapOf<String, Any?>("line-color" to color, "line-width" to width)
            if (dash != null) paint["line-dasharray"] = dash
            return mapOf(
                "id" to id, "type" to "line", "source" to outlineSource,
                "filter" to listOf("match", listOf("get", "kind"), kinds, true, false),
                "paint" to paint,
            )
        }
        return listOf(
            line("outline-water", kinds = listOf(1L, 3L), color = "#2f7fd8", width = 1.5),
            line("outline-border", kinds = listOf(2L), color = "#8e7cc3", width = 1.5, dash = listOf(4.0, 3.0)),
            line("outline-railway", kinds = listOf(4L), color = "#8c6d4f", width = 1.5, dash = listOf(1.5, 2.0)),
            line("outline-road", kinds = listOf(5L), color = "#e8924a", width = 1.8),
            mapOf(
                "id" to "outline-places", "type" to "symbol", "source" to outlinePlaceSource,
                "layout" to mapOf(
                    "text-field" to listOf("get", "name"), "text-font" to font, "text-size" to 12L,
                    "text-max-width" to 8L,
                ),
                "paint" to mapOf("text-color" to "#333333", "text-halo-color" to "#ffffff", "text-halo-width" to 1.5),
            ),
            // Above the places, because MapLibre places the upper layer's names first: where a
            // country's name and a place's do not both fit, the country's shows. `order` is 0 for the
            // most important country.
            mapOf(
                "id" to "outline-countries", "type" to "symbol", "source" to outlineCountrySource,
                "layout" to mapOf(
                    "text-field" to listOf("get", "name"), "text-font" to font, "text-size" to 11L,
                    "text-transform" to "uppercase", "text-letter-spacing" to 0.1, "text-max-width" to 7L,
                    "symbol-sort-key" to listOf("get", "order"),
                ),
                "paint" to mapOf("text-color" to "#6a5a99", "text-halo-color" to "#ffffff", "text-halo-width" to 1.5),
            ),
        )
    }

    private fun countryLayers(source: String): List<Map<String, Any?>> {
        fun layer(
            name: String, type: String, from: String, filter: List<Any?>? = null,
            minzoom: Double? = null, paint: Map<String, Any?>,
        ): Map<String, Any?> {
            val layer = linkedMapOf<String, Any?>(
                "id" to "$source-$name", "type" to type, "source" to source, "source-layer" to from, "paint" to paint,
            )
            if (filter != null) layer["filter"] = filter
            if (minzoom != null) layer["minzoom"] = minzoom
            return layer
        }
        fun kind(kinds: List<String>): List<Any?> = listOf("match", listOf("get", "kind"), kinds, true, false)
        fun width(stops: List<Double>): List<Any?> =
            listOf("interpolate", listOf("exponential", 1.6), listOf("zoom")) + stops
        val polygon: List<Any?> = listOf("==", listOf("geometry-type"), "Polygon")
        val line: List<Any?> = listOf("==", listOf("geometry-type"), "LineString")
        return listOf(
            layer("earth", "fill", from = "earth", filter = polygon, paint = mapOf("fill-color" to land)),
            layer(
                "landcover", "fill", from = "landcover", filter = kind(listOf("forest", "grassland", "scrub")),
                paint = mapOf("fill-color" to green, "fill-opacity" to 0.6),
            ),
            layer(
                "green", "fill", from = "landuse",
                filter = kind(
                    listOf(
                        "park", "forest", "wood", "nature_reserve", "grass", "grassland", "meadow", "scrub",
                        "garden", "golf_course", "cemetery", "village_green", "allotments", "recreation_ground",
                    ),
                ),
                paint = mapOf("fill-color" to green),
            ),
            layer(
                "sand", "fill", from = "landuse", filter = kind(listOf("sand", "beach")),
                paint = mapOf("fill-color" to "#f5e9c6"),
            ),
            layer("water", "fill", from = "water", filter = polygon, paint = mapOf("fill-color" to water)),
            layer(
                "rivers", "line", from = "water", filter = line,
                paint = mapOf("line-color" to water, "line-width" to 1.2),
            ),
            layer("buildings", "fill", from = "buildings", minzoom = 13.0, paint = mapOf("fill-color" to "#e0dad0")),
            layer(
                "regions", "line", from = "boundaries", filter = kind(listOf("region")),
                paint = mapOf("line-color" to "#b9add6", "line-width" to 0.8, "line-dasharray" to listOf(3L, 2L)),
            ),
            layer(
                "countries", "line", from = "boundaries", filter = kind(listOf("country")),
                paint = mapOf("line-color" to "#8e7cc3", "line-width" to 1.5, "line-dasharray" to listOf(3L, 2L)),
            ),
            layer(
                "paths", "line", from = "roads", filter = kind(listOf("path")), minzoom = 13.0,
                paint = mapOf("line-color" to "#c9bfae", "line-width" to 0.8, "line-dasharray" to listOf(2.0, 1.5)),
            ),
            layer(
                "minor-roads", "line", from = "roads", filter = kind(listOf("minor_road", "other")),
                paint = mapOf("line-color" to "#d2c9ba", "line-width" to width(listOf(11.0, 0.6, 16.0, 6.0))),
            ),
            layer(
                "railways", "line", from = "roads", filter = kind(listOf("rail")),
                paint = mapOf("line-color" to "#8c8c8c", "line-width" to 1.2, "line-dasharray" to listOf(3L, 2L)),
            ),
            layer(
                "ferries", "line", from = "roads", filter = kind(listOf("ferry")),
                paint = mapOf("line-color" to "#5b9bd5", "line-width" to 1L, "line-dasharray" to listOf(3L, 3L)),
            ),
            layer(
                "major-roads", "line", from = "roads", filter = kind(listOf("major_road")),
                paint = mapOf(
                    "line-color" to "#f2c661", "line-width" to width(listOf(7.0, 0.6, 12.0, 2.0, 16.0, 10.0)),
                ),
            ),
            layer(
                "highways", "line", from = "roads", filter = kind(listOf("highway")),
                paint = mapOf(
                    "line-color" to "#e8924a", "line-width" to width(listOf(5.0, 0.6, 12.0, 3.0, 16.0, 14.0)),
                ),
            ),
        )
    }

    /**
     * Countries, regions and towns, the largest placed first. English names where OpenStreetMap
     * has them, the local name otherwise.
     */
    private fun countryPlaces(source: String): Map<String, Any?> = mapOf(
        "id" to "$source-places", "type" to "symbol", "source" to source, "source-layer" to "places",
        "filter" to listOf("match", listOf("get", "kind"), listOf("country", "region", "locality"), true, false),
        "layout" to mapOf(
            "text-field" to listOf("coalesce", listOf("get", "name:en"), listOf("get", "name")),
            "text-font" to font,
            "text-size" to listOf(
                "interpolate", listOf("linear"), listOf("coalesce", listOf("get", "population_rank"), 0L),
                0L, 11L, 15L, 16L,
            ),
            "text-max-width" to 8L,
            "symbol-sort-key" to listOf("-", 0L, listOf("coalesce", listOf("get", "population_rank"), 0L)),
        ),
        "paint" to mapOf("text-color" to "#333333", "text-halo-color" to "#ffffff", "text-halo-width" to 1.5),
    )
}

/**
 * [text] with each escape of a URL, "%" and two hex digits, as the byte it stands for, and those bytes
 * read as UTF-8: the text Swift's URL gives for a component of its path.
 */
private fun percentDecoded(text: String): String {
    if ('%' !in text) return text
    val bytes = ByteArrayOutputStream()
    var index = 0
    while (index < text.length) {
        val high = if (text[index] == '%' && index + 2 < text.length) hexDigit(text[index + 1]) else -1
        val low = if (high >= 0) hexDigit(text[index + 2]) else -1
        if (low >= 0) {
            bytes.write(high * 16 + low)
            index += 3
        } else {
            val end = index + Character.charCount(text.codePointAt(index))
            val character = text.substring(index, end).encodeToByteArray()
            bytes.write(character, 0, character.size)
            index = end
        }
    }
    return bytes.toByteArray().decodeToString()
}

private fun hexDigit(character: Char): Int = when (character) {
    in '0'..'9' -> character - '0'
    in 'a'..'f' -> character - 'a' + 10
    in 'A'..'F' -> character - 'A' + 10
    else -> -1
}
