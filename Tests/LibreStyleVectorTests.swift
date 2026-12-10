import XCTest
@testable import SpeedTrack

/// The golden vectors of LibreStyle, spec/LibreStyle.json, which the Kotlin port in android/logic
/// must match: the cases of LibreStyleTests, every branch, and the edges of each. VectorSupport.swift
/// says how they are written and checked. A country is the text of its file's URL, which the Kotlin
/// port takes in place of a URL. The style is the JSON tree with the keys of each object sorted, so
/// that the file does not depend on a Dictionary's order, and with each number of the type Swift gave
/// it, an Int or a Double, which the Kotlin test checks as well.
final class LibreStyleVectorTests: XCTestCase {
    func testVectors() throws {
        var spec = Spec("LibreStyle")
        spec.add("the constants", call: "constants", input: [:], output: [
            "outlineSource": LibreStyle.outlineSource.spec,
            "outlinePlaceSource": LibreStyle.outlinePlaceSource.spec,
            "outlineCountrySource": LibreStyle.outlineCountrySource.spec,
            "positionSource": LibreStyle.positionSource.spec, "routeSource": LibreStyle.routeSource.spec,
            "routeColor": LibreStyle.routeColor.spec,
        ])

        /// The input of a case: the glyphs, and the files at `paths` as file URLs like those of
        /// CountryMapStore, with the style that LibreStyle makes of them.
        func made(glyphs: String, countries paths: [String]) -> (input: SpecValue, style: [String: Any]) {
            let countries = paths.map { URL(fileURLWithPath: $0, isDirectory: false) }
            let input: SpecValue = ["glyphs": glyphs.spec, "countries": countries.map(\.absoluteString).spec]
            return (input, LibreStyle.json(glyphs: glyphs, countries: countries))
        }
        /// The whole style.
        func json(_ name: String, glyphs: String, countries paths: [String]) {
            let (input, style) = made(glyphs: glyphs, countries: paths)
            spec.add(name, call: "json", input: input, output: ["style": Self.styleValue(style)])
        }
        // The app's glyph files and downloaded countries, named as LibreStyleTests names them.
        let glyphs = "file:///app/NotoSans-{range}.pbf"
        let maps = "/data/Library/Maps/"
        /// Only the sources and the order of the layers' ids, for the cases of how files name their
        /// sources, whose layers are otherwise those of the whole styles.
        func sources(_ name: String, countries paths: [String]) {
            let (input, style) = made(glyphs: glyphs, countries: paths)
            let ids = (style["layers"] as! [[String: Any]]).map { $0["id"] as! String }
            spec.add(name, call: "sources", input: input, output: [
                "sources": Self.styleValue(style["sources"]!), "ids": ids.spec,
            ])
        }
        json("the outlines alone need no file", glyphs: glyphs, countries: [])
        json(
            "countries lie in the order given, over the outlines and under the route, the names and the position",
            glyphs: glyphs, countries: [maps + "kr-z12-20261110.pmtiles", maps + "jp-z12-20261110.pmtiles"]
        )
        json(
            "the Android app's asset glyphs and files in its no-backup directory pass as they are",
            glyphs: "asset://MapGlyphs/NotoSans-{range}.pbf",
            countries: ["/data/user/0/speedtrack/no_backup/Maps/pt-z12-20261110.pmtiles"]
        )
        sources(
            "a source is its file's name without the extension, with the URL's escapes undone",
            countries: [maps + "jp", maps + "jp.v2.pmtiles", "/data/My Maps/jp z12.pmtiles"]
        )
        sources(
            "a file named twice keeps the later URL for its source, and both draw their layers",
            countries: [maps + "jp-z12-20261110.pmtiles", "/data/Library/Old/jp-z12-20261110.pmtiles"]
        )
        sources("a file named like a source the map fills replaces that source", countries: [maps + "route.pmtiles"])
        try spec.finish()
    }

    /// A value of the style as the file holds it: an object with its keys sorted, and a number of the
    /// type Swift gave it, told by the type itself, because a cast may bridge one number to another.
    private static func styleValue(_ element: Any) -> SpecValue {
        if let object = element as? [String: Any] {
            return .object(object.keys.sorted().map { ($0, styleValue(object[$0]!)) })
        }
        if let array = element as? [Any] {
            return .array(array.map(styleValue))
        }
        let kind = type(of: element)
        if kind == String.self { return .string(element as! String) }
        if kind == Bool.self { return .bool(element as! Bool) }
        if kind == Int.self { return .int(element as! Int) }
        if kind == Double.self { return (element as! Double).spec }
        XCTFail("the style holds a \(kind)")
        return .null
    }
}
